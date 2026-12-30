package com.maxrave.domain

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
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
 * first, and each beat is then named with what comes before and after it in mind.
 *
 * The bass is not read at all. A voice, bass or drums on top of the chords are pushed down first: only what holds still is kept (not a
 * sliding, wavering voice or a drum hit), the broad noise is taken away, and each moment is explained as a
 * sum of notes with their overtones, so an overtone is not counted as a note of its own.
 */
object RvxChordAnalyzer {
    private const val SIZE = 4096
    private const val HOP = 1024
    private const val SILENCE = 24
    // A change of chord on a beat costs this much, and less on the first beat of a bar.
    private const val SWITCH_COST = 0.25f
    private const val BAR_SHARE = 0.3f
    // The same, for the model's scores, which are logarithms of likelihoods.
    private const val MODEL_SWITCH_COST = 2.0f

    // Notes looked for (MIDI numbers), the spectrum bins read, and how the salience is measured.
    private const val LOW_NOTE = 28
    private const val NOTE_COUNT = 68
    private const val BINS = 1600
    private const val STILL = 4
    private const val FLOOR = 24
    private const val OVERTONE = 0.5f
    // A2: below this is mostly the bass player.
    private const val FIRST_GUITAR_NOTE = 45
    private const val PASSES = 15
    private const val STRUCK_RISE = 0.07f
    private val NOTES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    private class Peaks(val notes: FloatArray, val weights: FloatArray, val loudness: Float)

    /**
     * [pcm] is mono 16 bit at [rate]. One entry per beat; `down` marks the first beat of a bar; a silent
     * beat has an empty name.
     *
     * [heard], when given, is what [RvxChordModel.chords] made of the same song: it then names the chords and
     * this file only finds the beats, the bars and the strikes.
     */
    fun analyze(
        pcm: ShortArray,
        rate: Int,
        heard: Array<FloatArray>? = null,
    ): List<RvxChords.Heard> {
        if (pcm.size < SIZE * 2) return emptyList()
        val frames = (pcm.size - SIZE) / HOP + 1
        val beats = beats(onsets(pcm, rate))
        if (beats.isEmpty()) return emptyList()
        val scores = if (heard != null) fromModel(heard, beats) else fromSound(pcm, rate, frames, beats)
        val switch = if (heard != null) MODEL_SWITCH_COST else SWITCH_COST

        // Bars are counted in four, starting where the chord changes most often: that is beat one.
        fun barStart(path: IntArray): Int {
            val changes = IntArray(4)
            for (i in 1 until path.size) if (path[i] != path[i - 1]) changes[i % 4]++
            var first = 0
            for (p in 1 until 4) if (changes[p] > changes[first]) first = p
            return first
        }
        // Once to find the bars, and again with a change on a bar line made easier.
        val rough = barStart(viterbi(scores) { switch })
        val path = viterbi(scores) { if (it % 4 == rough) switch * BAR_SHARE else switch }
        val names = path.map { if (it == SILENCE) "" else NOTES[it / 2] + if (it % 2 == 1) "m" else "" }
        val first = barStart(path)
        val struck = struck(pcm, rate, beats)
        return beats.indices.map { RvxChords.Heard(beats[it], names[it], it % 4 == first, struck[it] && names[it].isNotEmpty()) }
    }

    /** The chord scores of every beat from the trained model: the mean over the beat, as a logarithm. */
    private fun fromModel(
        heard: Array<FloatArray>,
        beats: List<Long>,
    ): Array<FloatArray> {
        val step = RvxChordModel.HOP * 1000.0 / RvxChordModel.RATE
        return Array(beats.size) { i ->
            val from = beats[i]
            val to = beats.getOrNull(i + 1) ?: (from + (if (i > 0) from - beats[i - 1] else 500L))
            val first = kotlin.math.ceil(from / step).toInt().coerceIn(0, heard.size - 1)
            val last = (to / step).toInt().coerceIn(first, heard.size - 1)
            val mean = FloatArray(SILENCE + 1)
            for (t in first..last) for (s in mean.indices) mean[s] += heard[t][s] / (last - first + 1)
            FloatArray(SILENCE + 1) { ln(mean[it] + 0.001f) }
        }
    }

    /** The chord scores of every beat from the notes that sound, used when the model cannot be. */
    private fun fromSound(
        pcm: ShortArray,
        rate: Int,
        frames: Int,
        beats: List<Long>,
    ): Array<FloatArray> {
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

        val salience = salience(pcm, rate, frames, tuning)
        // What sounds during each beat in the guitar's range; the bass below it is left out.
        val chroma = Array(beats.size) { FloatArray(12) }
        val loudness = FloatArray(beats.size)
        val whole = FloatArray(12)
        for (i in beats.indices) {
            val from = beats[i]
            val to = beats.getOrNull(i + 1) ?: (from + (if (i > 0) from - beats[i - 1] else 500L))
            // The frames whose middle falls inside the beat.
            val first = (((from * rate / 1000 - SIZE / 2) + HOP - 1) / HOP).toInt().coerceIn(0, frames - 1)
            val last = (((to * rate / 1000 - SIZE / 2) - 1) / HOP).toInt().coerceIn(first, frames - 1)
            for (t in first..last) {
                loudness[i] += peaks[t].loudness / (last - first + 1)
                for (n in 0 until NOTE_COUNT) {
                    // Lower notes are still fitted above, so their overtones are not mistaken for guitar.
                    val note = LOW_NOTE + n
                    if (note in FIRST_GUITAR_NOTE..88) chroma[i][note % 12] += salience[t][n] / (last - first + 1)
                }
            }
            for (note in 0 until 12) whole[note] += chroma[i][note]
        }
        val inKey = chordsOfKey(whole)
        return Array(beats.size) { score(chroma[it], loudness[it], inKey) }
    }

    /** The likeliest run of chords: a change has to earn its place. */
    private fun viterbi(
        scores: Array<FloatArray>,
        cost: (Int) -> Float,
    ): IntArray {
        val states = SILENCE + 1
        var total = scores[0].copyOf()
        val from = Array(scores.size) { IntArray(states) }
        for (t in 1 until scores.size) {
            var best = 0
            for (s in 1 until states) if (total[s] > total[best]) best = s
            val price = cost(t)
            val next = FloatArray(states)
            for (s in 0 until states) {
                val stay = total[s] >= total[best] - price
                from[t][s] = if (stay) s else best
                next[s] = (if (stay) total[s] else total[best] - price) + scores[t][s]
            }
            total = next
        }
        val path = IntArray(scores.size)
        var state = 0
        for (s in 1 until states) if (total[s] > total[state]) state = s
        for (t in scores.size - 1 downTo 0) {
            path[t] = state
            state = from[t][state]
        }
        return path
    }

    /**
     * How strongly each note sounds at every moment, with voice, drums and overtones pushed down. The
     * overtone fit is non-negative least squares over one template per note (after Mauch and Dixon, 2010).
     */
    private fun salience(
        pcm: ShortArray,
        rate: Int,
        frames: Int,
        tuning: Float,
    ): Array<FloatArray> {
        val hann = FloatArray(SIZE) { (0.5 - 0.5 * cos(2 * PI * it / (SIZE - 1))).toFloat() }
        val cosine = FloatArray(SIZE / 2) { cos(-2 * PI * it / SIZE).toFloat() }
        val sine = FloatArray(SIZE / 2) { sin(-2 * PI * it / SIZE).toFloat() }

        // Each note's template: its overtones up to 3 kHz, each a little weaker, kept as (bin, height).
        val templates =
            Array(NOTE_COUNT) { n ->
                val shape = FloatArray(BINS)
                val fundamental = 440f * 2f.pow((LOW_NOTE + n + tuning - 69f) / 12f)
                var height = 1f
                for (harmonic in 1..8) {
                    val frequency = fundamental * harmonic
                    if (frequency > 3_000f) break
                    val at = frequency * SIZE / rate
                    for (j in at.toInt() - 2 until at.toInt() + 4) {
                        val distance = (j - at) / 2f
                        if (j in 0 until BINS && kotlin.math.abs(distance) < 1f) shape[j] += height * 0.5f * (1f + cos(PI.toFloat() * distance))
                    }
                    height *= OVERTONE
                }
                var length = 0f
                for (v in shape) length += v * v
                if (length > 0f) for (j in shape.indices) shape[j] /= sqrt(length)
                shape
            }
        val used = Array(NOTE_COUNT) { n -> (0 until BINS).filter { templates[n][it] > 0f }.toIntArray() }
        val overlap =
            Array(NOTE_COUNT) { a ->
                FloatArray(NOTE_COUNT) { b ->
                    var sum = 0f
                    for (j in used[a]) sum += templates[a][j] * templates[b][j]
                    sum
                }
            }

        val real = FloatArray(SIZE)
        val imaginary = FloatArray(SIZE)

        fun magnitudes(t: Int): FloatArray {
            // Past either end the song is mirrored.
            val at = if (t < 0) -t - 1 else if (t >= frames) 2 * frames - 1 - t else t
            val start = at.coerceIn(0, frames - 1) * HOP
            for (i in 0 until SIZE) {
                real[i] = pcm[start + i] / 32768f * hann[i]
                imaginary[i] = 0f
            }
            transform(real, imaginary, cosine, sine)
            return FloatArray(BINS) { sqrt(real[it] * real[it] + imaginary[it] * imaginary[it]) }
        }

        val recent = Array(STILL * 2 + 1) { magnitudes(it - STILL) }
        val window = FloatArray(STILL * 2 + 1)
        val still = FloatArray(BINS)
        val clean = FloatArray(BINS)
        val around = FloatArray(FLOOR * 2 + 1)

        val wanted = FloatArray(NOTE_COUNT)
        return Array(frames) { t ->
            if (t > 0) recent[(t - 1) % recent.size] = magnitudes(t + STILL)
            // The middle value over about a second: a held note stays, a wavering voice or a hit does not.
            for (bin in 0 until BINS) {
                // Nine values only: sorted by insertion.
                for (k in window.indices) {
                    val value = recent[k][bin]
                    var i = k - 1
                    while (i >= 0 && window[i] > value) {
                        window[i + 1] = window[i]
                        i--
                    }
                    window[i + 1] = value
                }
                still[bin] = window[STILL]
            }
            // Take away the broad noise around each bin, then even out loud and soft notes. The bins around
            // are kept sorted while sliding along, one leaving and one coming in.
            fun mirrored(j: Int) = still[if (j < 0) -j - 1 else if (j >= BINS) 2 * BINS - 1 - j else j]
            for (k in around.indices) around[k] = mirrored(k - FLOOR)
            around.sort()
            for (bin in 0 until BINS) {
                if (bin > 0) {
                    val leaving = mirrored(bin - FLOOR - 1)
                    val coming = mirrored(bin + FLOOR)
                    var i = around.binarySearch(leaving)
                    while (i + 1 < around.size && around[i + 1] < coming) {
                        around[i] = around[i + 1]
                        i++
                    }
                    while (i > 0 && around[i - 1] > coming) {
                        around[i] = around[i - 1]
                        i--
                    }
                    around[i] = coming
                }
                val over = still[bin] - around[FLOOR]
                clean[bin] = if (over > 0f) over.pow(0.4f) else 0f
            }
            val notes = FloatArray(NOTE_COUNT)
            for (n in 0 until NOTE_COUNT) {
                var sum = 0f
                for (j in used[n]) sum += clean[j] * templates[n][j]
                wanted[n] = sum
                notes[n] = sum
            }
            val next = FloatArray(NOTE_COUNT)
            repeat(PASSES) {
                for (a in 0 until NOTE_COUNT) {
                    var explained = 1e-9f
                    for (b in 0 until NOTE_COUNT) explained += overlap[a][b] * notes[b]
                    next[a] = notes[a] * wanted[a] / explained
                }
                next.copyInto(notes)
            }
            notes
        }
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
        for (chord in 0 until SILENCE) {
            val root = chord / 2
            val third = if (chord % 2 == 1) 3 else 4
            val dot = (chroma[root] - mean) + 0.85f * (chroma[(root + third) % 12] - mean) + 0.85f * (chroma[(root + 7) % 12] - mean)
            var value = dot / (sqrt(norm) * 1.37f)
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
