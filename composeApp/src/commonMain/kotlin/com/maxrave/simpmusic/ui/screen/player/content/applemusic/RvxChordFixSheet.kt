package com.maxrave.simpmusic.ui.screen.player.content.applemusic

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maxrave.domain.RvxChords
import com.maxrave.simpmusic.ui.component.EndOfModalBottomSheet
import com.maxrave.simpmusic.ui.component.LyricsSheetHeader
import com.maxrave.simpmusic.ui.component.SheetSurface
import com.maxrave.simpmusic.ui.component.SurfaceDarkColors
import com.maxrave.simpmusic.ui.component.rememberSurfaceDarkColors
import com.maxrave.simpmusic.ui.component.rvxSquash
import com.maxrave.simpmusic.ui.component.rvxStagger
import com.maxrave.simpmusic.ui.theme.typo
import kotlinx.coroutines.launch

private val ROOTS = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

/** Every beat of the song, four to a row. Tapping one picks the chord it really is. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RvxChordFixSheet(
    videoId: String,
    positionMs: Long,
    onDismiss: () -> Unit,
) {
    val sheets by RvxChords.sheets.collectAsStateWithLifecycle()
    val shifts by RvxChords.shifts.collectAsStateWithLifecycle()
    val delays by RvxChords.delays.collectAsStateWithLifecycle()
    val fixes by RvxChords.fixes.collectAsStateWithLifecycle()
    val read = sheets[videoId] ?: return
    val id = rvxIndonesian()
    val shift = RvxChords.shiftFor(videoId, read, shifts)
    val delayMs = delays[videoId] ?: 0
    val song = fixes[videoId].orEmpty()
    // Beat for beat the same as what was read, so an index here is an index there.
    val shown = RvxChords.view(read, shift, delayMs, false, song)
    // The bars: a new one at every first beat.
    val bars =
        remember(read) {
            val out = ArrayList<MutableList<Int>>()
            read.indices.forEach { i ->
                if (out.isEmpty() || read[i].down || out.last().size == 4) out.add(mutableListOf())
                out.last().add(i)
            }
            out
        }
    var picked by remember { mutableStateOf<Int?>(null) }
    var wholeBar by remember { mutableStateOf(false) }
    val now = shown.indexOfLast { it.ms <= positionMs + 80 }
    val list = rememberLazyListState(bars.indexOfFirst { now in it }.coerceAtLeast(0))

    /** Null puts back what was read. */
    fun put(name: String?) {
        val at = picked ?: return
        val beats = if (wholeBar) bars.first { at in it } else listOf(at)
        var changed = song
        for (i in beats) {
            val ms = read[i].ms
            changed = changed.filterKeys { kotlin.math.abs(it - ms) > 120 }
            if (name != null) changed = changed + (ms to RvxChords.transpose(name, -shift))
        }
        RvxChords.fixes.value = if (changed.isEmpty()) RvxChords.fixes.value - videoId else RvxChords.fixes.value + (videoId to changed)
        picked = null
    }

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
                title = if (id) "Perbaiki chord" else "Correct the chords",
                colors = colors,
                onClose = { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() } },
            )
            val at = picked
            if (at == null) {
                LazyColumn(state = list, modifier = Modifier.heightIn(max = 420.dp).padding(horizontal = 16.dp)) {
                    items(bars.size) { b ->
                        Row(
                            modifier = Modifier.fillMaxWidth().rvxStagger(b - list.firstVisibleItemIndex.coerceAtMost(b)).padding(vertical = 3.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val seconds = (shown[bars[b].first()].ms / 1_000).toInt()
                            Text(
                                text = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}",
                                style = typo().bodySmall,
                                color = colors.subtitle,
                                modifier = Modifier.width(40.dp),
                            )
                            for (slot in 0 until 4) {
                                val i = bars[b].getOrNull(slot)
                                if (i == null) {
                                    Spacer(modifier = Modifier.weight(1f))
                                } else {
                                    val alpha = if (i == now) 0.3f else 0.08f
                                    Choice(
                                        text = shown[i].name.ifEmpty { "–" },
                                        selected = RvxChords.fixFor(song, read[i].ms) != null,
                                        colors = colors,
                                        modifier = Modifier.weight(1f),
                                        base = alpha,
                                    ) { picked = i }
                                }
                            }
                        }
                    }
                }
            } else {
                Column(modifier = Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Choice(if (id) "Ketukan ini" else "This beat", !wholeBar, colors, Modifier.weight(1f)) { wholeBar = false }
                        Choice(if (id) "Satu bar" else "Whole bar", wholeBar, colors, Modifier.weight(1f)) { wholeBar = true }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    for (suffix in listOf("", "m")) {
                        for (half in ROOTS.chunked(6)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                for (root in half) {
                                    Choice(root + suffix, shown[at].name == root + suffix, colors, Modifier.weight(1f)) { put(root + suffix) }
                                }
                            }
                        }
                    }
                    Row {
                        TextButton(onClick = { put("") }) { Text(if (id) "Kosongkan" else "No chord", color = colors.content) }
                        TextButton(onClick = { put(null) }) { Text(if (id) "Pakai otomatis" else "Use automatic", color = colors.content) }
                        Spacer(modifier = Modifier.weight(1f))
                        TextButton(onClick = { picked = null }) { Text(if (id) "Batal" else "Cancel", color = colors.content) }
                    }
                }
            }
            Box { EndOfModalBottomSheet() }
        }
    }
}

@Composable
private fun Choice(
    text: String,
    selected: Boolean,
    colors: SurfaceDarkColors,
    modifier: Modifier = Modifier,
    base: Float = 0.08f,
    onClick: () -> Unit,
) {
    Text(
        text = text,
        style = typo().titleSmall,
        color = colors.content,
        textAlign = TextAlign.Center,
        modifier =
            modifier
                .rvxSquash()
                .clip(RoundedCornerShape(10.dp))
                .background(colors.content.copy(alpha = if (selected) 0.28f else base))
                .clickable(onClick = onClick)
                .padding(vertical = 11.dp),
    )
}
