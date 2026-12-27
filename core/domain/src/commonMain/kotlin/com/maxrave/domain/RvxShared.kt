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

    /** A chord from [ms] on; an empty name is silence. */
    data class Heard(val ms: Long, val name: String)

    /** A chord as written under one line: it fills from [from] until [to]. */
    data class Span(val from: Long, val to: Long, val name: String)

    fun publish(
        videoId: String,
        sheet: List<Heard>,
    ) {
        // A few songs are enough to keep in memory; each is also saved by the player.
        val kept = sheets.value.entries.toList().takeLast(19).associate { it.key to it.value }
        sheets.value = kept + (videoId to sheet)
    }

    /** The chords of one line, from [from] up to [to]: the one still ringing when it starts, then each change. */
    fun between(
        sheet: List<Heard>,
        from: Long,
        to: Long,
    ): List<Span> {
        val ringing = sheet.lastOrNull { it.ms <= from }
        val changes = sheet.filter { it.ms > from && it.ms < to }
        val starts = listOfNotNull(ringing?.copy(ms = from)) + changes
        // Where the last chord of the line stops: the next change in the song, or the end of the line.
        val after = sheet.firstOrNull { it.ms >= to }?.ms ?: Long.MAX_VALUE
        return starts.mapIndexedNotNull { i, heard ->
            if (heard.name.isEmpty()) {
                null
            } else {
                val end = starts.getOrNull(i + 1)?.ms ?: minOf(to, after, heard.ms + 4_000)
                Span(heard.ms, end, heard.name)
            }
        }.take(16)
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
