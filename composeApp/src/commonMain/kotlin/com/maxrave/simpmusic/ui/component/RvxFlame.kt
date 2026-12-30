package com.maxrave.simpmusic.ui.component

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sqrt

/** The colours of one stage of the flame: outer, middle and inner tongue, then glow and sparks. */
private class FlamePalette(
    val outer: List<Color>,
    val middle: List<Color>,
    val inner: List<Color>,
    val glow: Color,
    val spark: Color,
)

private val OrangeFlame =
    FlamePalette(
        listOf(Color(0xFFFFB321), Color(0xFFFF6A13), Color(0xFFE8341C)),
        listOf(Color(0xFFFFE259), Color(0xFFFF9A1F)),
        listOf(Color(0xFFFFFBE0), Color(0xFFFFD447)),
        Color(0x55FF7A1A),
        Color(0xFFFFC043),
    )

/** 30 days purple, 100 blue, 500 green, 1000 black; orange before that. */
private fun flamePalette(days: Int): FlamePalette =
    when {
        days >= 1000 ->
            FlamePalette(
                listOf(Color(0xFF4A4A55), Color(0xFF17171C), Color(0xFF000000)),
                listOf(Color(0xFF2C2C35), Color(0xFF08080A)),
                listOf(Color(0xFFFFFFFF), Color(0xFFB9B9C8)),
                Color(0x66FFFFFF),
                Color(0xFFE6E6F0),
            )
        days >= 500 ->
            FlamePalette(
                listOf(Color(0xFF4BF08A), Color(0xFF12B95A), Color(0xFF067A3C)),
                listOf(Color(0xFFB9FF7A), Color(0xFF2BD96B)),
                listOf(Color(0xFFF2FFE8), Color(0xFFA6F77B)),
                Color(0x552BE070),
                Color(0xFF8CFFB0),
            )
        days >= 100 ->
            FlamePalette(
                listOf(Color(0xFF4CC3FF), Color(0xFF1877F2), Color(0xFF1B3FC4)),
                listOf(Color(0xFF8FE8FF), Color(0xFF2E9BFF)),
                listOf(Color(0xFFF0FDFF), Color(0xFF9BE4FF)),
                Color(0x552E9BFF),
                Color(0xFF9BE4FF),
            )
        days >= 30 ->
            FlamePalette(
                listOf(Color(0xFFD57BFF), Color(0xFF9B3DF0), Color(0xFF5E1BB8)),
                listOf(Color(0xFFF2A8FF), Color(0xFFB455F5)),
                listOf(Color(0xFFFDF0FF), Color(0xFFE3A6FF)),
                Color(0x55A94BF5),
                Color(0xFFE3A6FF),
            )
        else -> OrangeFlame
    }

/**
 * The streak flame. It burns once today is counted; until then it is grey and nothing is animating.
 * Its colour moves up a stage as the streak of [days] grows.
 *
 * It is drawn the way fire moves: tongues whose edges ripple with noise that travels upwards, little
 * flames that tear off the top, and embers that rise and die.
 */
@Composable
fun RvxFlame(
    lit: Boolean,
    modifier: Modifier = Modifier,
    days: Int = 0,
) {
    if (!lit) {
        Canvas(modifier) { tongue(0f, 0, 0.34f, 0.86f, 0f, listOf(Color(0xFF8A8A8A), Color(0xFF5C5C5C))) }
        return
    }
    val palette = flamePalette(days)
    val seconds = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) seconds.floatValue = withFrameNanos { (it - start) / 1_000_000_000f }
    }
    // Read only while drawing, so a frame repaints the canvas and recomposes nothing.
    Canvas(modifier) {
        val t = seconds.floatValue
        val breathe = 1f + noise(t * 3.1f, 7) * 0.08f
        val centre = Offset(size.width / 2, size.height * 0.68f)
        val glow = size.width * (0.62f + noise(t * 5f, 3) * 0.05f)
        drawCircle(Brush.radialGradient(listOf(palette.glow, Color.Transparent), centre, glow), radius = glow, center = centre)

        tongue(t, 1, 0.34f, 0.84f * breathe, 0f, palette.outer)
        tongue(t * 1.25f, 2, 0.25f, 0.62f * breathe, 0.015f, palette.middle)
        tongue(t * 1.6f, 3, 0.15f, 0.38f * breathe, 0.03f, palette.inner)

        // Flames that break away from the tip, shrinking as they climb.
        repeat(4) { i ->
            val life = (t * (0.9f + i * 0.13f) + i * 0.29f) % 1f
            val x = size.width * (0.5f + noise(t * 1.7f + i * 9f, i) * 0.2f * (0.4f + life))
            val y = size.height * (0.46f - life * 0.4f)
            val wide = size.width * 0.075f * (1f - life)
            val colour = palette.outer[if (life < 0.5f) 0 else 1]
            val wisp =
                Path().apply {
                    moveTo(x, y - wide * 2.4f)
                    quadraticTo(x + wide * 1.2f, y, x, y + wide)
                    quadraticTo(x - wide * 1.2f, y, x, y - wide * 2.4f)
                    close()
                }
            drawPath(wisp, colour.copy(alpha = (1f - life) * 0.85f))
        }
        // Embers, each with its own pace and drift.
        repeat(9) { i ->
            val life = (t * (0.45f + (i % 4) * 0.11f) + i * 0.618f) % 1f
            val x = size.width * (0.5f + ((i * 0.37f) % 0.5f - 0.25f) + noise(t * 2f + i * 5f, i + 11) * 0.12f * life)
            val y = size.height * (0.8f - life * 0.82f)
            drawCircle(palette.spark.copy(alpha = (1f - life) * 0.9f), size.width * 0.018f * (1.4f - life), Offset(x, y))
        }
    }
}

/** Smooth random motion between -1 and 1. */
private fun noise(
    x: Float,
    seed: Int,
): Float {
    val i = floor(x).toInt()
    val f = x - i
    fun at(n: Int): Float {
        var h = n * 374761393 + seed * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        return ((h xor (h ushr 16)) and 0xFFFF) / 32767.5f - 1f
    }
    val u = f * f * (3 - 2 * f)
    return at(i) + (at(i + 1) - at(i)) * u
}

private const val STEPS = 18

/**
 * One tongue of fire standing on the bottom of the canvas. [wide] and [tall] are shares of the canvas,
 * [lift] raises its foot. Its two edges are pushed about by noise that runs upwards with [t], more the
 * higher they are, so the foot stays put and the tip dances.
 */
private fun DrawScope.tongue(
    t: Float,
    seed: Int,
    wide: Float,
    tall: Float,
    lift: Float,
    colors: List<Color>,
) {
    val foot = size.height * (0.96f - lift)
    val height = size.height * tall * (1f + noise(t * 4.3f, seed + 20) * 0.09f)
    val half = size.width * wide
    val middle = size.width / 2
    val left = Array(STEPS + 1) { Offset.Zero }
    val right = Array(STEPS + 1) { Offset.Zero }
    for (i in 0..STEPS) {
        val up = i / STEPS.toFloat()
        // Round at the foot, widest about a quarter up, a point at the top.
        val round = sqrt((up / 0.26f).coerceAtMost(1f) * (2f - (up / 0.26f).coerceAtMost(1f)))
        val narrow = if (up > 0.26f) (1f - (up - 0.26f) / 0.74f).pow(1.25f) else 1f
        val body = half * (0.35f + 0.65f * round) * narrow * if (i == 0) 0.6f else 1f
        val lean = noise(up * 2.2f - t * 2.6f, seed) * half * 0.75f * up
        val y = foot - height * up
        val rippleLeft = noise(up * 5f - t * 5.2f, seed + 1) * half * 0.3f * up * (1f - up * 0.6f)
        val rippleRight = noise(up * 5f - t * 4.6f, seed + 2) * half * 0.3f * up * (1f - up * 0.6f)
        left[i] = Offset(middle + lean - body + rippleLeft, y)
        right[i] = Offset(middle + lean + body + rippleRight, y)
    }
    val tip = Offset((left[STEPS].x + right[STEPS].x) / 2, left[STEPS].y)
    val path =
        Path().apply {
            moveTo(left[0].x, left[0].y)
            for (i in 1 until STEPS) {
                quadraticTo(left[i].x, left[i].y, (left[i].x + left[i + 1].x) / 2, (left[i].y + left[i + 1].y) / 2)
            }
            lineTo(tip.x, tip.y)
            for (i in STEPS - 1 downTo 1) {
                quadraticTo(right[i].x, right[i].y, (right[i].x + right[i - 1].x) / 2, (right[i].y + right[i - 1].y) / 2)
            }
            lineTo(right[0].x, right[0].y)
            quadraticTo(middle, foot + size.height * 0.035f, left[0].x, left[0].y)
            close()
        }
    drawPath(path, Brush.verticalGradient(colors.asReversed(), startY = foot - height, endY = foot))
}
