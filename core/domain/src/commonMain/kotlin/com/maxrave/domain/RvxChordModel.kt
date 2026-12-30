package com.maxrave.domain

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A trained chord recognizer (BTC, a bi-directional transformer), written out in plain Kotlin so it needs no
 * extra library. Weights: `btc_model_best.pth` of ChordMini (github.com/ptnghia-j/ChordMini, MIT), stored as
 * 16 bit floats. BTC itself: Park and others, ISMIR 2019.
 *
 * It was trained on whole mixes, so it is given the song as it is. Its input is a constant-Q spectrum made
 * the way librosa makes it (22 050 Hz, hop 2048, 144 bins from C1, 24 to the octave).
 */
class RvxChordModel(
    weights: ByteArray,
) {
    private var at = 0
    private val data = weights

    private fun take(count: Int): FloatArray =
        FloatArray(count) {
            val bits = (data[at].toInt() and 0xFF) or ((data[at + 1].toInt() and 0xFF) shl 8)
            at += 2
            val sign = (bits and 0x8000) shl 16
            val power = (bits shr 10) and 0x1F
            val part = bits and 0x3FF
            when (power) {
                0 -> (if (sign != 0) -1f else 1f) * part / 16_777_216f
                else -> Float.fromBits(sign or ((power + 112) shl 23) or (part shl 13))
            }
        }

    private class Dense(
        val weight: FloatArray,
        val bias: FloatArray?,
        val inputs: Int,
        val outputs: Int,
    )

    private class Norm(
        val gain: FloatArray,
        val shift: FloatArray,
    )

    private class Block(
        val query: Dense,
        val key: Dense,
        val value: Dense,
        val out: Dense,
        val first: FloatArray,
        val firstBias: FloatArray,
        val second: FloatArray,
        val secondBias: FloatArray,
        val beforeAttention: Norm,
        val beforeForward: Norm,
    )

    private class Layer(
        val forward: Block,
        val backward: Block,
        val join: Dense,
    )

    private fun dense(
        inputs: Int,
        outputs: Int,
        bias: Boolean,
    ) = Dense(take(inputs * outputs), if (bias) take(outputs) else null, inputs, outputs)

    private fun norm() = Norm(take(HIDDEN), take(HIDDEN))

    private fun block() =
        Block(
            dense(HIDDEN, HIDDEN, false),
            dense(HIDDEN, HIDDEN, false),
            dense(HIDDEN, HIDDEN, false),
            dense(HIDDEN, HIDDEN, false),
            take(HIDDEN * HIDDEN * 3),
            take(HIDDEN),
            take(HIDDEN * HIDDEN * 3),
            take(HIDDEN),
            norm(),
            norm(),
        )

    private val mean: Float
    private val spread: Float
    private val embed: Dense
    private val layers: List<Layer>
    private val last: Norm
    private val classify: Dense

    init {
        require(weights.size == WEIGHT_BYTES) { "The chord model file is not the expected one" }
        val scale = take(2)
        mean = scale[0]
        spread = scale[1]
        embed = dense(BINS, HIDDEN, false)
        layers = List(LAYERS) { Layer(block(), block(), dense(HIDDEN * 2, HIDDEN, true)) }
        last = norm()
        classify = dense(HIDDEN, CLASSES, true)
    }

    /** The sine-and-cosine place of each frame in its window. */
    private val place =
        Array(WINDOW) { t ->
            FloatArray(HIDDEN) { i ->
                val half = HIDDEN / 2
                val rate = exp(-ln(1.0e4) / (half - 1) * (i % half))
                (if (i < half) sin(t * rate) else cos(t * rate)).toFloat()
            }
        }

    /** How many frames [logits] takes at once. */
    val window: Int get() = WINDOW

    /**
     * The 170 class scores of up to [window] spectrum frames starting at [from]. Windows do not depend on each
     * other, so several may be worked on at the same time.
     */
    fun logits(
        frames: Array<FloatArray>,
        from: Int,
    ): Array<FloatArray> {
        val count = minOf(WINDOW, frames.size - from)
        // Past the end of the song the window is filled with zeros, as in training.
        var x =
            Array(WINDOW) { t ->
                val input = FloatArray(BINS)
                if (t < count) for (i in 0 until BINS) input[i] = (frames[from + t][i] - mean) / (spread + 1e-8f)
                val y = apply(embed, input)
                for (i in 0 until HIDDEN) y[i] += place[t][i]
                y
            }
        for (layer in layers) {
            val ahead = run(layer.forward, x, past = true)
            val behind = run(layer.backward, x, past = false)
            x =
                Array(WINDOW) { t ->
                    val both = FloatArray(HIDDEN * 2)
                    ahead[t].copyInto(both)
                    behind[t].copyInto(both, HIDDEN)
                    apply(layer.join, both)
                }
        }
        return Array(count) { apply(classify, normalize(last, x[it])) }
    }

    private fun apply(
        layer: Dense,
        input: FloatArray,
    ): FloatArray {
        val n = layer.inputs
        val weight = layer.weight
        return FloatArray(layer.outputs) { o ->
            var sum = layer.bias?.get(o) ?: 0f
            val row = o * n
            var i = 0
            while (i + 3 < n) {
                sum += weight[row + i] * input[i] + weight[row + i + 1] * input[i + 1] +
                    weight[row + i + 2] * input[i + 2] + weight[row + i + 3] * input[i + 3]
                i += 4
            }
            while (i < n) {
                sum += weight[row + i] * input[i]
                i++
            }
            sum
        }
    }

    private fun normalize(
        norm: Norm,
        x: FloatArray,
    ): FloatArray {
        var middle = 0f
        for (v in x) middle += v
        middle /= x.size
        var square = 0f
        for (v in x) square += (v - middle) * (v - middle)
        val wide = sqrt(square / (x.size - 1)) + 1e-6f
        return FloatArray(x.size) { norm.gain[it] * (x[it] - middle) / wide + norm.shift[it] }
    }

    /** Attention then two small convolutions; [past] says which side of each frame may be looked at. */
    private fun run(
        block: Block,
        input: Array<FloatArray>,
        past: Boolean,
    ): Array<FloatArray> {
        val normal = Array(WINDOW) { normalize(block.beforeAttention, input[it]) }
        val query = Array(WINDOW) { apply(block.query, normal[it]) }
        val key = Array(WINDOW) { apply(block.key, normal[it]) }
        val value = Array(WINDOW) { apply(block.value, normal[it]) }
        val scale = 1f / sqrt(HEAD.toFloat())
        val weights = FloatArray(WINDOW)
        val x =
            Array(WINDOW) { t ->
                val context = FloatArray(HIDDEN)
                val first = if (past) 0 else t
                val end = if (past) t + 1 else WINDOW
                val q = query[t]
                for (head in 0 until HIDDEN / HEAD) {
                    val base = head * HEAD
                    var top = -Float.MAX_VALUE
                    for (s in first until end) {
                        val k = key[s]
                        var sum = 0f
                        for (i in base until base + HEAD) sum += q[i] * k[i]
                        weights[s] = sum * scale
                        if (weights[s] > top) top = weights[s]
                    }
                    var total = 0f
                    for (s in first until end) {
                        weights[s] = exp(weights[s] - top)
                        total += weights[s]
                    }
                    for (s in first until end) {
                        val share = weights[s] / total
                        val v = value[s]
                        for (i in base until base + HEAD) context[i] += share * v[i]
                    }
                }
                val y = apply(block.out, context)
                for (i in 0 until HIDDEN) y[i] += input[t][i]
                y
            }
        val hidden = convolve(block.first, block.firstBias, Array(WINDOW) { normalize(block.beforeForward, x[it]) })
        val out = convolve(block.second, block.secondBias, hidden)
        for (t in 0 until WINDOW) for (i in 0 until HIDDEN) out[t][i] += x[t][i]
        return out
    }

    /** A convolution over time, three frames wide, with zeros past the ends, then cut off below zero. */
    private fun convolve(
        weight: FloatArray,
        bias: FloatArray,
        x: Array<FloatArray>,
    ): Array<FloatArray> {
        val none = FloatArray(HIDDEN)
        return Array(WINDOW) { t ->
            val before = if (t > 0) x[t - 1] else none
            val here = x[t]
            val after = if (t < WINDOW - 1) x[t + 1] else none
            FloatArray(HIDDEN) { o ->
                var sum = bias[o]
                var w = o * HIDDEN * 3
                for (i in 0 until HIDDEN) {
                    sum += weight[w] * before[i] + weight[w + 1] * here[i] + weight[w + 2] * after[i]
                    w += 3
                }
                if (sum > 0f) sum else 0f
            }
        }
    }

    companion object {
        const val RATE = 22_050
        const val HOP = 2048
        const val CLASSES = 170
        private const val BINS = 144
        private const val HIDDEN = 128
        private const val HEAD = 32
        private const val LAYERS = 8
        private const val WINDOW = 108
        private const val WEIGHT_BYTES = 5_875_032

        private const val FFT = 32_768
        private const val LOWEST = 32.70319566257483

        /** For every bin: the FFT places it listens to, with the real and imaginary weight of each. */
        private class Kernel(
            val places: IntArray,
            val real: FloatArray,
            val imaginary: FloatArray,
        )

        private val cosine by lazy { FloatArray(FFT / 2) { cos(-2 * PI * it / FFT).toFloat() } }
        private val sine by lazy { FloatArray(FFT / 2) { sin(-2 * PI * it / FFT).toFloat() } }

        private val kernels: List<Kernel> by lazy {
            val ratio = 2.0.pow(1.0 / 24)
            val quality = (ratio * ratio + 1) / (ratio * ratio - 1)
            List(BINS) { bin ->
                val frequency = LOWEST * 2.0.pow(bin / 24.0)
                val length = quality * RATE / frequency
                val start = floor(-length / 2).toInt()
                val size = floor(length / 2).toInt() - start
                var total = 0.0
                val hann = DoubleArray(size) { 0.5 - 0.5 * cos(2 * PI * it / size) }
                for (v in hann) total += abs(v)
                // Scaled as librosa does: by the square root of the length.
                val height = sqrt(length) / total
                val real = FloatArray(FFT)
                val imaginary = FloatArray(FFT)
                for (i in 0 until size) {
                    val n = start + i
                    val angle = 2 * PI * frequency * n / RATE
                    val place = (n + FFT / 2)
                    real[place] = (height * hann[i] * cos(angle)).toFloat()
                    imaginary[place] = (height * hann[i] * sin(angle)).toFloat()
                }
                transform(real, imaginary)
                // Almost all of it sits around one frequency; the rest is left out to save work.
                var top = 0f
                for (f in 0 until FFT) top = maxOf(top, real[f] * real[f] + imaginary[f] * imaginary[f])
                val places = (0 until FFT).filter { real[it] * real[it] + imaginary[it] * imaginary[it] > top * 2.5e-5f }.toIntArray()
                Kernel(places, FloatArray(places.size) { real[places[it]] / FFT }, FloatArray(places.size) { imaginary[places[it]] / FFT })
            }
        }

        private fun transform(
            real: FloatArray,
            imaginary: FloatArray,
        ) {
            var j = 0
            for (i in 1 until FFT) {
                var bit = FFT shr 1
                while (j and bit != 0) {
                    j = j xor bit
                    bit = bit shr 1
                }
                j = j xor bit
                if (i < j) {
                    real[i] = real[j].also { real[j] = real[i] }
                    imaginary[i] = imaginary[j].also { imaginary[j] = imaginary[i] }
                }
            }
            var length = 2
            while (length <= FFT) {
                val stride = FFT / length
                for (k in 0 until length / 2) {
                    val wr = cosine[k * stride]
                    val wi = sine[k * stride]
                    var a = k
                    while (a < FFT) {
                        val b = a + length / 2
                        val tr = real[b] * wr - imaginary[b] * wi
                        val ti = real[b] * wi + imaginary[b] * wr
                        real[b] = real[a] - tr
                        imaginary[b] = imaginary[a] - ti
                        real[a] += tr
                        imaginary[a] += ti
                        a += length
                    }
                }
                length = length shl 1
            }
        }

        /** The log constant-Q spectrum, one row every [HOP] samples, of mono [pcm] at [RATE]. */
        fun spectrum(pcm: ShortArray): Array<FloatArray> {
            val count = pcm.size / HOP + 1
            val out = Array(count) { FloatArray(BINS) }
            val real = FloatArray(FFT)
            val imaginary = FloatArray(FFT)
            // Two frames are transformed at once: one as the real part, one as the imaginary part.
            var t = 0
            while (t < count) {
                for (i in 0 until FFT) {
                    val a = t * HOP - FFT / 2 + i
                    val b = a + HOP
                    real[i] = if (a >= 0 && a < pcm.size) pcm[a] / 32768f else 0f
                    imaginary[i] = if (t + 1 < count && b >= 0 && b < pcm.size) pcm[b] / 32768f else 0f
                }
                transform(real, imaginary)
                for (bin in 0 until BINS) {
                    val kernel = kernels[bin]
                    var ar = 0f
                    var ai = 0f
                    var br = 0f
                    var bi = 0f
                    for (p in kernel.places.indices) {
                        val f = kernel.places[p]
                        val g = (FFT - f) % FFT
                        // The two real signals, taken apart again.
                        val xr = 0.5f * (real[f] + real[g])
                        val xi = 0.5f * (imaginary[f] - imaginary[g])
                        val yr = 0.5f * (imaginary[f] + imaginary[g])
                        val yi = 0.5f * (real[g] - real[f])
                        val kr = kernel.real[p]
                        val ki = kernel.imaginary[p]
                        ar += xr * kr + xi * ki
                        ai += xi * kr - xr * ki
                        br += yr * kr + yi * ki
                        bi += yi * kr - yr * ki
                    }
                    out[t][bin] = ln(sqrt(ar * ar + ai * ai) + 1e-6f)
                    if (t + 1 < count) out[t + 1][bin] = ln(sqrt(br * br + bi * bi) + 1e-6f)
                }
                t += 2
            }
            return out
        }

        /**
         * The scores of every frame, smoothed over about a second, turned into how likely each of the app's
         * chords is: 12 roots times major and minor (as 2 * root, 2 * root + 1), then "no chord".
         */
        fun chords(logits: Array<FloatArray>): Array<FloatArray> {
            val bell = FloatArray(9) { exp(-0.5f * ((it - 4) / 1.5f) * ((it - 4) / 1.5f)) }
            val whole = bell.sum()
            val soft = FloatArray(CLASSES)
            // Where each quality goes: the order is min maj dim aug min6 maj6 min7 minmaj7 maj7 7 dim7 hdim7 sus2 sus4.
            val minor = booleanArrayOf(true, false, true, false, true, false, true, true, false, false, true, true, false, false)
            return Array(logits.size) { t ->
                soft.fill(0f)
                for (k in bell.indices) {
                    val row = logits[(t + k - 4).coerceIn(0, logits.size - 1)]
                    for (c in 0 until CLASSES) soft[c] += row[c] * bell[k] / whole
                }
                var top = soft[0]
                for (v in soft) top = maxOf(top, v)
                val out = FloatArray(25)
                var total = 0f
                for (c in 0 until CLASSES) {
                    val p = exp(soft[c] - top)
                    total += p
                    val to = if (c >= 168) 24 else (c / 14) * 2 + if (minor[c % 14]) 1 else 0
                    out[to] += p
                }
                for (i in out.indices) out[i] /= total
                out
            }
        }
    }
}
