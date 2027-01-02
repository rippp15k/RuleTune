package com.maxrave.simpmusic.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maxrave.domain.RvxChordPaste
import com.maxrave.domain.RvxChords
import com.maxrave.domain.data.entities.SongEntity
import com.maxrave.domain.manager.DataStoreManager
import com.maxrave.domain.mediaservice.handler.MediaPlayerHandler
import com.maxrave.domain.repository.LyricsCanvasRepository
import com.maxrave.domain.utils.Resource
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

private val LABELS = Regex("""\s*[(\[][^)\]]*(official|video|audio|lyric|visuali[sz]er|\bmv\b)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE)

/** Where a song's chords come from: pasted by the user, or heard by the app. */
@Composable
internal fun RvxChordSource(
    indonesian: Boolean,
    song: SongEntity,
    onPlay: (String) -> Unit,
    onBack: () -> Unit,
    onDetect: () -> Unit,
    onReady: (List<RvxChords.Heard>) -> Unit,
) {
    val handler = koinInject<MediaPlayerHandler>()
    val store = koinInject<DataStoreManager>()
    val lyrics = koinInject<LyricsCanvasRepository>()
    val clipboard = LocalClipboardManager.current
    val browser = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val key = "rvx_paste_${song.videoId}"
    val title = remember(song) { song.title.replace(LABELS, "").trim() }
    val artist = remember(song) { song.artistName?.joinToString(" ").orEmpty() }
    var saved by remember(song.videoId) { mutableStateOf(emptyList<RvxChords.Heard>()) }
    var held by remember(song.videoId) { mutableStateOf(false) }
    var busy by remember(song.videoId) { mutableStateOf(false) }
    var note by remember(song.videoId) { mutableStateOf("") }

    LaunchedEffect(song.videoId) {
        saved = RvxChordPaste.decode(store.getString(key).first().orEmpty())
        // The game needs this song loaded and held at its start.
        if (handler.player.currentMediaItem?.mediaId?.endsWith(song.videoId) != true) onPlay(song.videoId)
        var waited = 0
        while (handler.player.currentMediaItem?.mediaId?.endsWith(song.videoId) != true && waited < 150) {
            delay(100)
            waited++
        }
        delay(400)
        handler.player.pause()
        held = handler.player.currentMediaItem?.mediaId?.endsWith(song.videoId) == true
        if (!held) note = if (indonesian) "Lagu belum bisa dimuat. Periksa internet." else "The song could not be loaded."
    }

    fun paste() {
        val text = clipboard.getText()?.text.orEmpty()
        if (text.isBlank()) {
            note = if (indonesian) "Belum ada teks yang disalin." else "Nothing has been copied."
            return
        }
        busy = true
        note = if (indonesian) "Memasang chord ke lirik..." else "Fitting the chords to the lyrics..."
        scope.launch {
            val found = lyrics.getLrclibLyricsData(artist, title, song.durationSeconds.takeIf { it > 0 }).firstOrNull()
            val lines =
                (found as? Resource.Success)
                    ?.data
                    ?.lines
                    ?.mapNotNull { line -> line.startTimeMs.toLongOrNull()?.let { RvxChordPaste.Timed(it, line.words) } }
                    .orEmpty()
            busy = false
            if (lines.none { it.ms > 0 }) {
                note = if (indonesian) "Lagu ini tidak punya lirik berwaktu, jadi tempel tidak bisa dipakai." else "This song has no synced lyrics, so pasting cannot be used."
                return@launch
            }
            val result = RvxChordPaste.align(text, lines)
            if (result == null) {
                note = if (indonesian) "Chord tidak cocok. Salin chord beserta liriknya." else "No fit. Copy the chords together with their lyrics."
                return@launch
            }
            saved = result.beats
            store.putString(key, RvxChordPaste.encode(result.beats))
            note = if (indonesian) "Terpasang: ${result.percent}% baris lirik cocok." else "Placed: ${result.percent}% of lyric lines matched."
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        modifier = Modifier.fillMaxSize().padding(36.dp),
    ) {
        Text(song.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            note.ifEmpty {
                if (indonesian) "Cari chord, salin chord beserta liriknya, kembali ke sini, lalu Tempel." else "Find the chords, copy them with the lyrics, come back and paste."
            },
            color = Color(0xFF9E9EA6),
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Pill(if (indonesian) "Cari chord" else "Find chords", Color(0xFF2C2C2E)) {
                val query = "chord $title $artist".replace(Regex("""[^\p{L}\p{N}]+"""), "+")
                browser.openUri("https://www.google.com/search?q=$query")
            }
            Pill(if (indonesian) "Tempel" else "Paste", Color(0xFF2C2C2E)) { if (!busy) paste() }
            if (saved.isNotEmpty()) {
                Pill(if (indonesian) "Main" else "Play", MaterialTheme.colorScheme.primary) {
                    if (held && !busy) {
                        handler.player.pause()
                        onReady(saved)
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Pill(if (indonesian) "Kembali" else "Back", Color(0xFF2C2C2E), onBack)
            Pill(if (indonesian) "Pakai deteksi otomatis" else "Use auto detection", Color(0xFF2C2C2E), onDetect)
        }
    }
}
