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
 * The result has one entry for every beat, so a player can see when to strum and not only what. A beat
 * where no pitched note is struck (held, only drums, silent) is marked so, and nothing is strummed there.
 * The sound alone does not tell a guitar from another instrument.
 *
 * Seeing the whole song is what makes it steadier than listening live: the tuning and the key are measured
 * first, and each moment is then named with what comes before and after it in mind.
 */
object RvxChordAnalyzer {
    private const val SIZE = 4096
    private const val HOP = 1024
    private const val SILENCE = 24
    private const val SWITCH_COST = 1.0f
    private const val STRUCK_RISE = 0.07f
    private val NOTES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    private class Peaks(val notes: FloatArray, val weights: FloatArray, val loudness: Float)

    /**
     * [pcm] is mono 16 bit at [rate]. One entry per beat; `down` marks the first beat of a bar; a silent
     * beat has an empty name.
     */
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

        val beats = beats(onsets(pcm, rate))
        if (beats.isEmpty()) return emptyList()

        // Each beat takes the chord that fills most of it.
        val names = ArrayList<String>(beats.size)
        val count = IntArray(states)
        for (i in beats.indices) {
            val from = beats[i]
            val to = beats.getOrNull(i + 1) ?: (from + (if (i > 0) from - beats[i - 1] else 500L))
            count.fill(0)
            // The frame whose middle is nearest each tenth of the beat.
            for (part in 1..9) {
                val ms = from + (to - from) * part / 10
                val frame = ((ms * rate / 1000 - SIZE / 2) / HOP).toInt().coerceIn(0, frames - 1)
                count[path[frame]]++
            }
            var chosen = 0
            for (s in 1 until states) if (count[s] > count[chosen]) chosen = s
            names += if (chosen == SILENCE) "" else NOTES[chosen / 2] + if (chosen % 2 == 1) "m" else ""
        }

        // Bars are counted in four, starting where the chord changes most often: that is beat one.
        val changes = IntArray(4)
        for (i in 1 until names.size) if (names[i] != names[i - 1]) changes[i % 4]++
        var first = 0
        for (p in 1 until 4) if (changes[p] > changes[first]) first = p
        val struck = struck(pcm, rate, beats)
        return beats.indices.map { RvxChords.Heard(beats[it], names[it], it % 4 == first, struck[it] && names[it].isNotEmpty()) }
    }

    /**
     * Whether a pitched note is struck on each beat. What sounds just after it is compared with just
     * before it; only what is still there a moment later counts, which leaves out drum hits.
     */
    private fun struck(
        pcm: ShortArray,
        rate: Int,
        beats: List<Long>,
    ): BooleanArray {
        val window = rate * 128 / 1_000
        val hann = FloatArray(window) { (0.5 - 0.5 * cos(2 * PI * it / (window - 1))).toFloat() }
        val cosine = FloatArray(SIZE / 2) { cos(-2 * PI * it / SIZE).toFloat() }
        val sine = FloatArray(SIZE / 2) { sin(-2 * PI * it / SIZE).toFloat() }
        // Above the bass drum and the bass, up to where a guitar's chords sit.
        val first = 150 * SIZE / rate
        val last = 1_500 * SIZE / rate

        fun spectrum(start: Int): FloatArray {
            val real = FloatArray(SIZE)
            val imaginary = FloatArray(SIZE)
            for (i in 0 until window) {
                val at = start + i
                if (at >= 0 && at < pcm.size) real[i] = pcm[at] / 32768f * hann[i]
            }
            transform(real, imaginary, cosine, sine)
            return FloatArray(last - first) { sqrt(real[first + it] * real[first + it] + imaginary[first + it] * imaginary[first + it]) }
        }
        val rise = FloatArray(beats.size)
        val level = FloatArray(beats.size)
        val clear = BooleanArray(beats.size)
        for (i in beats.indices) {
            val at = (beats[i] * rate / 1_000).toInt()
            val before = spectrum(at - window - rate / 20)
            val soon = spectrum(at + rate * 3 / 100)
            val later = spectrum(at + rate * 11 / 100)
            var gained = 0f
            var held = 0f
            for (bin in soon.indices) {
                val lasting = minOf(soon[bin], later[bin])
                held += lasting
                gained += (lasting - before[bin]).coerceAtLeast(0f)
            }
            // Pitched notes stand well above the rest; noise and cymbals do not.
            var peak = 0f
            for (bin in soon.indices) peak = maxOf(peak, minOf(soon[bin], later[bin]))
            clear[i] = held > 0f && peak * soon.size > held * 6f
            level[i] = held
            rise[i] = if (held > 0f) gained / held else 0f
        }
        val usual = level.sorted().getOrElse(level.size / 2) { 0f }
        return BooleanArray(beats.size) { clear[it] && rise[it] > STRUCK_RISE && level[it] > usual * 0.05f }
    }

    /**
     * The beat times. The tempo is the spacing at which the strikes best repeat; the beats are then the
     * run of moments, about that far apart, that lands on the most strikes (after Ellis, 2007).
     */
    private fun beats(strength: FloatArray): List<Long> {
        val n = strength.size
        if (n < 200) return emptyList()
        val smooth = FloatArray(n) { t ->
            var sum = 0f
            for (d in -3..3) sum += (strength.getOrElse(t + d) { 0f }) * (4 - kotlin.math.abs(d)) / 4f
            sum
        }
        val mean = smooth.sum() / n
        var spread = 0f
        for (v in smooth) spread += (v - mean) * (v - mean)
        spread = sqrt(spread / n)
        if (spread <= 0f) return emptyList()
        for (t in 0 until n) smooth[t] /= spread

        // 60 to 180 beats a minute, in steps of 10 ms; middling tempos are a little preferred.
        var period = 50
        var best = -Float.MAX_VALUE
        val centred = mean / spread
        for (lag in 33..100) {
            var sum = 0f
            for (t in lag until n) sum += (smooth[t] - centred) * (smooth[t - lag] - centred)
            val octaves = ln(lag / 55f) / ln(2f)
            val value = sum / (n - lag) * kotlin.math.exp(-0.5f * (octaves / 0.9f) * (octaves / 0.9f))
            if (value > best) {
                best = value
                period = lag
            }
        }

        val total = FloatArray(n)
        val back = IntArray(n) { -1 }
        for (t in 0 until n) {
            var top = 0f
            var at = -1
            for (p in (t - period * 2).coerceAtLeast(0)..(t - period / 2)) {
                val off = ln((t - p).toFloat() / period)
                val value = total[p] - 100f * off * off
                if (at < 0 || value > top) {
                    top = value
                    at = p
                }
            }
            total[t] = smooth[t] + if (at >= 0 && top > 0f) top else 0f
            back[t] = if (top > 0f) at else -1
        }
        var t = (n - period).coerceAtLeast(0)
        for (i in t until n) if (total[i] > total[t]) t = i
        val out = ArrayList<Long>()
        while (t >= 0) {
            out += t * 10L
            t = back[t]
        }
        out.reverse()
        // Keep counting through a quiet opening and a fade at the end.
        while (out.isNotEmpty() && out.first() >= period * 10L) out.add(0, out.first() - period * 10L)
        while (out.isNotEmpty() && out.last() + period * 10L < n * 10L) out.add(out.last() + period * 10L)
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

    /** How hard something is struck at every 10 ms: a strum, a kick, a new note. */
    private fun onsets(
        pcm: ShortArray,
        rate: Int,
    ): FloatArray {
        val step = rate / 100
        val level = FloatArray(pcm.size / step) { n ->
            var sum = 0f
            for (i in n * step until (n + 1) * step) {
                val edge = (pcm[i] - if (i > 0) pcm[i - 1].toInt() else 0) / 32768f
                sum += edge * edge
            }
            ln(1e-4f + sum / step)
        }
        return FloatArray(level.size) { if (it == 0) 0f else (level[it] - level[it - 1]).coerceAtLeast(0f) }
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
