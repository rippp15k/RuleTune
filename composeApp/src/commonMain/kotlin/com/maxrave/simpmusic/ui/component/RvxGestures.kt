package com.maxrave.simpmusic.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.maxrave.simpmusic.ui.icon.Delete
import com.maxrave.simpmusic.ui.icon.SimpIcons
import com.maxrave.simpmusic.ui.theme.typo
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private const val HOLD_MS = 900

/** For what cannot be undone: it happens only after being held until the fill reaches the end. */
@Composable
fun HoldToConfirm(
    label: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    onConfirm: () -> Unit,
) {
    val confirm by rememberUpdatedState(onConfirm)
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val red = MaterialTheme.colorScheme.error
    val indonesian = Locale.current.language.let { it == "id" || it == "in" }
    val text = if (indonesian) "Tahan: $label" else "Hold: $label"
    Row(
        modifier =
            modifier
                .clip(RoundedCornerShape(12.dp))
                .background(red.copy(alpha = 0.14f))
                .drawBehind { drawRect(red.copy(alpha = 0.45f), size = Size(size.width * progress.value, size.height)) }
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
                            val filling =
                                scope.launch {
                                    progress.animateTo(1f, tween(HOLD_MS, easing = LinearEasing))
                                    confirm()
                                }
                            tryAwaitRelease()
                            if (progress.value < 1f) filling.cancel()
                            scope.launch { progress.animateTo(0f, tween(150)) }
                        },
                    )
                }.padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
        Text(text = text, style = typo().labelSmall, color = MaterialTheme.colorScheme.onSurface)
    }
}

/**
 * Drag a row to the left past a third of its width to remove it. The other way it only gives a little and
 * springs back. A row that may not be removed ([enabled] false) stays put.
 */
@Composable
fun SwipeToRemove(
    enabled: Boolean,
    onRemove: () -> Unit,
    content: @Composable () -> Unit,
) {
    val remove by rememberUpdatedState(onRemove)
    val offset = remember { Animatable(0f) }
    val width = remember { intArrayOf(0) }
    val scope = rememberCoroutineScope()
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .onSizeChanged { width[0] = it.width }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    var dragged = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { dragged = offset.value },
                        onDragEnd = {
                            scope.launch {
                                if (width[0] > 0 && dragged < -width[0] / 3f) {
                                    offset.animateTo(-width[0].toFloat(), tween(150))
                                    remove()
                                }
                                // Also after removing: the row stays if the queue had already changed.
                                offset.animateTo(0f)
                            }
                        },
                        onDragCancel = { scope.launch { offset.animateTo(0f) } },
                    ) { change, amount ->
                        change.consume()
                        dragged += amount
                        scope.launch { offset.snapTo(if (dragged > 0f) dragged * 0.2f else dragged) }
                    }
                },
    ) {
        Box(
            modifier =
                Modifier
                    .matchParentSize()
                    .graphicsLayer { alpha = if (offset.value < -1f) (abs(offset.value) / 120f).coerceAtMost(1f) else 0f }
                    .background(MaterialTheme.colorScheme.error.copy(alpha = 0.55f)),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Icon(SimpIcons.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.onError, modifier = Modifier.padding(end = 24.dp).size(22.dp))
        }
        Box(modifier = Modifier.offset { IntOffset(offset.value.roundToInt(), 0) }) { content() }
    }
}
