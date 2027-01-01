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

/** The colours of one stage of the flame, each layer from its tip to its foot, outer layer first. */
private class FlamePalette(
    val layers: List<List<Color>>,
    val glow: Color,
    val spark: Color,
)

private fun palette(
    vararg argb: Long,
    glow: Long,
    spark: Long,
) = FlamePalette(argb.map { Color(it) }.chunked(3), Color(glow), Color(spark))

private val OrangeFlame =
    palette(
        0xFFFF5A1F, 0xFFFF3D12, 0xFFD9151C,
        0xFFFF9B1A, 0xFFFF7A0F, 0xFFFF5A10,
        0xFFFFE45C, 0xFFFFC21F, 0xFFFF9A10,
        0xFFFFFFFF, 0xFFFFF6C4, 0xFFFFD84A,
        glow = 0x73FF6E14,
        spark = 0xFFFFC043,
    )

/** Waiting for today's song: banked down, with only its heart still glowing. */
private val EmberFlame =
    palette(
        0xFF6E2A22, 0xFF4A1C19, 0xFF341413,
        0xFF9A3B22, 0xFF6E2518, 0xFF4E1A14,
        0xFFFFB347, 0xFFE8601C, 0xFFA92D14,
        glow = 0x29FF5A1E,
        spark = 0xFFFF8243,
    )

/** 30 days purple, 100 blue, 500 green, 1000 black; orange before that. */
private fun flamePalette(days: Int): FlamePalette =
    when {
        days >= 1000 ->
            palette(
                0xFF4A4A55, 0xFF17171C, 0xFF000000,
                0xFF6A6A76, 0xFF2C2C35, 0xFF08080A,
                0xFFC9C9D6, 0xFF9A9AA8, 0xFF55555F,
                0xFFFFFFFF, 0xFFF0F0F6, 0xFFB9B9C8,
                glow = 0x66FFFFFF,
                spark = 0xFFE6E6F0,
            )
        days >= 500 ->
            palette(
                0xFF4BF08A, 0xFF12B95A, 0xFF067A3C,
                0xFF7DF58C, 0xFF2BD96B, 0xFF12B95A,
                0xFFD2FF8C, 0xFFA6F77B, 0xFF4BF08A,
                0xFFFFFFFF, 0xFFF2FFE8, 0xFFC4FF9A,
                glow = 0x662BE070,
                spark = 0xFF8CFFB0,
            )
        days >= 100 ->
            palette(
                0xFF4CC3FF, 0xFF1877F2, 0xFF1B3FC4,
                0xFF6FD6FF, 0xFF2E9BFF, 0xFF1877F2,
                0xFFB4F0FF, 0xFF8FE8FF, 0xFF4CC3FF,
                0xFFFFFFFF, 0xFFF0FDFF, 0xFFB4EEFF,
                glow = 0x662E9BFF,
                spark = 0xFF9BE4FF,
            )
        days >= 30 ->
            palette(
                0xFFD57BFF, 0xFF9B3DF0, 0xFF5E1BB8,
                0xFFE391FF, 0xFFB455F5, 0xFF8A2FE0,
                0xFFF6C4FF, 0xFFE3A6FF, 0xFFC873FF,
                0xFFFFFFFF, 0xFFFDF0FF, 0xFFEFC4FF,
                glow = 0x66A94BF5,
                spark = 0xFFE3A6FF,
            )
        else -> OrangeFlame
    }

/** Size of each layer against the whole flame, and how fast it moves, outer layer first. */
private val SIZES = floatArrayOf(1f, 0.74f, 0.50f, 0.27f)
private val PACES = floatArrayOf(1f, 1.2f, 1.45f, 1.7f)

/**
 * The streak flame: a large tongue with a smaller one on each side, in four layers whose tips sway on
 * their own, with embers rising. Until today is counted it burns low and dark. Its colour moves up a
 * stage as the streak of [days] grows.
 */
@Composable
fun RvxFlame(
    lit: Boolean,
    modifier: Modifier = Modifier,
    days: Int = 0,
) {
    val seconds = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) seconds.floatValue = withFrameNanos { (it - start) / 1_000_000_000f }
    }
    val palette = if (lit) flamePalette(days) else EmberFlame
    // Read only while drawing, so a frame repaints the canvas and recomposes nothing.
    Canvas(modifier) {
        val t = seconds.floatValue
        val centre = Offset(size.width / 2, size.height * 0.62f)
        val glow = size.width * (0.5f + noise(t * 5f, 3) * 0.02f)
        drawCircle(Brush.radialGradient(listOf(palette.glow, Color.Transparent), centre, glow), radius = glow, center = centre)

        val scale = if (lit) 1f else 0.86f
        val speed = if (lit) 1f else 0.45f
        palette.layers.forEachIndexed { i, colors ->
            // The low flame has no white heart.
            if (lit || i < 3) flameLayer(t * speed * PACES[i], 1 + i * 10, scale * SIZES[i], colors)
        }

        repeat(if (lit) 9 else 3) { i ->
            val life = (t * (0.45f + (i % 4) * 0.11f) + i * 0.618f) % 1f
            val x = size.width * (0.5f + ((i * 0.37f) % 0.5f - 0.25f) + noise(t * 2f + i * 5f, i + 11) * 0.12f * life)
            val y = size.height * (0.72f - life * 0.72f)
            drawCircle(palette.spark.copy(alpha = (1f - life) * 0.9f), size.width * 0.017f * (1.4f - life), Offset(x, y))
        }
    }
}

/** One layer, [scale] of the whole and standing on the same foot. */
private fun DrawScope.flameLayer(
    t: Float,
    seed: Int,
    scale: Float,
    colors: List<Color>,
) {
    val a = noise(t * 2.4f, seed)
    val b = noise(t * 2.9f, seed + 1)
    val c = noise(t * 3.3f, seed + 2)
    val d = noise(t * 1.9f, seed + 3)

    fun px(x: Float) = size.width * (0.5f + (x - 0.5f) * scale)

    fun py(y: Float) = size.height * (0.95f - (0.95f - y) * scale)
    // The three tips: the tall one and one each side.
    val mx = 0.56f + a * 0.075f
    val my = 0.05f + b * 0.05f
    val lx = 0.23f + c * 0.05f
    val ly = 0.31f + d * 0.06f
    val rx = 0.80f + b * 0.045f
    val ry = 0.30f + c * 0.06f
    val path =
        Path().apply {
            fun curve(
                x1: Float,
                y1: Float,
                x2: Float,
                y2: Float,
                x3: Float,
                y3: Float,
            ) = cubicTo(px(x1), py(y1), px(x2), py(y2), px(x3), py(y3))
            moveTo(px(0.5f), py(0.95f))
            curve(0.27f, 0.95f, 0.13f, 0.81f, 0.14f, 0.63f)
            curve(0.15f, 0.50f, lx + 0.01f, ly + 0.15f, lx, ly)
            curve(lx + 0.03f, ly + 0.09f, 0.30f, 0.46f + a * 0.02f, 0.36f, 0.47f)
            curve(0.33f + d * 0.03f, 0.30f, mx - 0.04f, my + 0.20f, mx, my)
            curve(mx + 0.01f + c * 0.03f, my + 0.16f, 0.74f + a * 0.03f, 0.24f, 0.71f, 0.43f)
            curve(0.75f, 0.43f, rx - 0.01f, ry + 0.07f, rx, ry)
            curve(rx + 0.03f, ry + 0.14f, 0.88f, 0.48f, 0.87f, 0.64f)
            curve(0.86f, 0.82f, 0.72f, 0.95f, 0.5f, 0.95f)
            close()
        }
    drawPath(path, Brush.verticalGradient(colors, startY = py(0f), endY = py(0.95f)))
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
