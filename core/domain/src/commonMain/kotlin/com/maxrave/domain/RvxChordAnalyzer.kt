package com.maxrave.domain

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Reads a whole song at once and writes down its major and minor chords with their times, so they can be
 * shown before they are played. An estimate from the sound, not the official chart.
 *
 * Seeing the whole song is what makes it steadier than listening live: the tuning and the key are measured
 * first, and each moment is then named with what comes before and after it in mind.
 */
object RvxChordAnalyzer {
    private const val SIZE = 4096
    private const val HOP = 1024
    private const val SILENCE = 24
    private const val SWITCH_COST = 1.0f
    private const val SHORTEST_MS = 400L
    private val NOTES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    private class Peaks(val notes: FloatArray, val weights: FloatArray, val loudness: Float)

    /** [pcm] is mono 16 bit at [rate]. A silent stretch is an entry with an empty name. */
    fun analyze(
        pcm: ShortArray,
        rate: Int,
    ): List<RvxChords.Heard> {
        if (pcm.size < SIZE * 2) return emptyList()
        val frames = (pcm.size - SIZE) / HOP + 1
        val peaks = spectra(pcm, rate, frames)

        // How far the recording sits from concert pitch, in semitones.
        var x = 0.0
        var y = 0.0
        for (frame in peaks) {
            for (i in frame.notes.indices) {
                val angle = 2 * PI * frame.notes[i]
                x += frame.weights[i] * cos(angle)
                y += frame.weights[i] * sin(angle)
            }
        }
        val tuning = (atan2(y, x) / (2 * PI)).toFloat()

        val chroma = Array(frames) { FloatArray(12) }
        val bass = Array(frames) { FloatArray(12) }
        val whole = FloatArray(12)
        for (t in 0 until frames) {
            val frame = peaks[t]
            for (i in frame.notes.indices) {
                val note = (frame.notes[i] - tuning).roundToInt()
                if (note !in 36..88) continue
                chroma[t][note % 12] += frame.weights[i]
                if (note <= 52) bass[t][note % 12] += frame.weights[i]
                whole[note % 12] += frame.weights[i]
            }
        }
        val inKey = chordsOfKey(whole)

        // One Viterbi pass: a change of chord has to earn its place over several moments.
        val states = SILENCE + 1
        var total = FloatArray(states)
        val from = Array(frames) { IntArray(states) }
        val around = FloatArray(12)
        val low = FloatArray(12)
        for (t in 0 until frames) {
            around.fill(0f)
            low.fill(0f)
            for (n in (t - 2).coerceAtLeast(0)..(t + 2).coerceAtMost(frames - 1)) {
                for (i in 0 until 12) {
                    around[i] += chroma[n][i]
                    low[i] += bass[n][i]
                }
            }
            val scores = score(around, low, peaks[t].loudness, inKey)
            var best = 0
            for (s in 1 until states) if (total[s] > total[best]) best = s
            val next = FloatArray(states)
            for (s in 0 until states) {
                val stay = t == 0 || total[s] >= total[best] - SWITCH_COST
                from[t][s] = if (stay) s else best
                next[s] = (if (stay) total[s] else total[best] - SWITCH_COST) + scores[s]
            }
            total = next
        }
        val path = IntArray(frames)
        var state = 0
        for (s in 1 until states) if (total[s] > total[state]) state = s
        for (t in frames - 1 downTo 0) {
            path[t] = state
            state = from[t][state]
        }

        val onsets = onsets(pcm, rate)
        val out = ArrayList<RvxChords.Heard>()
        for (t in 0 until frames) {
            if (t > 0 && path[t] == path[t - 1]) continue
            val middle = if (t == 0) 0L else (t * HOP + SIZE / 2) * 1000L / rate
            val at = if (t == 0) 0L else snap(middle, onsets)
            val name = if (path[t] == SILENCE) "" else NOTES[path[t] / 2] + if (path[t] % 2 == 1) "m" else ""
            // A blink of a chord is noise: the newer one takes its place.
            val previous = out.lastOrNull()
            if (previous != null && at - previous.ms < SHORTEST_MS) {
                out.removeAt(out.lastIndex)
                if (out.lastOrNull()?.name != name) out += RvxChords.Heard(previous.ms, name)
            } else if (previous?.name != name) {
                out += RvxChords.Heard(at, name)
            }
        }
        return out
    }

    private fun score(
        chroma: FloatArray,
        bass: FloatArray,
        loudness: Float,
        inKey: Set<Int>,
    ): FloatArray {
        val scores = FloatArray(SILENCE + 1)
        if (loudness < 0.008f) {
            scores[SILENCE] = 1f
            return scores
        }
        scores[SILENCE] = 0.15f
        val mean = chroma.sum() / 12
        var norm = 0f
        for (value in chroma) norm += (value - mean) * (value - mean)
        if (norm <= 0f) return scores
        var lowest = 0f
        for (value in bass) if (value > lowest) lowest = value
        for (chord in 0 until SILENCE) {
            val root = chord / 2
            val third = if (chord % 2 == 1) 3 else 4
            val dot = (chroma[root] - mean) + 0.85f * (chroma[(root + third) % 12] - mean) + 0.85f * (chroma[(root + 7) % 12] - mean)
            var value = dot / (sqrt(norm) * 1.37f)
            // The bass usually plays the root, which tells C from Am and Em.
            if (lowest > 0f) value += 0.18f * bass[root] / lowest
            if (chord in inKey) value += 0.07f
            scores[chord] = value
        }
        return scores
    }

    /** The six everyday chords of the key the song is most likely in. */
    private fun chordsOfKey(whole: FloatArray): Set<Int> {
        val major = floatArrayOf(6.35f, 2.23f, 3.48f, 2.33f, 4.38f, 4.09f, 2.52f, 5.19f, 2.39f, 3.66f, 2.29f, 2.88f)
        val minor = floatArrayOf(6.33f, 2.68f, 3.52f, 5.38f, 2.60f, 3.53f, 2.54f, 4.75f, 3.98f, 2.69f, 3.34f, 3.17f)
        val mean = whole.sum() / 12
        var best = -Float.MAX_VALUE
        var tonic = 0
        for (root in 0 until 12) {
            for (isMinor in listOf(false, true)) {
                val profile = if (isMinor) minor else major
                val middle = profile.sum() / 12
                var dot = 0f
                var size = 0f
                for (i in 0 until 12) {
                    dot += (whole[(root + i) % 12] - mean) * (profile[i] - middle)
                    size += (profile[i] - middle) * (profile[i] - middle)
                }
                val match = dot / sqrt(size)
                if (match > best) {
                    best = match
                    // A minor key shares its chords with the major key three semitones up.
                    tonic = if (isMinor) (root + 3) % 12 else root
                }
            }
        }
        fun chord(step: Int, isMinor: Boolean) = ((tonic + step) % 12) * 2 + if (isMinor) 1 else 0
        return setOf(chord(0, false), chord(2, true), chord(4, true), chord(5, false), chord(7, false), chord(9, true))
    }

    /** The clear notes of every moment: the peaks of its spectrum, as fractional MIDI note numbers. */
    private fun spectra(
        pcm: ShortArray,
        rate: Int,
        frames: Int,
    ): Array<Peaks> {
        val hann = FloatArray(SIZE) { (0.5 - 0.5 * cos(2 * PI * it / (SIZE - 1))).toFloat() }
        val real = FloatArray(SIZE)
        val imaginary = FloatArray(SIZE)
        val magnitude = FloatArray(SIZE / 2)
        val cosine = FloatArray(SIZE / 2) { cos(-2 * PI * it / SIZE).toFloat() }
        val sine = FloatArray(SIZE / 2) { sin(-2 * PI * it / SIZE).toFloat() }
        val first = 60 * SIZE / rate
        val last = (1_400 * SIZE / rate).coerceAtMost(SIZE / 2 - 2)
        return Array(frames) { t ->
            var energy = 0f
            for (i in 0 until SIZE) {
                val sample = pcm[t * HOP + i] / 32768f
                energy += sample * sample
                real[i] = sample * hann[i]
                imaginary[i] = 0f
            }
            transform(real, imaginary, cosine, sine)
            var top = 0f
            for (bin in first - 1..last + 1) {
                magnitude[bin] = sqrt(real[bin] * real[bin] + imaginary[bin] * imaginary[bin])
                if (magnitude[bin] > top) top = magnitude[bin]
            }
            val notes = ArrayList<Float>()
            val weights = ArrayList<Float>()
            for (bin in first..last) {
                val here = magnitude[bin]
                val left = magnitude[bin - 1]
                val right = magnitude[bin + 1]
                if (here <= left || here < right || here < top * 0.04f) continue
                val bend = left - 2 * here + right
                val shift = if (bend == 0f) 0f else 0.5f * (left - right) / bend
                val frequency = (bin + shift) * rate / SIZE
                notes += 12f * ln(frequency / 440f) / ln(2f) + 69f
                weights += sqrt(here)
            }
            Peaks(notes.toFloatArray(), weights.toFloatArray(), sqrt(energy / SIZE))
        }
    }

    /** Times (ms) where something is struck: a strum, a kick, a new note. */
    private fun onsets(
        pcm: ShortArray,
        rate: Int,
    ): List<Long> {
        val step = rate / 100
        val level = FloatArray(pcm.size / step) { n ->
            var sum = 0f
            for (i in n * step until (n + 1) * step) {
                val edge = (pcm[i] - if (i > 0) pcm[i - 1].toInt() else 0) / 32768f
                sum += edge * edge
            }
            ln(1e-6f + sum / step)
        }
        val rise = FloatArray(level.size) { if (it == 0) 0f else (level[it] - level[it - 1]).coerceAtLeast(0f) }
        val usual = if (rise.isEmpty()) 0f else rise.sum() / rise.size
        return rise.indices.filter { rise[it] > usual * 3 && rise[it] > 0.7f }.map { it * 10L }
    }

    /** A chord change nearly always falls on a strike, so the nearest one is taken when it is close. */
    private fun snap(
        ms: Long,
        onsets: List<Long>,
    ): Long {
        var low = 0
        var high = onsets.size
        while (low < high) {
            val mid = (low + high) / 2
            if (onsets[mid] < ms) low = mid + 1 else high = mid
        }
        val near = listOfNotNull(onsets.getOrNull(low - 1), onsets.getOrNull(low)).minByOrNull { kotlin.math.abs(it - ms) }
        return if (near != null && kotlin.math.abs(near - ms) <= 180) near else ms
    }

    private fun transform(
        real: FloatArray,
        imaginary: FloatArray,
        cosine: FloatArray,
        sine: FloatArray,
    ) {
        var j = 0
        for (i in 1 until SIZE) {
            var bit = SIZE shr 1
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
        while (length <= SIZE) {
            val stride = SIZE / length
            var start = 0
            while (start < SIZE) {
                for (k in 0 until length / 2) {
                    val a = start + k
                    val b = a + length / 2
                    val wr = cosine[k * stride]
                    val wi = sine[k * stride]
                    val tr = real[b] * wr - imaginary[b] * wi
                    val ti = real[b] * wi + imaginary[b] * wr
                    real[b] = real[a] - tr
                    imaginary[b] = imaginary[a] - ti
                    real[a] += tr
                    imaginary[a] += ti
                }
                start += length
            }
            length = length shl 1
        }
    }
}
