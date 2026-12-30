package com.maxrave.domain

import kotlinx.coroutines.flow.MutableStateFlow

/** Guitar chord view: the whole song is read ahead, so its chords are on screen before they are played. */
object RvxChords {
    val enabled = MutableStateFlow(false)

    /** The song the screen wants chords for; the player reads it and fills [sheets]. */
    val wanted = MutableStateFlow<String?>(null)

    /** Finished songs. A song that is wanted but in neither map is still being read. */
    val sheets = MutableStateFlow<Map<String, List<Heard>>>(emptyMap())

    /** Songs whose audio could not be read. */
    val failed = MutableStateFlow<Set<String>>(emptySet())

    /** The chord of the beat at [ms]; [down] marks the first beat of a bar; an empty name is silence. */
    data class Heard(val ms: Long, val name: String, val down: Boolean = false, val struck: Boolean = true, val guitar: Boolean = true)

    /** Strum only where a guitar is heard. Off, the default: wherever a note is struck. */
    val guitarOnly = MutableStateFlow(false)

    /** One beat as written under a line: it fills from [from] until [to]. */
    data class Span(val from: Long, val to: Long, val name: String, val down: Boolean = false, val struck: Boolean = true)

    /** Practising: how fast the song is played while the chords are on, 1 being normal. */
    val speed = MutableStateFlow(1f)

    /** A part of a song played over and over. */
    data class Loop(val videoId: String, val from: Long, val to: Long)

    val loop = MutableStateFlow<Loop?>(null)

    /**
     * The shift picked by hand for a song, in semitones; negative is the same as a capo on that fret.
     * A song that is not here uses [easiestShift].
     */
    val shifts = MutableStateFlow<Map<String, Int>>(emptyMap())

    /**
     * Chords put right by hand: for a song, the beat's own time and its chord in the recording's key.
     * They win over what was read.
     */
    val fixes = MutableStateFlow<Map<String, Map<Long, String>>>(emptyMap())

    /** A fix still belongs to its beat if a newer reading moved that beat a little. */
    fun fixFor(
        fixes: Map<Long, String>,
        ms: Long,
    ): String? = fixes[ms] ?: fixes.entries.firstOrNull { kotlin.math.abs(it.key - ms) <= 120 }?.value

    /** How many milliseconds later than read a song's chords are shown; negative is earlier. */
    val delays = MutableStateFlow<Map<String, Int>>(emptyMap())

    private val NOTES = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    /** The beginner shapes: nothing here needs a full barre (F is the small four string one). */
    private val OPEN =
        mapOf(
            "C" to listOf(-1, 3, 2, 0, 1, 0),
            "D" to listOf(-1, -1, 0, 2, 3, 2),
            "E" to listOf(0, 2, 2, 1, 0, 0),
            "G" to listOf(3, 2, 0, 0, 0, 3),
            "F" to listOf(-1, -1, 3, 2, 1, 1),
            "A" to listOf(-1, 0, 2, 2, 2, 0),
            "Am" to listOf(-1, 0, 2, 2, 1, 0),
            "Dm" to listOf(-1, -1, 0, 2, 3, 1),
            "Em" to listOf(0, 2, 2, 0, 0, 0),
        )

    fun transpose(
        name: String,
        semitones: Int,
    ): String {
        val minor = name.endsWith("m")
        val root = NOTES.indexOf(name.removeSuffix("m"))
        if (root < 0) return name
        return NOTES[(root + semitones).mod(12)] + if (minor) "m" else ""
    }

    /** Frets from the low E string to the high one, -1 for a string that is not played; null for silence. */
    fun shape(name: String): List<Int>? {
        OPEN[name]?.let { return it }
        val minor = name.endsWith("m")
        val root = NOTES.indexOf(name.removeSuffix("m"))
        if (root < 0) return null
        // A barre with its root on the low E string or on the A string, whichever sits lower on the neck.
        val onE = (root - 4).mod(12)
        val onA = (root - 9).mod(12)
        return if (onE <= onA) {
            listOf(onE, onE + 2, onE + 2, if (minor) onE else onE + 1, onE, onE)
        } else {
            listOf(-1, onA, onA + 2, onA + 2, if (minor) onA + 1 else onA + 2, onA)
        }
    }

    fun shiftFor(
        videoId: String,
        sheet: List<Heard>,
        chosen: Map<String, Int>,
    ): Int = chosen[videoId] ?: easiestShift(sheet)

    /** The sheet as it is shown: in the chosen key and moved by the chosen timing. */
    fun view(
        sheet: List<Heard>,
        shift: Int,
        delayMs: Int,
        onlyGuitar: Boolean = guitarOnly.value,
        fixed: Map<Long, String> = emptyMap(),
    ): List<Heard> =
        sheet.map { read ->
            val fix = if (fixed.isEmpty()) null else fixFor(fixed, read.ms)
            val it = if (fix == null) read else read.copy(name = fix, struck = fix.isNotEmpty(), guitar = true)
            it.copy(
                struck = it.struck && (it.guitar || !onlyGuitar),
                ms = (it.ms + delayMs).coerceAtLeast(0L),
                name = if (it.name.isEmpty()) "" else transpose(it.name, shift),
            )
        }

    /** The capo (given as a shift of 0 to -7) that lets most of the song be played with beginner shapes. */
    fun easiestShift(sheet: List<Heard>): Int {
        // How long each chord sounds, so a passing one counts for little.
        val length = HashMap<String, Long>()
        sheet.forEachIndexed { i, heard ->
            if (heard.name.isEmpty()) return@forEachIndexed
            val end = sheet.getOrNull(i + 1)?.ms ?: (heard.ms + 4_000)
            length[heard.name] = (length[heard.name] ?: 0L) + (end - heard.ms)
        }
        // A higher fret has to earn it: each one costs one part in a hundred of the song.
        val total = length.values.sum()
        return (0 downTo -7).maxByOrNull { shift ->
            length.entries.sumOf { (name, ms) -> if (transpose(name, shift) in OPEN) ms else 0L } + shift * total / 100
        } ?: 0
    }

    fun publish(
        videoId: String,
        sheet: List<Heard>,
    ) {
        // A few songs are enough to keep in memory; each is also saved by the player.
        val kept = sheets.value.entries.toList().takeLast(19).associate { it.key to it.value }
        sheets.value = kept + (videoId to sheet)
    }

    /** The beats of one line, from [from] up to [to]. A beat just before the line starts belongs to it. */
    fun between(
        sheet: List<Heard>,
        from: Long,
        to: Long,
    ): List<Span> {
        val end = if (to == Long.MAX_VALUE) to else to - 150
        val out = ArrayList<Span>()
        for (i in sheet.indices) {
            val beat = sheet[i]
            if (beat.ms < from - 150 || beat.ms >= end || beat.name.isEmpty()) continue
            val next = sheet.getOrNull(i + 1)?.ms ?: (beat.ms + 600)
            out += Span(beat.ms, minOf(next, beat.ms + 2_000), beat.name, beat.down, beat.struck)
            if (out.size == 48) break
        }
        return out
    }
}

/**
 * "Never stop the music": the main switch and what it covers. Kept on this phone.
 */
object RvxKeepPlaying {
    val enabled = MutableStateFlow(false)

    /** Sound from other apps (a status video, a voice note, a game) neither pauses nor lowers the song. */
    val otherSound = MutableStateFlow(true)

    /** Closing the app leaves the song playing. */
    val appClosed = MutableStateFlow(true)

    val ignoresOtherSound: Boolean get() = enabled.value && otherSound.value
    val outlivesApp: Boolean get() = enabled.value && appClosed.value
}

/**
 * Lyric lines rewritten by hand, for this phone only: the stored and shared lyrics are never changed.
 * For a song, the line's [key] and the text shown instead.
 */
object RvxLyricEdits {
    val edits = MutableStateFlow<Map<String, Map<String, String>>>(emptyMap())

    fun key(
        index: Int,
        words: String,
    ) = "$index:${words.hashCode()}"

    /** A blank [text] brings the line's own words back. */
    fun set(
        videoId: String,
        key: String,
        text: String,
    ) {
        val clean = text.replace('\t', ' ').replace('\n', ' ').trim()
        val song = edits.value[videoId].orEmpty()
        val changed = if (clean.isEmpty()) song - key else song + (key to clean)
        edits.value = if (changed.isEmpty()) edits.value - videoId else edits.value + (videoId to changed)
    }
}

/** Anonymous visitor cookie, used only while no account cookie exists. Kept in memory. */
object RvxGuest {
    var cookie: String? = null
}

/** When playback last stopped, in wall clock milliseconds. */
object RvxPlayback {
    @kotlin.concurrent.Volatile
    var pausedAt = 0L
}
