package com.maxrave.simpmusic.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maxrave.domain.manager.DataStoreManager
import com.maxrave.simpmusic.expect.rvxGuitarVoice
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.time.TimeSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import org.koin.compose.koinInject
import simpmusic.composeapp.generated.resources.Res
import simpmusic.composeapp.generated.resources.rvx_kit_0
import simpmusic.composeapp.generated.resources.rvx_kit_1
import simpmusic.composeapp.generated.resources.rvx_kit_2
import simpmusic.composeapp.generated.resources.rvx_kit_3
import simpmusic.composeapp.generated.resources.rvx_kit_4
import simpmusic.composeapp.generated.resources.rvx_kit_5

/** The six open strings, drawn from the top: low E first. */
private val OPEN = intArrayOf(40, 45, 50, 55, 59, 64)
private val CHORDS =
    listOf("C", "D", "E", "F", "G", "A", "B", "Am", "Dm", "Em", "Bm", "Cm", "Fm", "Gm", "C#", "D#", "F#", "G#", "A#", "C#m", "D#m", "F#m", "G#m", "A#m")

private const val FRETS = 22

/** Frets on screen at once, and the width of the head end beside the nut, in frets. */
private const val SHOWN = 8
private const val HEAD = 0.8f

private val DOTS = intArrayOf(3, 5, 7, 9, 15, 17, 19, 21)
private val TOUCH_COLORS = listOf(Color(0xFFFFE23D), Color(0xFF3DFF8A), Color(0xFF3FA9FF), Color(0xFFFF4BD8), Color(0xFFFF9B2F))

/** A ring left where a finger lands. */
private class Ripple(
    val at: Offset,
    val born: Float,
    val color: Color,
)

private val KIT_NAMES = listOf("Akustik", "Nylon", "Bersih", "Crunch", "Distorsi", "Metal")
private val KIT_NAMES_EN = listOf("Acoustic", "Nylon", "Clean", "Crunch", "Distortion", "Metal")

/** The wood of the fretboard for each guitar. */
private val WOODS =
    listOf(
        listOf(Color(0xFF7B2B1E), Color(0xFF571A12)),
        listOf(Color(0xFF6B3A22), Color(0xFF4A2414)),
        listOf(Color(0xFFD9B77E), Color(0xFFB48B52)),
        listOf(Color(0xFF3B2A26), Color(0xFF241815)),
        listOf(Color(0xFF4A1620), Color(0xFF2B0A11)),
        listOf(Color(0xFF232026), Color(0xFF121014)),
    )

/** One sounded string, remembered for playing back. */
private class Struck(
    val at: Long,
    val string: Int,
    val midi: Int,
)

private fun stringAt(
    height: Float,
    string: Int,
) = height * (string + 0.5f) / 6f

/**
 * A guitar to play freely, laid out as the neck of one: a string sounds where it is touched, a finger held
 * on a fret stays holding it while another strums, and the strip above slides along the neck.
 */
@Composable
internal fun RvxFreeGuitar(
    indonesian: Boolean,
    onBack: () -> Unit,
) {
    val store = koinInject<DataStoreManager>()
    val voice = remember { rvxGuitarVoice() }
    DisposableEffect(voice) { onDispose { voice.release() } }
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val writer = rememberTextMeasurer()

    // The fret at the left of the screen, counted from the nut.
    var first by remember { mutableFloatStateOf(0f) }
    var kits by remember { mutableStateOf(false) }
    var setup by remember { mutableStateOf(false) }
    // Off: single notes where the neck is touched. On: the strings take the shape of the chosen chord.
    var chordMode by remember { mutableStateOf(false) }
    var chord by remember { mutableStateOf("C") }

    val plucked = remember { FloatArray(6) { -100f } }
    // Fingers resting on the neck: which string and fret each holds.
    val fingers = remember { HashMap<PointerId, Pair<Int, Int>>() }
    var beat by remember { mutableFloatStateOf(0f) }
    // The neck is redrawn only while something on it moves.
    val clock = remember { FloatArray(2) }
    val ripples = remember { ArrayList<Ripple>() }
    var touches by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) {
            clock[0] = withFrameNanos { (it - start) / 1_000_000_000f }
            if (clock[0] < clock[1]) beat = clock[0]
        }
    }

    fun wake() {
        clock[1] = clock[0] + 1.6f
        beat = clock[0]
    }

    val numbers =
        remember(writer) {
            (1..FRETS).map { writer.measure("$it", TextStyle(color = Color(0xFFE8E4DC), fontSize = 13.sp, fontWeight = FontWeight.Bold)) }
        }

    // Recording is the list of strings sounded and when.
    val tape = remember { ArrayList<Struck>() }
    var recording by remember { mutableStateOf<TimeSource.Monotonic.ValueTimeMark?>(null) }
    var playing by remember { mutableStateOf<Job?>(null) }
    var recorded by remember { mutableStateOf(false) }

    fun sound(
        string: Int,
        midi: Int,
    ) {
        wake()
        plucked[string] = clock[0]
        voice.tone = RvxGameSettings.tone
        voice.volume = RvxGameSettings.volume
        voice.pluck(string, midi)
    }

    fun pluck(
        string: Int,
        fret: Int,
    ) {
        // The highest fret held on a string is the one that sounds, as on a real neck.
        var held = fret
        for (finger in fingers.values) if (finger.first == string && finger.second > held) held = finger.second
        val midi = (if (chordMode) midiOf(chord, string) else OPEN[string] + held) ?: return
        sound(string, midi)
        recording?.let { tape.add(Struck(it.elapsedNow().inWholeMilliseconds, string, midi)) }
    }

    fun stopPlaying() {
        playing?.cancel()
        playing = null
    }

    fun record() {
        stopPlaying()
        if (recording != null) {
            recording = null
            recorded = tape.isNotEmpty()
        } else {
            tape.clear()
            recorded = false
            recording = TimeSource.Monotonic.markNow()
        }
    }

    fun play() {
        if (playing != null) return stopPlaying()
        val notes = tape.toList()
        playing =
            scope.launch {
                var before = notes.firstOrNull()?.at ?: 0L
                for (note in notes) {
                    delay(note.at - before)
                    before = note.at
                    sound(note.string, note.midi)
                }
                delay(800)
                playing = null
            }
    }

    fun save() {
        scope.launch { RvxGameSettings.save(store) }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF0E0C10))) {
        Column(Modifier.fillMaxSize()) {
            // The tools, each with its name under it.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().background(Color(0xFF1B191F)).padding(horizontal = 28.dp, vertical = 4.dp),
            ) {
                BackButton(indonesian, onBack)
                Box(Modifier.weight(1f))
                ToolButton((if (indonesian) KIT_NAMES else KIT_NAMES_EN)[RvxGameSettings.tone], onClick = { kits = true }) { guitarIcon() }
                ToolButton(
                    if (indonesian) "Mode chord" else "Chord mode",
                    lit = chordMode,
                    onClick = {
                        chordMode = !chordMode
                        first = 0f
                    },
                ) { chordIcon() }
                ToolButton(
                    if (recording != null) (if (indonesian) "Selesai" else "Stop") else if (indonesian) "Rekam" else "Record",
                    lit = recording != null,
                    onClick = ::record,
                ) { drawCircle(Color(0xFFFF3B4E), size.minDimension * 0.38f) }
                ToolButton(
                    if (playing != null) (if (indonesian) "Henti" else "Stop") else if (indonesian) "Putar" else "Play",
                    enabled = recorded,
                    onClick = ::play,
                ) { if (playing != null) drawRect(Color.White, Offset(size.width * 0.2f, size.height * 0.2f), size * 0.6f) else playIcon() }
                ToolButton(if (indonesian) "Atur" else "Setup", onClick = { setup = true }) { slidersIcon() }
            }

            if (chordMode) {
                // Which chord the six strings are shaped into.
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().height(52.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 5.dp),
                ) {
                    CHORDS.forEach { name ->
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier =
                                Modifier
                                    .width(58.dp)
                                    .fillMaxHeight()
                                    .rvxPress(0.9f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (name == chord) MaterialTheme.colorScheme.primary else Color(0xFF2C2C2E))
                                    .clickable { chord = name },
                        ) {
                            Text(name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            } else {
                // Where on the neck the hand is: dragging the pick moves up or down, and the notes with it.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 28.dp),
                ) {
                    Text(if (indonesian) "Geser posisi" else "Slide", color = Color(0xFF9E9EA6), fontSize = 12.sp)
                    Canvas(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(vertical = 10.dp)
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    do {
                                        val event = awaitPointerEvent()
                                        val finger = event.changes.firstOrNull { it.pressed }
                                        if (finger != null) {
                                            val at = finger.position.x / size.width * FRETS - SHOWN / 2f
                                            first = at.coerceIn(0f, (FRETS - SHOWN).toFloat())
                                        }
                                        event.changes.forEach { it.consume() }
                                    } while (event.changes.any { it.pressed })
                                }
                            },
                    ) {
                        val wide = size.width / FRETS
                        for (fret in 0 until FRETS) {
                            drawRoundRect(Color(0xFFCFCBD2), Offset(fret * wide + 1.dp.toPx(), 0f), Size(wide - 2.dp.toPx(), size.height), CornerRadius(4.dp.toPx()))
                            if (fret + 1 in intArrayOf(3, 5, 7, 9, 12, 15, 17, 19)) drawCircle(Color(0xFF3A3640), 3.dp.toPx(), Offset((fret + 0.5f) * wide, size.height / 2))
                        }
                        drawRoundRect(Color(0x44FA2D48), Offset(first * wide, 0f), Size(SHOWN * wide, size.height), CornerRadius(8.dp.toPx()))
                        pick(Offset(first * wide + 14.dp.toPx(), size.height / 2))
                    }
                }
            }

            // The neck itself.
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val height = size.height.toFloat()
                            val wide = size.width / (SHOWN + HEAD)
                            val last = HashMap<PointerId, Offset>()

                            fun fretAt(x: Float): Int {
                                if (chordMode) return 0
                                val along = x / wide - HEAD + first
                                return if (along < 0f) 0 else (along.toInt() + 1).coerceAtMost(FRETS)
                            }

                            fun move(
                                id: PointerId,
                                at: Offset,
                            ) {
                                val before = last.put(id, at)
                                val string = (at.y / height * 6f).toInt().coerceIn(0, 5)
                                val fret = fretAt(at.x)
                                val held = fingers[id]
                                fingers.remove(id)
                                if (before == null) {
                                    ripples.add(Ripple(at, clock[0], TOUCH_COLORS[touches++ % TOUCH_COLORS.size]))
                                    if (ripples.size > 8) ripples.removeAt(0)
                                    pluck(string, fret)
                                    // One light tap for a single note, none for chords or sweeps.
                                    if (!chordMode && RvxGameSettings.vibrate) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                } else {
                                    // Every string passed over sounds; sliding along one sounds each new fret.
                                    val crossed = (0..5).filter { (stringAt(height, it) - before.y) * (stringAt(height, it) - at.y) < 0f }
                                    (if (at.y >= before.y) crossed else crossed.reversed()).forEach { pluck(it, fret) }
                                    if (crossed.isEmpty() && held != null && held.first == string && held.second != fret) pluck(string, fret)
                                }
                                fingers[id] = string to fret
                            }

                            try {
                                do {
                                    val event = awaitPointerEvent()
                                    for (change in event.changes) {
                                        if (change.pressed) {
                                            move(change.id, change.position)
                                        } else {
                                            fingers.remove(change.id)
                                            last.remove(change.id)
                                        }
                                        change.consume()
                                    }
                                    wake()
                                } while (event.changes.any { it.pressed })
                            } finally {
                                // A touch taken away by the system must not stay holding a fret.
                                last.keys.forEach { fingers.remove(it) }
                            }
                        }
                    },
            ) {
                val now = beat
                val wide = size.width / (SHOWN + HEAD)
                drawRect(Brush.verticalGradient(WOODS[RvxGameSettings.tone]))
                for (i in 0 until 18) {
                    val y = size.height * ((i * 0.618f) % 1f)
                    drawLine(Color(0x22000000), Offset(0f, y), Offset(size.width, y + sin(i * 2.3f) * 4.dp.toPx()), 1.5.dp.toPx())
                }

                fun xOf(fret: Float) = (fret - first + HEAD) * wide
                // The head end, before the nut.
                val nut = xOf(0f)
                if (nut > 0f) {
                    drawRect(Brush.horizontalGradient(listOf(Color(0xFFF4B54A), Color(0xFFC9842A)), endX = nut), size = Size(nut, size.height))
                }
                // The body, past the last fret.
                val end = xOf(FRETS.toFloat())
                if (end < size.width) {
                    drawRect(Color(0xFFD99A45), Offset(end, 0f), Size(size.width - end, size.height))
                    drawCircle(Color(0xFF120A08), size.height * 0.34f, Offset(end + wide, size.height / 2))
                }
                // The frets, their dots and numbers.
                for (fret in 0..FRETS) {
                    val x = xOf(fret.toFloat())
                    if (x < -wide || x > size.width + wide) continue
                    val thick = if (fret == 0) 10.dp.toPx() else 4.dp.toPx()
                    drawLine(Color(0x88000000), Offset(x + thick, 0f), Offset(x + thick, size.height), thick)
                    drawLine(if (fret == 0) Color(0xFFEDE4D3) else Color(0xFFB9B6BD), Offset(x, 0f), Offset(x, size.height), thick)
                    if (fret == 0) continue
                    val centre = x - wide / 2
                    val dot = 8.dp.toPx()
                    if (fret in DOTS) drawCircle(Color(0xFFEDEAE4), dot, Offset(centre, size.height / 2))
                    if (fret == 12) {
                        drawCircle(Color(0xFFEDEAE4), dot, Offset(centre, size.height / 3))
                        drawCircle(Color(0xFFEDEAE4), dot, Offset(centre, size.height * 2 / 3))
                    }
                    if (fret in DOTS || fret == 12) {
                        val text = numbers[fret - 1]
                        drawText(text, topLeft = Offset(centre - text.size.width / 2f, 2.dp.toPx()))
                    }
                }

                // The strings, thickest at the top, shaking where they were sounded.
                for (s in 0..5) {
                    val y = stringAt(size.height, s)
                    val since = (now - plucked[s]).coerceAtLeast(0f)
                    val swing = 5.dp.toPx() * exp(-since * 3.5f)
                    val thick = (4.4f - s * 0.55f).dp.toPx()

                    fun run(
                        color: Color,
                        lift: Float,
                        width: Float,
                    ) {
                        if (swing < 0.4f) {
                            drawLine(color, Offset(0f, y + lift), Offset(size.width, y + lift), width)
                            return
                        }
                        var from = Offset(0f, y + lift)
                        for (i in 1..20) {
                            val to = Offset(size.width * i / 20f, y + lift + swing * sin(PI.toFloat() * i / 20f) * sin(since * 90f + i * 0.9f))
                            drawLine(color, from, to, width, StrokeCap.Round)
                            from = to
                        }
                    }
                    run(Color(0x88000000), thick * 1.1f, thick)
                    run(if (s < 4) Color(0xFFBFA07A) else Color(0xFFB9BDCB), 0f, thick)
                    run(Color(0xFFF4EFE6), -thick * 0.22f, thick * 0.3f)
                }

                // A yellow glow under each finger, and a light along a string just sounded.
                for (s in 0..5) {
                    val since = now - plucked[s]
                    if (since in 0f..0.35f) {
                        val y = stringAt(size.height, s)
                        drawLine(Color(0xFFFFE23D).copy(alpha = 0.5f * (1f - since / 0.35f)), Offset(0f, y), Offset(size.width, y), 9.dp.toPx())
                    }
                }
                for ((string, fret) in fingers.values) {
                    if (chordMode) continue
                    val at = Offset(xOf(if (fret == 0) -0.4f else fret - 0.5f), stringAt(size.height, string))
                    drawCircle(Brush.radialGradient(listOf(Color(0xCCFFE23D), Color.Transparent), at, 34.dp.toPx()), 34.dp.toPx(), at)
                }
                for (ripple in ripples) {
                    val age = (now - ripple.born) / 0.45f
                    if (age < 0f || age > 1f) continue
                    val fade = 1f - age
                    drawCircle(ripple.color.copy(alpha = fade), (18f + 30f * age).dp.toPx(), ripple.at, style = Stroke((5f * fade + 1f).dp.toPx()))
                }
                if (chordMode) {
                    // The chord's name flashes when it is strummed.
                    val since = now - plucked.max()
                    if (since in 0f..0.6f) {
                        val text = writer.measure(chord, TextStyle(color = Color.White, fontSize = 64.sp, fontWeight = FontWeight.ExtraBold))
                        drawText(text, alpha = 1f - since / 0.6f, topLeft = Offset(center.x - text.size.width / 2f, center.y - text.size.height / 2f - since * 40.dp.toPx()))
                    }
                }
            }
        }

        AnimatedVisibility(visible = kits, enter = fadeIn() + scaleIn(initialScale = 0.94f), exit = fadeOut() + scaleOut(targetScale = 0.94f)) {
            KitPicker(indonesian, onClose = { kits = false }) { tone ->
                RvxGameSettings.tone = tone
                save()
                kits = false
                // A taste of the new guitar.
                scope.launch {
                    for (s in 0..5) {
                        sound(s, OPEN[s] + intArrayOf(0, 2, 2, 1, 0, 0)[s])
                        delay(28)
                    }
                }
            }
        }
        AnimatedVisibility(visible = setup, enter = fadeIn(), exit = fadeOut()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier.fillMaxSize().background(Color(0xB3000000)).clickable {
                        setup = false
                        save()
                    },
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier =
                        Modifier
                            .fillMaxWidth(0.55f)
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color(0xFF1C1C1E))
                            // Keeps a touch on the panel from closing it.
                            .pointerInput(Unit) { awaitEachGesture { awaitPointerEvent().changes.forEach { it.consume() } } }
                            .padding(22.dp),
                ) {
                    Text(if (indonesian) "Pengaturan gitar" else "Guitar setup", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(if (indonesian) "Volume gitar" else "Guitar volume", color = Color(0xFF9E9EA6), fontSize = 12.sp)
                    Slider(value = RvxGameSettings.volume, onValueChange = { RvxGameSettings.volume = it })
                    SetupSwitch(if (indonesian) "Getar saat memetik" else "Vibrate on pluck", RvxGameSettings.vibrate) { RvxGameSettings.vibrate = it }
                    Pill(if (indonesian) "Selesai" else "Done", MaterialTheme.colorScheme.primary) {
                        setup = false
                        save()
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupSwitch(
    text: String,
    on: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(checked = on, onCheckedChange = onChange)
    }
}

/** The guitars to choose from, each with its picture. */
@Composable
private fun KitPicker(
    indonesian: Boolean,
    onClose: () -> Unit,
    onPick: (Int) -> Unit,
) {
    val pictures =
        listOf(Res.drawable.rvx_kit_0, Res.drawable.rvx_kit_1, Res.drawable.rvx_kit_2, Res.drawable.rvx_kit_3, Res.drawable.rvx_kit_4, Res.drawable.rvx_kit_5)
    Column(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF1A1D28))
            // Nothing below may be played through this screen.
            .pointerInput(Unit) { awaitEachGesture { awaitPointerEvent() } }
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 32.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BackButton(indonesian, onClose)
            Text(if (indonesian) "Pilih gitar" else "Choose a guitar", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        (0 until KITS).chunked(3).forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                line.forEach { i ->
                    val on = RvxGameSettings.tone == i
                    Box(
                        Modifier
                            .weight(1f)
                            .aspectRatio(560f / 300f)
                            .rvxAppear(i)
                            .rvxPress(0.95f)
                            .clip(RoundedCornerShape(14.dp))
                            .border(if (on) 3.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else Color(0x22FFFFFF), RoundedCornerShape(14.dp))
                            .clickable { onPick(i) },
                    ) {
                        Image(painterResource(pictures[i]), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        Text(
                            (if (indonesian) KIT_NAMES else KIT_NAMES_EN)[i],
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolButton(
    label: String,
    lit: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
    icon: DrawScope.() -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
            Modifier
                .width(78.dp)
                .alpha(if (enabled) 1f else 0.35f)
                .rvxPress(0.9f)
                .clip(RoundedCornerShape(12.dp))
                .background(if (lit) Color(0xFF3A3640) else Color.Transparent)
                .clickable(enabled = enabled, onClick = onClick)
                .padding(vertical = 5.dp),
    ) {
        Canvas(Modifier.size(24.dp), onDraw = icon)
        Text(label, color = Color(0xFFD0D0D6), fontSize = 10.sp, maxLines = 1)
    }
}

private fun DrawScope.guitarIcon() {
    val u = size.width / 24f
    val red = Color(0xFFFF5A4E)
    drawCircle(red, 6.5f * u, Offset(8f * u, 16f * u))
    drawCircle(red, 4.5f * u, Offset(13f * u, 11f * u))
    drawLine(red, Offset(12f * u, 12f * u), Offset(21f * u, 3f * u), 3f * u, StrokeCap.Round)
    drawCircle(Color(0xFF1B191F), 2f * u, Offset(9f * u, 15f * u))
}

private fun DrawScope.chordIcon() {
    val u = size.width / 24f
    val line = Color(0xFF6CF29A)
    for (i in 0..3) {
        drawLine(line, Offset((4 + i * 5.3f) * u, 3f * u), Offset((4 + i * 5.3f) * u, 21f * u), 1.5f * u)
        drawLine(line, Offset(4f * u, (3 + i * 6) * u), Offset(20f * u, (3 + i * 6) * u), 1.5f * u)
    }
    for (dot in listOf(Offset(9.3f, 6f), Offset(14.6f, 12f), Offset(4f, 18f))) drawCircle(line, 2.6f * u, dot * u)
}

private fun DrawScope.playIcon() {
    val path =
        Path().apply {
            moveTo(size.width * 0.22f, size.height * 0.12f)
            lineTo(size.width * 0.88f, size.height * 0.5f)
            lineTo(size.width * 0.22f, size.height * 0.88f)
            close()
        }
    drawPath(path, Color(0xFF3FA9FF))
}

private fun DrawScope.slidersIcon() {
    for ((i, knob) in listOf(0.68f, 0.3f, 0.55f).withIndex()) {
        val y = size.height * (0.2f + i * 0.3f)
        drawLine(Color.White, Offset(size.width * 0.08f, y), Offset(size.width * 0.92f, y), size.height * 0.08f, StrokeCap.Round)
        drawCircle(Color.White, size.height * 0.13f, Offset(size.width * knob, y))
    }
}

/** The red pick that marks the hand's place on the small neck. */
private fun DrawScope.pick(at: Offset) {
    val r = size.height * 0.62f
    val path =
        Path().apply {
            moveTo(at.x - r, at.y - r * 0.6f)
            quadraticTo(at.x, at.y - r * 1.3f, at.x + r, at.y - r * 0.6f)
            quadraticTo(at.x + r * 0.75f, at.y + r * 0.6f, at.x, at.y + r * 1.15f)
            quadraticTo(at.x - r * 0.75f, at.y + r * 0.6f, at.x - r, at.y - r * 0.6f)
            close()
        }
    drawPath(path, Color(0xFFE0243A))
    drawPath(path, Color.White, style = Stroke(1.5.dp.toPx()))
}
