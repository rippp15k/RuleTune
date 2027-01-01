package com.maxrave.simpmusic.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.maxrave.domain.mediaservice.handler.MediaPlayerHandler
import com.maxrave.simpmusic.ui.icon.Delete
import com.maxrave.simpmusic.ui.icon.SimpIcons
import com.maxrave.simpmusic.ui.theme.typo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private const val HOLD_MS = 1_100
private const val UNDO_MS = 4_000

private fun indonesian() = Locale.current.language.let { it == "id" || it == "in" }

/** A short squash and stretch while a finger is down. It only watches the finger, so clicks still work. */
fun Modifier.rvxSquash(): Modifier =
    composed {
        var down by remember { mutableStateOf(false) }
        val pressed by animateFloatAsState(if (down) 1f else 0f, spring(dampingRatio = 0.35f, stiffness = Spring.StiffnessMedium))
        graphicsLayer {
            scaleX = 1f + 0.05f * pressed
            scaleY = 1f - 0.09f * pressed
        }.pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                down = true
                waitForUpOrCancellation()
                down = false
            }
        }
    }

/** Rows of a panel arrive one after another. */
fun Modifier.rvxStagger(index: Int): Modifier =
    composed {
        val shown = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            delay(index.coerceAtMost(12) * 45L)
            shown.animateTo(1f, spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow))
        }
        graphicsLayer {
            alpha = shown.value.coerceIn(0f, 1f)
            translationY = (1f - shown.value) * 24.dp.toPx()
        }
    }

/** A gentle float for something waiting on an empty screen. */
fun Modifier.rvxIdle(): Modifier =
    composed {
        val time = rememberInfiniteTransition()
        val rise by time.animateFloat(-1f, 1f, infiniteRepeatable(tween(1_400), RepeatMode.Reverse))
        graphicsLayer { translationY = rise * 5.dp.toPx() }
    }

/**
 * For what cannot be undone: the fill has to reach the end while held. Letting go early says nothing
 * happened. At the end the button turns round and a check is drawn before [onConfirm] runs.
 */
@Composable
fun HoldToConfirm(
    label: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    onConfirm: () -> Unit,
) {
    val confirm by rememberUpdatedState(onConfirm)
    val progress = remember { Animatable(0f) }
    val check = remember { Animatable(0f) }
    var holding by remember { mutableStateOf(false) }
    var cancelled by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val red = MaterialTheme.colorScheme.error
    val ink = MaterialTheme.colorScheme.onSurface
    val id = indonesian()
    val corner by animateFloatAsState(if (holding || check.value > 0f) 28f else 12f)
    LaunchedEffect(cancelled) {
        if (cancelled) {
            delay(1_600)
            cancelled = false
        }
    }
    Row(
        modifier =
            modifier
                .rvxSquash()
                .clip(RoundedCornerShape(corner.dp))
                .background(red.copy(alpha = 0.14f))
                .drawBehind { drawRect(red.copy(alpha = 0.55f), size = Size(size.width * progress.value, size.height)) }
                // A screen reader cannot hold, so its activation confirms directly.
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    onClick(label) {
                        confirm()
                        true
                    }
                }.pointerInput(Unit) {
                    detectTapGestures(
                        onPress = {
                            holding = true
                            cancelled = false
                            val filling =
                                scope.launch {
                                    progress.animateTo(1f, tween(HOLD_MS, easing = LinearEasing))
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    check.animateTo(1f, tween(320))
                                    delay(180)
                                    confirm()
                                    check.snapTo(0f)
                                    progress.snapTo(0f)
                                }
                            tryAwaitRelease()
                            holding = false
                            if (progress.value < 1f) {
                                filling.cancel()
                                cancelled = true
                                scope.launch { progress.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) }
                            }
                        },
                    )
                }.padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (check.value > 0f) {
            Box(
                modifier =
                    Modifier.size(20.dp).drawBehind {
                        val tick =
                            Path().apply {
                                moveTo(size.width * 0.12f, size.height * 0.55f)
                                lineTo(size.width * 0.4f, size.height * 0.8f)
                                lineTo(size.width * 0.9f, size.height * 0.24f)
                            }
                        val drawn = Path()
                        val measure = PathMeasure()
                        measure.setPath(tick, false)
                        measure.getSegment(0f, measure.length * check.value, drawn, true)
                        drawPath(drawn, ink, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
                    },
            )
        } else if (icon != null) {
            Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(20.dp))
        }
        Column {
            Text(text = label, style = typo().labelSmall, color = ink)
            Text(
                text =
                    when {
                        holding -> if (id) "Terus tahan..." else "Keep holding..."
                        cancelled -> if (id) "Batal, tidak ada yang dihapus" else "Cancelled, nothing removed"
                        else -> if (id) "Tekan terus, jangan dilepas" else "Press and hold"
                    },
                style = typo().bodySmall,
                color = ink.copy(alpha = 0.7f),
            )
        }
    }
}

/**
 * A row thrown away to the left. The card follows the finger and tilts, the bin behind it opens up and
 * jumps once far enough, then the card flies off and the rows below close the gap. A short pull springs
 * back. While [removed] the row takes no room; taking that back brings the card in again.
 */
@Composable
fun SwipeToRemove(
    enabled: Boolean,
    removed: Boolean,
    onRemove: () -> Unit,
    content: @Composable () -> Unit,
) {
    val remove by rememberUpdatedState(onRemove)
    val offset = remember { Animatable(0f) }
    var width by remember { mutableStateOf(1) }
    var armed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val red = MaterialTheme.colorScheme.error
    val pop by animateFloatAsState(if (armed) 1.35f else 1f, spring(dampingRatio = 0.3f, stiffness = Spring.StiffnessMedium))
    LaunchedEffect(removed) {
        if (!removed && offset.value != 0f) {
            armed = false
            offset.animateTo(0f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessLow))
        }
    }
    val drag =
        rememberDraggableState { amount ->
            val now = offset.value
            // Pulling the other way only gives a little.
            val next = now + if (now + amount > 0f) amount * 0.2f else amount
            val far = next < -width / 3f
            if (far != armed) {
                armed = far
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            }
            scope.launch { offset.snapTo(next) }
        }
    AnimatedVisibility(
        visible = !removed,
        enter = expandVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeIn(),
        exit = shrinkVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeOut(),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .onSizeChanged { width = it.width.coerceAtLeast(1) }
                    .draggable(
                        state = drag,
                        orientation = Orientation.Horizontal,
                        enabled = enabled,
                        onDragStopped = { velocity ->
                            // A quick flick counts even when short.
                            if (armed || (velocity < -1_800f && offset.value < 0f)) {
                                offset.animateTo(-width * 1.25f, tween(230, easing = FastOutLinearInEasing))
                                remove()
                            } else {
                                armed = false
                                offset.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium))
                            }
                        },
                    ),
        ) {
            Row(
                modifier =
                    Modifier
                        .matchParentSize()
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                        .graphicsLayer { alpha = (-offset.value / 80.dp.toPx()).coerceIn(0f, 1f) }
                        .clip(RoundedCornerShape(14.dp))
                        .background(red.copy(alpha = if (armed) 0.85f else 0.45f))
                        .padding(end = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    SimpIcons.Delete,
                    contentDescription = null,
                    tint = Color.White,
                    modifier =
                        Modifier.size(22.dp).graphicsLayer {
                            scaleX = pop
                            scaleY = pop
                        },
                )
                Text(text = if (indonesian()) "BUANG" else "REMOVE", style = typo().titleSmall, color = Color.White)
            }
            Box(
                modifier =
                    Modifier
                        .offset { IntOffset(offset.value.roundToInt(), 0) }
                        .graphicsLayer {
                            rotationZ = (offset.value / width * 7f).coerceAtLeast(-9f)
                            shape = RoundedCornerShape(14.dp)
                            clip = offset.value != 0f
                        }.drawBehind {
                            drawRect(Color.White.copy(alpha = 0.1f * (abs(offset.value) / 60f).coerceAtMost(1f)))
                        },
            ) { content() }
        }
    }
}

/** A queue removal that waits a few seconds, so it can be taken back without adding anything again. */
class QueueRemoval internal constructor(
    private val handler: MediaPlayerHandler,
    private val scope: CoroutineScope,
) {
    var pending by mutableStateOf<String?>(null)
        private set
    private var timer: Job? = null

    fun request(key: String) {
        commit()
        pending = key
        timer =
            scope.launch {
                delay(UNDO_MS.toLong())
                timer = null
                commit()
            }
    }

    fun undo() {
        timer?.cancel()
        timer = null
        pending = null
    }

    fun commit() {
        timer?.cancel()
        timer = null
        val key = pending ?: return
        // Keys are "videoId#occurrence", as both queues name their rows.
        val seen = HashMap<String, Int>()
        val index =
            handler.queueData.value
                ?.data
                ?.listTracks
                .orEmpty()
                .indexOfFirst {
                    val occurrence = seen.getOrElse(it.videoId) { 0 }
                    seen[it.videoId] = occurrence + 1
                    "${it.videoId}#$occurrence" == key
                }
        if (index >= 0 && index != handler.currentOrderIndex()) handler.removeMediaItem(index)
        pending = null
    }
}

@Composable
fun rememberQueueRemoval(handler: MediaPlayerHandler): QueueRemoval {
    val scope = rememberCoroutineScope()
    val removal = remember(handler) { QueueRemoval(handler, scope) }
    DisposableEffect(removal) { onDispose { removal.commit() } }
    return removal
}

/** Offers the song back, with a line running out while it still can be. */
@Composable
fun UndoBar(
    removal: QueueRemoval,
    modifier: Modifier = Modifier,
) {
    val left = remember { Animatable(1f) }
    LaunchedEffect(removal.pending) {
        if (removal.pending != null) {
            left.snapTo(1f)
            left.animateTo(0f, tween(UNDO_MS, easing = LinearEasing))
        }
    }
    val id = indonesian()
    AnimatedVisibility(
        visible = removal.pending != null,
        modifier = modifier,
        enter = slideInVertically(spring(dampingRatio = 0.6f)) { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut(),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF2B2B2E))
                    .drawBehind {
                        drawRect(
                            Color.White.copy(alpha = 0.6f),
                            topLeft = Offset(0f, size.height - 2.dp.toPx()),
                            size = Size(size.width * left.value, 2.dp.toPx()),
                        )
                    }.padding(start = 16.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (id) "Lagu dihapus dari antrean" else "Removed from the queue",
                style = typo().bodySmall,
                color = Color.White,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (id) "Batal" else "Undo",
                style = typo().titleSmall,
                color = Color.White,
                modifier =
                    Modifier
                        .rvxSquash()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { removal.undo() }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
            )
        }
    }
}

/**
 * A list pulled past its end stretches away from the edge, says so, and springs back when let go. It takes
 * the place of the platform's own overscroll effect.
 */
@Composable
fun RubberBand(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val pull = remember { Animatable(0f) }
    var height by remember { mutableStateOf(1) }
    val scope = rememberCoroutineScope()
    val connection =
        remember {
            object : NestedScrollConnection {
                // Kept beside the animation, since several moves can arrive before one is applied.
                var at = 0f

                fun move(to: Float) {
                    at = to
                    scope.launch { pull.snapTo(to) }
                }

                override fun onPreScroll(
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    // Moving back first takes up the stretch.
                    if (at == 0f || available.y * at >= 0f) return Offset.Zero
                    val used = if (abs(available.y) > abs(at)) -at else available.y
                    move(at + used)
                    return Offset(0f, used)
                }

                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (source != NestedScrollSource.UserInput || available.y == 0f) return Offset.Zero
                    // The further it is pulled, the harder it gets.
                    val give = 0.5f * (1f - abs(at) / (height * 0.45f)).coerceAtLeast(0.05f)
                    move(at + available.y * give)
                    return Offset(0f, available.y)
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (at == 0f) return Velocity.Zero
                    at = 0f
                    scope.launch { pull.animateTo(0f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessLow)) }
                    return available
                }
            }
        }
    val id = indonesian()
    Box(modifier = modifier.onSizeChanged { height = it.height.coerceAtLeast(1) }.nestedScroll(connection)) {
        Text(
            text =
                if (pull.value >= 0f) {
                    if (id) "Sudah paling atas" else "That is the top"
                } else {
                    if (id) "Sudah paling bawah" else "That is the bottom"
                },
            style = typo().bodySmall,
            color = Color.White.copy(alpha = 0.75f),
            modifier =
                Modifier
                    .align(if (pull.value >= 0f) Alignment.TopCenter else Alignment.BottomCenter)
                    .padding(vertical = 14.dp)
                    .graphicsLayer { alpha = (abs(pull.value) / 60.dp.toPx()).coerceAtMost(1f) },
        )
        CompositionLocalProvider(LocalOverscrollFactory provides null) {
            Box(modifier = Modifier.graphicsLayer { translationY = pull.value }) { content() }
        }
    }
}
