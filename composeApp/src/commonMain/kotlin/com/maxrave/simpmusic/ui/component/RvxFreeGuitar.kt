package com.maxrave.simpmusic.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maxrave.domain.manager.DataStoreManager
import com.maxrave.simpmusic.expect.rvxGuitarVoice
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

private val TONE_NAMES_ID = listOf("Akustik", "Klasik", "Elektrik")
private val TONE_NAMES_EN = listOf("Acoustic", "Classical", "Electric")

/**
 * A guitar to play freely: the chords to hold are in a row that slides, and the six strings are plucked,
 * pulled or strummed under them.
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

    var chosen by remember { mutableStateOf(RvxGameSettings.chords.first()) }
    val chord = if (chosen in RvxGameSettings.chords) chosen else RvxGameSettings.chords.first()
    val current by rememberUpdatedState(chord)
    var settings by remember { mutableStateOf(false) }
    var strumming by remember { mutableStateOf<Job?>(null) }

    val plucked = remember { FloatArray(6) { -100f } }
    val pulled = remember { arrayOfNulls<Offset>(6) }
    var struckAt by remember { mutableFloatStateOf(-100f) }
    var beat by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) beat = withFrameNanos { (it - start) / 1_000_000_000f }
    }

    fun pluck(string: Int) {
        plucked[string] = beat
        struckAt = beat
        voice.tone = RvxGameSettings.tone
        voice.volume = RvxGameSettings.volume
        midiOf(current, string)?.let { voice.pluck(string, it) }
        if (RvxGameSettings.vibrate) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    fun strum() {
        strumming?.cancel()
        strumming =
            scope.launch {
                for (string in 0..5) {
                    pluck(string)
                    delay(24)
                }
            }
    }

    fun close() {
        settings = false
        scope.launch { RvxGameSettings.save(store) }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // The bar: back, the chords in a sliding row, settings.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth().background(Color(0xE60D0B0E)).padding(horizontal = 28.dp, vertical = 8.dp),
            ) {
                BackButton(indonesian, onBack)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                ) {
                    RvxGameSettings.chords.forEach { name ->
                        val on = name == chord
                        val scale by animateFloatAsState(if (on) 1f else 0.9f, spring(dampingRatio = 0.45f), label = "chord")
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier =
                                Modifier
                                    .graphicsLayer {
                                        scaleX = scale
                                        scaleY = scale
                                    }.width(64.dp)
                                    .height(52.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (on) MaterialTheme.colorScheme.primary else Color(0xFF2C2C2E))
                                    .clickable {
                                        chosen = name
                                        // Chosen and heard at once.
                                        scope.launch {
                                            delay(16)
                                            strum()
                                        }
                                    },
                        ) {
                            Text(name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Pill(if (indonesian) "Atur" else "Setup", Color(0xFF2C2C2E)) { settings = true }
            }

            // The guitar takes all the rest; its strings and fretboard are measured in the same space.
            Box(Modifier.fillMaxWidth().weight(1f)) {
                // The wood does not move, so it is not drawn again each frame.
                Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
                    guitarBody(RvxGameSettings.tone)
                }
                Canvas(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val height = size.height.toFloat()
                                val reach = (stringY(height, 1) - stringY(height, 0)) / 2
                                val last = HashMap<PointerId, Float>()
                                val grabbed = HashMap<PointerId, Int>()

                                fun letGo(id: PointerId) {
                                    val string = grabbed.remove(id) ?: return
                                    pulled[string] = null
                                    pluck(string)
                                }

                                fun grab(
                                    id: PointerId,
                                    string: Int,
                                    at: Offset,
                                ) {
                                    grabbed[id] = string
                                    pulled[string] = Offset(at.x, at.y - stringY(height, string))
                                }

                                fun move(
                                    id: PointerId,
                                    at: Offset,
                                ) {
                                    val before = last.put(id, at.y)
                                    val held = grabbed[id]
                                    if (held != null) {
                                        val pull = at.y - stringY(height, held)
                                        if (abs(pull) <= reach) {
                                            pulled[held] = Offset(at.x, pull)
                                            return
                                        }
                                        letGo(id)
                                    }
                                    if (before == null) {
                                        (0..5).firstOrNull { abs(stringY(height, it) - at.y) <= reach }?.let { grab(id, it, at) }
                                        return
                                    }
                                    // Strings the finger passed over since the last look, in that order.
                                    val crossed = (0..5).filter { it != held && (stringY(height, it) - before) * (stringY(height, it) - at.y) < 0f }
                                    for (string in if (at.y >= before) crossed else crossed.reversed()) {
                                        if (abs(at.y - stringY(height, string)) > reach / 2) pluck(string) else grab(id, string, at)
                                    }
                                }

                                try {
                                    val first = awaitFirstDown()
                                    move(first.id, first.position)
                                    do {
                                        val event = awaitPointerEvent()
                                        for (change in event.changes) {
                                            if (change.pressed) {
                                                move(change.id, change.position)
                                            } else {
                                                letGo(change.id)
                                                last.remove(change.id)
                                            }
                                            change.consume()
                                        }
                                    } while (event.changes.any { it.pressed })
                                } finally {
                                    // Nothing may stay bent when a touch is taken away.
                                    pulled.fill(null)
                                }
                            }
                        },
                ) {
                    strikeBar((1f - (beat - struckAt) * 4f).coerceIn(0f, 1f))
                    strings(beat, plucked, pulled)
                }
            }
        }

        AnimatedVisibility(visible = settings, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable { close() })
        }
        AnimatedVisibility(
            visible = settings,
            enter = slideInHorizontally { it },
            exit = slideOutHorizontally { it },
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            GuitarSetup(indonesian) { close() }
        }
    }
}

@Composable
private fun GuitarSetup(
    indonesian: Boolean,
    onDone: () -> Unit,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier =
            Modifier
                .width(360.dp)
                .fillMaxHeight()
                .background(Color(0xFF1C1C1E))
                // Keeps a touch on the panel from closing it.
                .pointerInput(Unit) { }
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (indonesian) "Pengaturan gitar" else "Guitar setup",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            Pill(if (indonesian) "Selesai" else "Done", MaterialTheme.colorScheme.primary, onDone)
        }

        SetupTitle(if (indonesian) "Gitar" else "Guitar")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (if (indonesian) TONE_NAMES_ID else TONE_NAMES_EN).forEachIndexed { i, name ->
                Pill(name, if (RvxGameSettings.tone == i) MaterialTheme.colorScheme.primary else Color(0xFF2C2C2E)) { RvxGameSettings.tone = i }
            }
        }

        SetupTitle(if (indonesian) "Volume gitar" else "Guitar volume")
        Slider(value = RvxGameSettings.volume, onValueChange = { RvxGameSettings.volume = it })

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (indonesian) "Getar saat memetik" else "Vibrate on pluck", color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Switch(checked = RvxGameSettings.vibrate, onCheckedChange = { RvxGameSettings.vibrate = it })
        }

        SetupTitle(if (indonesian) "Chord yang ditampilkan" else "Chords on the bar")
        ALL_CHORDS.chunked(6).forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                line.forEach { name ->
                    val on = name in RvxGameSettings.chords
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier =
                            Modifier
                                .weight(1f)
                                .height(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (on) MaterialTheme.colorScheme.primary else Color(0xFF2C2C2E))
                                .border(0.5.dp, Color(0x33FFFFFF), RoundedCornerShape(10.dp))
                                .clickable {
                                    val next = if (on) RvxGameSettings.chords - name else ALL_CHORDS.filter { it == name || it in RvxGameSettings.chords }
                                    // At least one chord stays.
                                    if (next.isNotEmpty()) RvxGameSettings.chords = next
                                },
                    ) {
                        Text(name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        Box(Modifier.height(4.dp).clip(CircleShape))
    }
}

@Composable
private fun SetupTitle(text: String) {
    Text(text, color = Color(0xFF9E9EA6), fontSize = 12.sp, fontWeight = FontWeight.Bold)
}
