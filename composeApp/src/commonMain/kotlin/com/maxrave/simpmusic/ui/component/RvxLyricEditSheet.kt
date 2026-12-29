package com.maxrave.simpmusic.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maxrave.domain.RvxLyricEdits
import com.maxrave.simpmusic.ui.screen.player.content.stripRichSyncTimestamps
import com.maxrave.simpmusic.ui.theme.typo
import com.maxrave.simpmusic.viewModel.SharedViewModel
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** Rewrite lines of the song playing. Only what this phone shows changes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RvxLyricEditSheet(
    videoId: String,
    onDismiss: () -> Unit,
    sharedViewModel: SharedViewModel = koinInject(),
) {
    val screen by sharedViewModel.nowPlayingScreenData.collectAsStateWithLifecycle()
    val lines =
        screen.lyricsData
            ?.takeIf { it.videoId == videoId }
            ?.lyrics
            ?.lines
            .orEmpty()
    val edits by RvxLyricEdits.edits.collectAsStateWithLifecycle()
    val song = edits[videoId].orEmpty()
    val id = Locale.current.language.let { it == "id" || it == "in" }
    var editing by remember { mutableStateOf<String?>(null) }
    var draft by remember { mutableStateOf("") }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        contentColor = Color.Transparent,
        dragHandle = null,
        scrimColor = Color.Black.copy(alpha = .5f),
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
    ) {
        SheetSurface {
            val colors = rememberSurfaceDarkColors()
            LyricsSheetHeader(
                title = if (id) "Ubah lirik" else "Edit lyrics",
                colors = colors,
                onClose = { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() } },
            )
            Column(modifier = Modifier.imePadding()) {
                Text(
                    text =
                        when {
                            lines.isEmpty() && id -> "Lirik lagu ini belum tersedia"
                            lines.isEmpty() -> "This song has no lyrics yet"
                            id -> "Hanya tampil di ponsel ini"
                            else -> "Shown on this phone only"
                        },
                    style = typo().bodySmall,
                    color = colors.subtitle,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
                if (song.isNotEmpty()) {
                    TextButton(onClick = { RvxLyricEdits.edits.value = RvxLyricEdits.edits.value - videoId }, modifier = Modifier.padding(horizontal = 8.dp)) {
                        Text(if (id) "Kembalikan semua" else "Restore all", color = colors.content)
                    }
                }
                LazyColumn(modifier = Modifier.heightIn(max = 440.dp)) {
                    items(lines.size) { i ->
                        val line = lines[i]
                        val key = RvxLyricEdits.key(i, line.words)
                        val original = line.words.stripRichSyncTimestamps()
                        val shown = song[key] ?: original
                        if (editing == key) {
                            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                                OutlinedTextField(value = draft, onValueChange = { draft = it }, modifier = Modifier.fillMaxWidth())
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TextButton(onClick = {
                                        RvxLyricEdits.set(videoId, key, if (draft == original) "" else draft)
                                        editing = null
                                    }) { Text(if (id) "Simpan" else "Save", color = colors.content) }
                                    TextButton(onClick = {
                                        RvxLyricEdits.set(videoId, key, "")
                                        editing = null
                                    }) { Text(if (id) "Lirik asli" else "Original", color = colors.content) }
                                    TextButton(onClick = { editing = null }) { Text(if (id) "Batal" else "Cancel", color = colors.content) }
                                }
                            }
                        } else if (original.isNotBlank()) {
                            Text(
                                text = shown,
                                style = typo().titleSmall,
                                color = if (key in song) colors.content else colors.subtitle,
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            editing = key
                                            draft = shown
                                        }.padding(horizontal = 20.dp, vertical = 11.dp),
                            )
                        }
                    }
                }
            }
            EndOfModalBottomSheet()
        }
    }
}
