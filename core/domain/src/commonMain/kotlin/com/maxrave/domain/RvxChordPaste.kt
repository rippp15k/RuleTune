package com.maxrave.domain

/**
 * Chords the user copied from somewhere and pasted in. A chord sheet has no times, so they are placed
 * with the song's synced lyrics. Only major and minor are kept, which is what the guitar can shape.
 */
object RvxChordPaste {
    class Timed(val ms: Long, val words: String)

    class Result(val beats: List<RvxChords.Heard>, val percent: Int)

    /** A line of the pasted sheet: its words, and each chord with its column. */
    private class Written(val words: String, val chords: List<Pair<Int, String>>)

    private val NOTES = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    private val CHORD = Regex("""^([A-G])([#b]?)((?:maj|min|dim|aug|sus|add|m|M|[0-9]|\+|-5)*)(?:/[A-G][#b]?)?$""")
    private val INLINE = Regex("""\[([^\]]{1,12})\]""")
    private val TOKEN = Regex("""[^\s|()\[\]]+""")
    private val FILLER = Regex("""^(-+|\.+|x\d+|\d+x|[Ii]ntro|[Rr]eff?|[Cc]horus|[Vv]erse|[Bb]ridge|[Ii]nterlude|[Oo]utro|[Mm]usik|[Cc]oda)[:.]?$""")
    private val CAPO = Regex("""capo\D{0,12}(\d{1,2})""", RegexOption.IGNORE_CASE)

    private fun chord(token: String, up: Int): String? {
        val found = CHORD.find(token) ?: return null
        val (root, sign, kind) = found.destructured
        var at = NOTES.indexOf(root)
        if (sign == "#") at++ else if (sign == "b") at--
        val minor = (kind.startsWith("m") && !kind.startsWith("maj")) || kind.startsWith("dim")
        return NOTES[(at + up).mod(12)] + if (minor) "m" else ""
    }

    private fun sheet(text: String): List<Written> {
        val up = CAPO.find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val out = ArrayList<Written>()
        var above: List<Pair<Int, String>>? = null

        fun flush() {
            above?.let { out.add(Written("", it)) }
            above = null
        }
        for (raw in text.replace("\t", "    ").lines()) {
            if (raw.isBlank() || CAPO.containsMatchIn(raw)) continue
            if (INLINE.findAll(raw).any { chord(it.groupValues[1], 0) != null }) {
                flush()
                val words = StringBuilder()
                val chords = ArrayList<Pair<Int, String>>()
                var from = 0
                for (mark in INLINE.findAll(raw)) {
                    words.append(raw, from, mark.range.first)
                    chord(mark.groupValues[1], up)?.let { chords.add(words.length to it) }
                    from = mark.range.last + 1
                }
                words.append(raw.substring(from))
                out.add(Written(words.toString(), chords))
                continue
            }
            val tokens = TOKEN.findAll(raw).filterNot { FILLER.matches(it.value) }.toList()
            val chords = tokens.mapNotNull { token -> chord(token.value, up)?.let { token.range.first to it } }
            when {
                chords.isNotEmpty() && chords.size == tokens.size -> {
                    flush()
                    above = chords
                }
                // A heading such as "Reff:" on its own.
                tokens.isEmpty() -> flush()
                else -> {
                    out.add(Written(raw, above.orEmpty()))
                    above = null
                }
            }
        }
        flush()
        return out
    }

    /** Letters and digits only, each with where it stood in [text]. */
    private fun bare(text: String): Pair<String, List<Int>> {
        val at = text.indices.filter { text[it].isLetterOrDigit() }
        return at.joinToString("") { text[it].lowercase() } to at
    }

    private fun pairsOf(text: String) = (0 until text.length - 1).mapTo(HashSet()) { text.substring(it, it + 2) }

    /** Null when the text holds no chords, or its words do not fit these lyrics. */
    fun align(
        text: String,
        lines: List<Timed>,
    ): Result? {
        val sheet = sheet(text)
        if (sheet.none { it.chords.isNotEmpty() }) return null
        // Each written line, and each two in a row, since lyrics may break their lines elsewhere.
        val worded = sheet.filter { bare(it.words).first.length > 1 }
        val candidates =
            worded +
                worded.zipWithNext { a, b ->
                    val shift = a.words.length + 1
                    Written(a.words + " " + b.words, a.chords + b.chords.map { (it.first + shift) to it.second })
                }
        val bared = candidates.map { bare(it.words) }
        val grams = bared.map { pairsOf(it.first) }

        val changes = ArrayList<Pair<Long, String>>()
        var sung = 0
        var matched = 0
        for ((i, line) in lines.withIndex()) {
            val words = bare(line.words).first
            if (words.length < 2) continue
            sung++
            val wanted = pairsOf(words)
            var best = -1
            var score = 0f
            for (c in candidates.indices) {
                val shared = wanted.count { it in grams[c] }.toFloat() / wanted.size
                // Among lines holding the words equally well, the one closest in length.
                val fit = shared - 0.1f * kotlin.math.abs(bared[c].first.length - words.length) / maxOf(bared[c].first.length, words.length)
                if (shared >= 0.6f && fit > score) {
                    best = c
                    score = fit
                }
            }
            if (best < 0) continue
            matched++
            val written = candidates[best]
            val (all, at) = bared[best]
            // Where in the written line this lyric line begins and ends.
            val start = all.indexOf(words.take(6)).coerceAtLeast(0)
            val from = if (start == 0) 0 else at[start]
            val to = at.getOrNull(start + words.length) ?: maxOf(written.words.length, from + 1)
            val end = minOf(lines.getOrNull(i + 1)?.ms ?: (line.ms + 5_000), line.ms + 8_000)
            for ((column, name) in written.chords) {
                if (column < from && start > 0) continue
                if (column >= to && start + words.length < all.length) continue
                val part = ((column - from).toFloat() / (to - from)).coerceIn(0f, 0.9f)
                changes.add(line.ms + ((end - line.ms) * part).toLong() to name)
            }
        }
        if (sung == 0 || matched * 100 / sung < 35) return null

        // Chords written before any words are the intro, spread over the time before the singing.
        val intro = sheet.takeWhile { bare(it.words).first.length <= 1 }.flatMap { it.chords }.map { it.second }
        val first = lines.firstOrNull { bare(it.words).first.length > 1 }?.ms ?: 0L
        if (first > 2_000 && intro.isNotEmpty()) {
            intro.forEachIndexed { i, name -> changes.add(first * i / intro.size to name) }
        }
        changes.sortBy { it.first }
        if (changes.isEmpty()) return null

        // A strum every 600 ms until the chord changes.
        val beats = ArrayList<RvxChords.Heard>()
        val last = (lines.lastOrNull()?.ms ?: changes.last().first) + 4_000
        for ((i, change) in changes.withIndex()) {
            val until = changes.getOrNull(i + 1)?.first ?: maxOf(last, change.first + 2_000)
            var ms = change.first
            var down = true
            while (ms < until - 250 || down) {
                beats.add(RvxChords.Heard(ms, change.second, down))
                down = false
                ms += 600
            }
        }
        return Result(beats, matched * 100 / sung)
    }

    fun encode(beats: List<RvxChords.Heard>): String = beats.joinToString(";") { "${it.ms}${if (it.down) "*" else ""} ${it.name}" }

    fun decode(text: String): List<RvxChords.Heard> =
        text.split(';').mapNotNull { part ->
            val time = part.substringBefore(' ')
            time.trimEnd('*').toLongOrNull()?.let { RvxChords.Heard(it, part.substringAfter(' '), '*' in time) }
        }
}
