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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maxrave.domain.RvxChords
import com.maxrave.simpmusic.ui.component.EndOfModalBottomSheet
import com.maxrave.simpmusic.ui.component.LyricsSheetHeader
import com.maxrave.simpmusic.ui.component.SheetSurface
import com.maxrave.simpmusic.ui.component.SurfaceDarkColors
import com.maxrave.simpmusic.ui.component.rvxSquash
import com.maxrave.simpmusic.ui.component.rvxStagger
import com.maxrave.simpmusic.ui.component.rememberSurfaceDarkColors
import com.maxrave.simpmusic.ui.icon.Add
import com.maxrave.simpmusic.ui.icon.Remove
import com.maxrave.simpmusic.ui.icon.SimpIcons
import com.maxrave.simpmusic.ui.icon.Tune
import com.maxrave.simpmusic.ui.theme.typo
import kotlinx.coroutines.launch
import kotlin.math.abs

/** On the lyrics page the chords are under the lines, so only the capo and the settings are needed. */
@Composable
internal fun RvxLyricsGuitarControls(
    videoId: String,
    positionMs: Long,
) {
    val sheets by RvxChords.sheets.collectAsStateWithLifecycle()
    if (sheets[videoId] == null) return
    Box(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp), contentAlignment = Alignment.Center) {
        RvxGuitarControls(videoId, positionMs)
    }
}

/** The capo to use, and the one button that opens the guitar settings. */
@Composable
internal fun RvxGuitarControls(
    videoId: String,
    positionMs: Long,
    diagramShown: Boolean = false,
    onDiagram: ((Boolean) -> Unit)? = null,
) {
    val sheets by RvxChords.sheets.collectAsStateWithLifecycle()
    val shifts by RvxChords.shifts.collectAsStateWithLifecycle()
    val read = sheets[videoId] ?: return
    val shift = remember(read, shifts[videoId]) { RvxChords.shiftFor(videoId, read, shifts) }
    var open by rememberSaveable { mutableStateOf(false) }
    // Kept here so that the sheet can be closed between marking the start and the end.
    var loopFrom by remember(videoId) { mutableStateOf<Long?>(null) }
    val id = rvxIndonesian()

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(text = rvxCapoLabel(shift, id), style = typo().bodySmall, color = Color.White.copy(alpha = 0.7f))
        Row(
            modifier =
                Modifier
                    .rvxSquash()
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.14f))
                    .clickable { open = true }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(SimpIcons.Tune, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
            Text(text = if (id) "Atur" else "Settings", style = typo().titleSmall, color = Color.White)
        }
    }
    if (open) {
        RvxGuitarSheet(videoId, positionMs, diagramShown, onDiagram, loopFrom, { loopFrom = it }) { open = false }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RvxGuitarSheet(
    videoId: String,
    positionMs: Long,
    diagramShown: Boolean,
    onDiagram: ((Boolean) -> Unit)?,
    loopFrom: Long?,
    onLoopFrom: (Long?) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheets by RvxChords.sheets.collectAsStateWithLifecycle()
    val shifts by RvxChords.shifts.collectAsStateWithLifecycle()
    val delays by RvxChords.delays.collectAsStateWithLifecycle()
    val speed by RvxChords.speed.collectAsStateWithLifecycle()
    val loop by RvxChords.loop.collectAsStateWithLifecycle()
    val guitarOnly by RvxChords.guitarOnly.collectAsStateWithLifecycle()
    val read = sheets[videoId] ?: return
    val fixes by RvxChords.fixes.collectAsStateWithLifecycle()
    var fixing by rememberSaveable { mutableStateOf(false) }
    val id = rvxIndonesian()
    val shift = RvxChords.shiftFor(videoId, read, shifts)
    val delayMs = delays[videoId] ?: 0

    fun setShift(value: Int) {
        RvxChords.shifts.value = RvxChords.shifts.value + (videoId to value.coerceIn(-7, 6))
    }

    fun setDelay(value: Int) {
        RvxChords.delays.value = RvxChords.delays.value + (videoId to value.coerceIn(-3_000, 3_000))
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
                title = if (id) "Pengaturan gitar" else "Guitar settings",
                colors = colors,
                onClose = { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() } },
            )
            Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                Section(if (id) "Nada" else "Key", colors, 0)
                // No choice kept means the easiest key; a kept zero means the key of the recording.
                Segments(
                    labels = if (id) listOf("Mudah dimainkan", "Nada asli") else listOf("Easy shapes", "Original key"),
                    selected =
                        when (shifts[videoId]) {
                            null -> 0
                            0 -> 1
                            else -> -1
                        },
                    colors = colors,
                ) {
                    RvxChords.shifts.value = if (it == 0) RvxChords.shifts.value - videoId else RvxChords.shifts.value + (videoId to 0)
                }
                Stepper(
                    title = if (id) "Geser nada" else "Transpose",
                    value = rvxCapoLabel(shift, id),
                    colors = colors,
                    lessLabel = if (id) "Turunkan nada" else "Lower",
                    moreLabel = if (id) "Naikkan nada" else "Raise",
                    onLess = { setShift(shift - 1) },
                    onMore = { setShift(shift + 1) },
                )

                Section(if (id) "Sinkronisasi" else "Timing", colors, 1)
                Stepper(
                    title = if (id) "Waktu chord" else "Chord timing",
                    value = timingLabel(delayMs, id),
                    colors = colors,
                    lessLabel = if (id) "Percepat" else "Earlier",
                    moreLabel = if (id) "Perlambat" else "Later",
                    onLess = { setDelay(delayMs - 100) },
                    onMore = { setDelay(delayMs + 100) },
                )

                Section(if (id) "Latihan" else "Practice", colors, 2)
                Text(text = if (id) "Kecepatan lagu" else "Song speed", style = typo().titleSmall, color = colors.content)
                Spacer(modifier = Modifier.height(8.dp))
                val speeds = listOf(0.5f, 0.75f, 1f)
                Segments(
                    labels = listOf("0,5×", "0,75×", "Normal"),
                    selected = speeds.indexOf(speed),
                    colors = colors,
                ) { RvxChords.speed.value = speeds[it] }

                // The bar being played, on the sheet as it is shown.
                val shown = RvxChords.view(read, shift, delayMs, guitarOnly, fixes[videoId].orEmpty())
                var start = shown.indexOfLast { it.ms <= positionMs + 80 }.coerceAtLeast(0)
                var back = 0
                while (start > 0 && back < 3 && !shown[start].down) {
                    start--
                    back++
                }
                val barStart = shown.getOrNull(start)?.ms
                val barEnd = shown.getOrNull(start + 4)?.ms ?: shown.lastOrNull()?.ms?.plus(600)
                val repeating = loop?.videoId == videoId
                ActionRow(
                    title = if (id) "Ulangi bagian" else "Repeat a part",
                    subtitle =
                        when {
                            repeating -> if (id) "Bagian terpilih sedang diulang" else "The part is repeating"
                            loopFrom != null -> if (id) "Putar sampai bar terakhir, lalu pilih selesai" else "Play to the last bar, then finish"
                            else -> if (id) "Mulai dari bar yang sedang diputar" else "Starts at the bar now playing"
                        },
                    action =
                        when {
                            repeating -> if (id) "Hentikan" else "Stop"
                            loopFrom != null -> if (id) "Selesai" else "Finish"
                            else -> if (id) "Mulai" else "Start"
                        },
                    colors = colors,
                ) {
                    when {
                        repeating -> RvxChords.loop.value = null
                        loopFrom != null && barEnd != null && barEnd > loopFrom -> {
                            RvxChords.loop.value = RvxChords.Loop(videoId, loopFrom, barEnd)
                            onLoopFrom(null)
                        }
                        else -> onLoopFrom(barStart)
                    }
                }

                Section("Chord", colors, 3)
                ActionRow(
                    title = if (id) "Perbaiki chord" else "Correct the chords",
                    subtitle = if (id) "Ganti chord yang salah, tersimpan di ponsel" else "Replace a wrong chord, kept on this phone",
                    action = if (id) "Buka" else "Open",
                    colors = colors,
                ) { fixing = true }

                Section(if (id) "Tampilan" else "Display", colors, 4)
                if (onDiagram != null) {
                    ToggleRow(
                        title = if (id) "Diagram jari" else "Finger diagram",
                        subtitle = if (id) "Posisi jari untuk chord saat ini" else "Where the fingers go",
                        checked = diagramShown,
                        colors = colors,
                        onChange = onDiagram,
                    )
                }
                ToggleRow(
                    title = if (id) "Hanya saat gitar terdengar" else "Only when a guitar is heard",
                    subtitle = if (id) "Gitar yang pelan bisa terlewat" else "A quiet guitar can be missed",
                    checked = guitarOnly,
                    colors = colors,
                    onChange = { RvxChords.guitarOnly.value = it },
                )
            }
            EndOfModalBottomSheet()
        }
    }
    if (fixing) RvxChordFixSheet(videoId, positionMs) { fixing = false }
}

private fun timingLabel(
    delayMs: Int,
    indonesian: Boolean,
): String {
    if (delayMs == 0) return if (indonesian) "Sesuai lagu" else "As read"
    val seconds = "${abs(delayMs) / 1_000},${abs(delayMs) % 1_000 / 100}"
    return if (delayMs < 0) {
        if (indonesian) "Lebih cepat $seconds detik" else "$seconds s earlier"
    } else {
        if (indonesian) "Lebih lambat $seconds detik" else "$seconds s later"
    }
}

@Composable
private fun Section(
    title: String,
    colors: SurfaceDarkColors,
    order: Int,
) {
    Text(
        text = title,
        style = typo().bodySmall,
        color = colors.subtitle,
        modifier = Modifier.rvxStagger(order * 2).padding(top = 18.dp, bottom = 8.dp),
    )
}

@Composable
private fun Segments(
    labels: List<String>,
    selected: Int,
    colors: SurfaceDarkColors,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(colors.content.copy(alpha = 0.08f))
                .padding(3.dp),
    ) {
        labels.forEachIndexed { i, label ->
            Text(
                text = label,
                style = typo().titleSmall,
                color = if (i == selected) colors.content else colors.subtitle,
                textAlign = TextAlign.Center,
                modifier =
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (i == selected) colors.content.copy(alpha = 0.16f) else Color.Transparent)
                        .clickable { onSelect(i) }
                        .padding(vertical = 9.dp),
            )
        }
    }
}

@Composable
private fun Stepper(
    title: String,
    value: String,
    colors: SurfaceDarkColors,
    lessLabel: String,
    moreLabel: String,
    onLess: () -> Unit,
    onMore: () -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = typo().titleSmall, color = colors.content)
            Text(text = value, style = typo().bodySmall, color = colors.subtitle)
        }
        RoundButton(SimpIcons.Remove, lessLabel, colors, onLess)
        Spacer(modifier = Modifier.width(8.dp))
        RoundButton(SimpIcons.Add, moreLabel, colors, onMore)
    }
}

@Composable
private fun RoundButton(
    icon: ImageVector,
    description: String,
    colors: SurfaceDarkColors,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, modifier = Modifier.size(40.dp).rvxSquash().clip(CircleShape).background(colors.content.copy(alpha = 0.1f))) {
        Icon(imageVector = icon, contentDescription = description, tint = colors.content, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun ActionRow(
    title: String,
    subtitle: String,
    action: String,
    colors: SurfaceDarkColors,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = typo().titleSmall, color = colors.content)
            Text(text = subtitle, style = typo().bodySmall, color = colors.subtitle)
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(text = action, style = typo().titleSmall, color = colors.content)
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    colors: SurfaceDarkColors,
    onChange: (Boolean) -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = typo().titleSmall, color = colors.content)
            Text(text = subtitle, style = typo().bodySmall, color = colors.subtitle)
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
