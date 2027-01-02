package com.maxrave.simpmusic.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import kotlinx.coroutines.launch
import com.maxrave.domain.manager.DataStoreManager
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maxrave.domain.RvxChords
import com.maxrave.domain.mediaservice.handler.MediaPlayerHandler
import com.maxrave.simpmusic.expect.rvxGuitarVoice
import com.maxrave.simpmusic.ui.icon.Pause
import com.maxrave.simpmusic.ui.icon.SimpIcons
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ceil
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import org.koin.compose.koinInject

private const val LANES = 4
private val LANE_COLORS = listOf(Color(0xFF34D17B), Color(0xFFFF4763), Color(0xFFFFC53D), Color(0xFF3FA9FF))

/** Seconds a note takes from the far end to the hit line. */
private const val TRAVEL = 2.2f
private const val WINDOW = 0.18f
private const val COUNTDOWN = 3f
private const val SHAKE = 0.3f

/** How much smaller the far end is than the hit line. */
private const val DEPTH = 2.6f
private const val HORIZON = 0.06f
private const val HIT = 0.76f
private const val WIDE = 0.54f

private class Gem(
    val at: Float,
    val lane: Int,
    val chord: String,
    /** Seconds the pad is to be held; 0 for a tap. */
    val hold: Float,
) {
    var hit = false
    var gone = false
    var held = false
}

/** Notes from the beats of a song: the lane follows the chord, and a long gap makes a held note. */
private fun gemsOf(sheet: List<RvxChords.Heard>): List<Gem> {
    val named = sheet.filter { it.name.isNotEmpty() }
    val chords = named.map { it.name }.distinct()
    val picked = ArrayList<RvxChords.Heard>()
    for (beat in named) {
        if (picked.isNotEmpty() && beat.ms - picked.last().ms < 300) continue
        picked.add(beat)
    }
    var run = 0
    return picked.mapIndexed { i, beat ->
        if (beat.down || picked.getOrNull(i - 1)?.name != beat.name) run = 0
        val base = chords.indexOf(beat.name)
        val lane = (base + intArrayOf(0, 1, 2, 1)[run++ % 4]) % LANES
        val gap = (picked.getOrNull(i + 1)?.ms?.minus(beat.ms) ?: 2_000L) / 1_000f
        Gem(beat.ms / 1_000f, lane, beat.name, if (gap >= 1f) (gap - 0.35f).coerceAtMost(2.5f) else 0f)
    }
}

/** A point of the road: [lane] counts lane widths from its left edge, [ahead] is in seconds. */
private fun DrawScope.road(
    lane: Float,
    ahead: Float,
): Triple<Offset, Float, Float> {
    val scale = 1f / (1f + (DEPTH - 1f) * (ahead / TRAVEL).coerceAtLeast(-0.12f))
    val far = 1f / DEPTH
    val y = size.height * (HORIZON + (HIT - HORIZON) * (scale - far) / (1f - far))
    val laneWide = size.width * WIDE / LANES * scale
    return Triple(Offset(size.width / 2 + (lane - LANES / 2f) * laneWide, y), laneWide, scale)
}

private fun DrawScope.oval(
    color: Color,
    centre: Offset,
    wide: Float,
    style: Stroke? = null,
) {
    val corner = Offset(centre.x - wide / 2, centre.y - wide * 0.26f)
    val box = Size(wide, wide * 0.52f)
    if (style == null) drawOval(color, corner, box) else drawOval(color, corner, box, style = style)
}

@Composable
internal fun RvxHighway(
    indonesian: Boolean,
    session: Session,
    sheet: List<RvxChords.Heard>,
    onClose: () -> Unit,
    onBack: () -> Unit,
) {
    val handler = koinInject<MediaPlayerHandler>()
    val voice = remember { rvxGuitarVoice() }
    DisposableEffect(voice) { onDispose { voice.release() } }
    val haptic = LocalHapticFeedback.current
    val store = koinInject<DataStoreManager>()
    val scope = rememberCoroutineScope()
    // The song plays softer under the guitar. This gain is separate from the player's volume, which is left alone.
    val songVolume = RvxGameSettings.songVolume
    LaunchedEffect(songVolume) { handler.player.sleepFadeFactor = songVolume }
    DisposableEffect(Unit) { onDispose { handler.player.sleepFadeFactor = 1f } }

    var round by remember { mutableIntStateOf(0) }
    val gems = remember(sheet, round) { gemsOf(sheet) }
    var score by remember(round) { mutableIntStateOf(0) }
    var streak by remember(round) { mutableIntStateOf(0) }
    var hits by remember(round) { mutableIntStateOf(0) }
    var best by remember(round) { mutableIntStateOf(0) }
    var meter by remember(round) { mutableFloatStateOf(0.6f) }
    var finished by remember(round) { mutableStateOf(false) }
    var paused by remember(round) { mutableStateOf(false) }
    val clock = remember(round) { mutableFloatStateOf(-COUNTDOWN) }
    // Fingers resting on each pad, and when each was last hit.
    val down = remember { IntArray(LANES) }
    val burst = remember(round) { FloatArray(LANES) { -100f } }
    var missedAt by remember(round) { mutableFloatStateOf(-100f) }
    var beat by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) beat = withFrameNanos { (it - start) / 1_000_000_000f }
    }

    fun miss() {
        streak = 0
        meter = (meter - 0.06f).coerceAtLeast(0f)
        missedAt = beat
        if (RvxGameSettings.vibrate) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    LaunchedEffect(round) {
        val song = session.song
        if (song != null) {
            handler.player.pause()
            handler.player.seekTo(0L)
        }
        var last = -1L
        var running = false
        var elapsed = -COUNTDOWN
        var points = 0f
        var seen = -1L
        var stalled = 0f
        while (true) {
            val frame = withFrameNanos { it }
            val step = if (last < 0L) 0f else ((frame - last) / 1_000_000_000f).coerceAtMost(0.1f)
            last = frame
            if (paused) {
                if (running && song != null) handler.player.pause()
                running = false
                continue
            }
            if (elapsed < 0f) {
                elapsed += step
            } else if (song != null) {
                if (!running) {
                    handler.player.play()
                    running = true
                }
                if (handler.player.currentMediaItem?.mediaId?.endsWith(song.videoId) != true) {
                    handler.player.pause()
                    finished = true
                    break
                }
                // The player reports its place only every 50 ms, too coarse to draw from. The notes move by
                // the frame clock and are eased onto the song, and stop when the song stops moving.
                val position = handler.player.currentPosition
                stalled = if (position == seen) stalled + step else 0f
                seen = position
                if (stalled < 0.25f) elapsed += step
                if (stalled == 0f) {
                    val off = position / 1_000f - elapsed
                    elapsed += if (abs(off) > 0.3f) off else off * 0.1f
                }
            } else {
                elapsed += step
            }
            clock.floatValue = elapsed
            for (gem in gems) {
                if (!gem.hit && !gem.gone && elapsed - gem.at > WINDOW) {
                    gem.gone = true
                    miss()
                }
                if (gem.held) {
                    if (down[gem.lane] > 0 && elapsed < gem.at + gem.hold) {
                        // A held note pays for every moment it is kept down.
                        points += step * 100f * multiplier(streak)
                        burst[gem.lane] = beat
                    } else {
                        gem.held = false
                    }
                }
            }
            if (points >= 1f) {
                score += points.toInt()
                points -= points.toInt()
            }
            if (elapsed > gems.last().at + gems.last().hold + 1.5f) {
                finished = true
                if (song != null) handler.player.pause()
                break
            }
        }
    }

    fun press(lane: Int) {
        down[lane]++
        if (paused || finished) return
        val now = clock.floatValue
        val gem = gems.firstOrNull { !it.hit && !it.gone && it.lane == lane && abs(it.at - now) <= WINDOW }
        if (gem == null) {
            // Pressing where nothing is due breaks the streak, once the song is under way.
            if (now > 0f) {
                streak = 0
                missedAt = beat
            }
            return
        }
        gem.hit = true
        gem.held = gem.hold > 0f
        hits++
        streak++
        best = maxOf(best, streak)
        score += 50 * multiplier(streak) * if (abs(gem.at - now) < WINDOW / 2) 2 else 1
        meter = (meter + 0.03f).coerceAtMost(1f)
        burst[lane] = beat
        voice.tone = RvxGameSettings.tone
        voice.volume = RvxGameSettings.volume
        // A whole strum, so the guitar is heard over the song.
        for (string in 2..5) midiOf(gem.chord, string)?.let { voice.pluck(string, it) }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF1B0F2E), Color(0xFF0B0712), Color(0xFF050308))))
            .graphicsLayer {
                val since = beat - missedAt
                translationX = if (since < SHAKE) sin(since * 80f) * 3.dp.toPx() * (1f - since / SHAKE) else 0f
            },
    ) {
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(round) {
                    awaitEachGesture {
                        val pads = HashMap<PointerId, Int>()

                        fun padAt(at: Offset): Int? {
                            val wide = size.width * WIDE / LANES
                            val lane = ((at.x - (size.width - wide * LANES) / 2) / wide)
                            return if (lane >= 0f && lane < LANES && at.y > size.height * 0.55f) lane.toInt() else null
                        }

                        fun lift(id: PointerId) {
                            pads.remove(id)?.let { down[it] = (down[it] - 1).coerceAtLeast(0) }
                        }
                        try {
                            do {
                                val event = awaitPointerEvent()
                                for (change in event.changes) {
                                    if (!change.pressed) {
                                        lift(change.id)
                                        continue
                                    }
                                    val pad = padAt(change.position)
                                    // A finger that slides onto another pad presses that one.
                                    if (pad != pads[change.id]) {
                                        lift(change.id)
                                        if (pad != null) {
                                            pads[change.id] = pad
                                            press(pad)
                                        }
                                    }
                                    change.consume()
                                }
                            } while (event.changes.any { it.pressed })
                        } finally {
                            pads.keys.toList().forEach(::lift)
                        }
                    }
                },
        ) {
            val now = clock.floatValue
            val stamp = beat

            fun quad(
                left: Float,
                right: Float,
                from: Float,
                to: Float,
            ) = Path().apply {
                val a = road(left, to).first
                val b = road(right, to).first
                val c = road(right, from).first
                val d = road(left, from).first
                moveTo(a.x, a.y)
                lineTo(b.x, b.y)
                lineTo(c.x, c.y)
                lineTo(d.x, d.y)
                close()
            }

            val power = multiplier(streak) == 4
            // The road, its lanes and the fret lines running towards the player.
            drawPath(quad(0f, LANES.toFloat(), -0.25f, TRAVEL), Brush.verticalGradient(listOf(Color(0xFF17101F), Color(0xFF2A1C33))))
            for (lane in 0..LANES) {
                val edge = lane == 0 || lane == LANES
                drawLine(
                    if (edge) (if (power) Color(0xFF4FE3FF) else Color(0xFFC9A6FF)) else Color(0x44FFFFFF),
                    road(lane.toFloat(), TRAVEL).first,
                    road(lane.toFloat(), -0.25f).first,
                    (if (edge) 4 else 1).dp.toPx(),
                )
            }
            var ahead = 0.5f - (now % 0.5f + 0.5f) % 0.5f
            while (ahead < TRAVEL) {
                drawLine(Color(0x33FFFFFF), road(0f, ahead).first, road(LANES.toFloat(), ahead).first, 2.dp.toPx())
                ahead += 0.5f
            }
            // A lane lights up while its pad is held.
            for (lane in 0 until LANES) {
                if (down[lane] > 0) drawPath(quad(lane.toFloat(), lane + 1f, 0f, TRAVEL), LANE_COLORS[lane].copy(alpha = 0.14f))
            }

            if (power) drawPath(quad(0f, LANES.toFloat(), -0.25f, TRAVEL), Color(0xFF2AD4FF).copy(alpha = 0.10f + 0.06f * sin(stamp * 8f)))

            // The pads.
            for (lane in 0 until LANES) {
                val (at, wide) = road(lane + 0.5f, 0f)
                val color = LANE_COLORS[lane]
                val pressed = down[lane] > 0
                oval(Color(0xFF0A070D), at + Offset(0f, 8.dp.toPx()), wide * 0.86f)
                oval(if (pressed) color else color.copy(alpha = 0.25f), at, wide * 0.86f)
                oval(color, at, wide * 0.86f, Stroke(5.dp.toPx()))
                oval(if (pressed) Color.White else Color(0xFF1C1624), at, wide * 0.4f)
            }

            // Notes, the far ones first so near ones lie on top.
            for (i in gems.indices.reversed()) {
                val gem = gems[i]
                val far = gem.at - now
                val end = far + gem.hold
                if (far > TRAVEL || end < -0.25f || (gem.hit && !gem.held)) continue
                val color = if (gem.gone) Color(0xFF6B6570) else LANE_COLORS[gem.lane]
                if (gem.hold > 0f) {
                    val from = if (gem.held) 0f else far
                    drawPath(quad(gem.lane + 0.38f, gem.lane + 0.62f, from, end.coerceAtMost(TRAVEL)), color.copy(alpha = if (gem.held) 1f else 0.6f))
                }
                if (gem.hit) continue
                val (at, wide) = road(gem.lane + 0.5f, far)
                oval(Color(0x88000000), at + Offset(0f, wide * 0.08f), wide * 0.8f)
                oval(color, at, wide * 0.78f)
                oval(Color.White, at - Offset(0f, wide * 0.05f), wide * 0.5f)
                oval(color, at - Offset(0f, wide * 0.08f), wide * 0.26f)
            }

            // Flames off a pad that has just been hit.
            for (lane in 0 until LANES) {
                val since = stamp - burst[lane]
                if (since > 0.3f) continue
                val (at, wide) = road(lane + 0.5f, 0f)
                val fade = 1f - since / 0.3f
                drawPath(quad(lane.toFloat(), lane + 1f, 0f, TRAVEL * 0.6f), LANE_COLORS[lane].copy(alpha = 0.3f * fade))
                drawCircle(Brush.radialGradient(listOf(LANE_COLORS[lane].copy(alpha = fade), Color.Transparent), at, wide), wide, at)
                oval(Color.White.copy(alpha = fade), at, wide * (0.9f + since * 3f), Stroke(3.dp.toPx()))
                // Sparks thrown up and falling back.
                for (k in 0 until 12) {
                    val angle = k * 0.5236f + lane
                    val spark = at + Offset(cos(angle) * wide * since * 3f, -abs(sin(angle)) * wide * since * 5f + wide * since * since * 9f)
                    drawCircle(if (k % 2 == 0) Color.White else LANE_COLORS[lane], 3.5.dp.toPx() * fade, spark)
                }
                for (k in -3..3) {
                    val tip = at + Offset(k * wide * (0.08f + since * 0.5f), -wide * (0.3f + since * 2.2f) * (1f - abs(k) * 0.14f))
                    drawLine(Color(0xFFFFE9A8).copy(alpha = fade), at, tip, 3.dp.toPx(), StrokeCap.Round)
                }
            }
            if (stamp - missedAt < SHAKE) drawRect(Color(0xFFFF2D3F).copy(alpha = 0.22f * (1f - (stamp - missedAt) / SHAKE)))
        }

        // Left: back, score, streak.
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.align(Alignment.TopStart).padding(start = 30.dp, top = 10.dp)) {
            BackButton(indonesian, onBack)
            ScoreBoard(indonesian, { score }, { streak })
        }
        // Right: pause, title, how well it is going, the chord now.
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.align(Alignment.TopEnd).padding(end = 30.dp, top = 10.dp),
        ) {
            RoundButton({ paused = true }) {
                Icon(SimpIcons.Pause, contentDescription = if (indonesian) "Jeda" else "Pause", tint = Color.White)
            }
            Text(session.title, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(140.dp))
            // The meter: a needle over red, yellow and green.
            Canvas(Modifier.size(width = 110.dp, height = 60.dp)) {
                val box = Size(size.width - 16.dp.toPx(), size.width - 16.dp.toPx())
                val corner = Offset(8.dp.toPx(), 8.dp.toPx())
                listOf(LANE_COLORS[1], LANE_COLORS[2], LANE_COLORS[0]).forEachIndexed { i, color ->
                    drawArc(color, 180f + i * 60f, 58f, false, corner, box, style = Stroke(10.dp.toPx()))
                }
                val angle = PI.toFloat() * (1f + meter)
                val foot = Offset(size.width / 2, corner.y + box.height / 2)
                drawLine(Color.White, foot, foot + Offset(cos(angle), sin(angle)) * (box.width / 2), 4.dp.toPx(), StrokeCap.Round)
                drawCircle(Color.White, 6.dp.toPx(), foot)
            }
            ChordNow(gems, clock)
        }

        Praise(
            indonesian = indonesian,
            round = round,
            hits = { hits },
            streak = { streak },
            missedNow = { beat - missedAt < 0.4f },
            hidden = finished || paused,
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 40.dp),
        )

        val count by remember(round) { derivedStateOf { ceil(-clock.floatValue).toInt() } }
        if (count > 0 && !paused) {
            // The one thing to know is shown while the count runs.
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.align(Alignment.Center)) {
                Text(
                    "$count",
                    color = Color.White,
                    fontSize = 72.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier =
                        Modifier.graphicsLayer {
                            val left = -clock.floatValue
                            val pop = 1f + (left - floor(left)).coerceIn(0f, 1f) * 0.35f
                            scaleX = pop
                            scaleY = pop
                        },
                )
                Text(
                    if (indonesian) "Tekan tombol warna saat nadanya sampai. Berekor: tahan." else "Press the pad as its note arrives. Hold the tails.",
                    color = Color.White,
                    fontSize = 13.sp,
                )
            }
        }

        if (finished || paused) {
            Panel(Modifier.align(Alignment.Center), if (finished) (if (indonesian) "Selesai!" else "Done!") else (if (indonesian) "Dijeda" else "Paused")) {
                if (finished) {
                    val percent = if (gems.isEmpty()) 0 else hits * 100 / gems.size
                    Stars(if (percent >= 95) 5 else if (percent >= 80) 4 else if (percent >= 60) 3 else if (percent >= 35) 2 else 1)
                    Text(
                        if (indonesian) "Kena $percent% ($hits/${gems.size}) • beruntun $best • skor $score" else "Hit $percent% ($hits/${gems.size}) • streak $best • score $score",
                        color = Color(0xFFD0D0D6),
                        fontSize = 13.sp,
                    )
                }
                if (session.song != null && !finished) {
                    Text(if (indonesian) "Volume lagu" else "Song volume", color = Color(0xFF9E9EA6), fontSize = 12.sp)
                    Slider(
                        value = songVolume,
                        onValueChange = { RvxGameSettings.songVolume = it },
                        onValueChangeFinished = { scope.launch { RvxGameSettings.save(store) } },
                        modifier = Modifier.width(260.dp),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 6.dp)) {
                    Pill(if (session.song == null) (if (indonesian) "Menu" else "Menu") else if (indonesian) "Lagu lain" else "Other", Color(0xFF2C2C2E), onBack)
                    Pill(if (indonesian) "Ulangi" else "Restart", Color(0xFF2C2C2E)) {
                        paused = false
                        round++
                    }
                    Pill(if (indonesian) "Keluar" else "Exit", Color(0xFF2C2C2E), onClose)
                    if (!finished) Pill(if (indonesian) "Lanjut" else "Resume", MaterialTheme.colorScheme.primary) { paused = false }
                }
            }
        }
    }
}

// These three read values that change many times a second. Each is its own function so that only it is
// recomposed, not the whole game screen.
@Composable
private fun ScoreBoard(
    indonesian: Boolean,
    score: () -> Int,
    streak: () -> Int,
) {
    val times by remember { derivedStateOf { multiplier(streak()) } }
    val bump = remember { Animatable(1f) }
    LaunchedEffect(times) {
        bump.snapTo(1.25f)
        bump.animateTo(1f, spring(dampingRatio = 0.35f))
    }
    Column(
        Modifier
            .graphicsLayer {
                scaleX = bump.value
                scaleY = bump.value
            }.clip(RoundedCornerShape(14.dp))
            .background(Color(0xCC1C1C1E))
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(if (indonesian) "Skor" else "Score", color = Color(0xFF9E9EA6), fontSize = 11.sp)
        Text("${score()}", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        Text("x${multiplier(streak())}  •  ${streak()}", color = Color(0xFFFFC53D), fontSize = 13.sp, fontWeight = FontWeight.Bold)
        // Ten lights towards the next multiplier.
        Canvas(Modifier.size(width = 90.dp, height = 8.dp)) {
            val lit = if (streak() >= 30) 10 else streak() % 10
            for (i in 0 until 10) {
                drawCircle(if (i < lit) Color(0xFFFFC53D) else Color(0xFF3A3640), 3.dp.toPx(), Offset((4 + i * 9).dp.toPx(), size.height / 2))
            }
        }
    }
}

/** The stars won, popping in one after another. */
@Composable
private fun Stars(won: Int) {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(won) { shown.animateTo(won.toFloat(), tween(won * 260)) }
    Canvas(Modifier.size(width = 200.dp, height = 40.dp)) {
        for (i in 0 until 5) {
            val part = (shown.value - i).coerceIn(0f, 1f)

            fun star(radius: Float) =
                Path().apply {
                    for (k in 0 until 10) {
                        val angle = -PI.toFloat() / 2 + k * PI.toFloat() / 5
                        val r = if (k % 2 == 0) radius else radius * 0.45f
                        val x = (20 + i * 40).dp.toPx() + cos(angle) * r
                        val y = size.height / 2 + sin(angle) * r
                        if (k == 0) moveTo(x, y) else lineTo(x, y)
                    }
                    close()
                }
            drawPath(star(16.dp.toPx()), Color(0xFF3A3640))
            if (part > 0f) drawPath(star(16.dp.toPx() * (part + 0.4f * sin(PI.toFloat() * part))), Color(0xFFFFC53D))
        }
    }
}

@Composable
private fun ChordNow(
    gems: List<Gem>,
    clock: FloatState,
) {
    val chord by remember(gems, clock) { derivedStateOf { gems.firstOrNull { it.at >= clock.floatValue - 0.2f }?.chord.orEmpty() } }
    Text(chord, color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold)
}

@Composable
private fun Praise(
    indonesian: Boolean,
    round: Int,
    hits: () -> Int,
    streak: () -> Int,
    missedNow: () -> Boolean,
    hidden: Boolean,
    modifier: Modifier,
) {
    var praise by remember { mutableStateOf(false) }
    LaunchedEffect(round) {
        praise = false
        snapshotFlow(hits).collectLatest {
            if (it == 0) return@collectLatest
            praise = true
            delay(350)
            praise = false
        }
    }
    val missed by remember(round) { derivedStateOf(missedNow) }
    AnimatedVisibility(
        visible = (praise || missed) && !hidden,
        enter = scaleIn(spring(dampingRatio = 0.4f), initialScale = 0.5f) + fadeIn(),
        exit = fadeOut(),
        modifier = modifier,
    ) {
        Text(
            if (missed) (if (indonesian) "Meleset" else "Miss") else (if (streak() > 0 && streak() % 25 == 0) "${streak()} ${if (indonesian) "beruntun!" else "streak!"}" else if (indonesian) "Pas!" else "Nice!"),
            color = if (missed) Color(0xFFFF5A66) else Color(0xFF6CF29A),
            fontSize = 28.sp,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

@Composable
private fun Panel(
    modifier: Modifier,
    title: String,
    content: @Composable () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xF21C1C1E)).padding(22.dp),
    ) {
        Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        content()
    }
}

private fun multiplier(streak: Int) = (1 + streak / 10).coerceAtMost(4)
