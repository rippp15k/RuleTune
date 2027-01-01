package com.maxrave.simpmusic.ui.component

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** Where things sit, as parts of the width. */
internal const val STRIKE = 0.13f
private const val HOLE = 0.23f
private const val NECK = 0.47f

internal fun stringY(
    height: Float,
    string: Int,
) = height * (0.17f + string * 0.135f)

/** The guitar seen from the front: top, rosette, fretboard and bridge. */
internal fun DrawScope.guitarBody() {
    val w = size.width
    val h = size.height
    drawRect(Brush.radialGradient(listOf(Color(0xFF2A2030), Color(0xFF120D16), Color(0xFF08060A)), Offset(w * HOLE, h / 2), w * 0.75f))

    val hole = Offset(w * HOLE, h / 2)
    val radius = h * 0.40f
    drawCircle(Color(0xFF040305), radius, hole)
    // The rosette: two rings with an inlay of small diamonds and dots between them.
    drawCircle(Color(0xFF241B22), radius * 1.14f, hole, style = Stroke(radius * 0.22f))
    drawCircle(Color(0xFF9C9096), radius * 1.02f, hole, style = Stroke(1.5.dp.toPx()))
    drawCircle(Color(0xFF9C9096), radius * 1.26f, hole, style = Stroke(1.5.dp.toPx()))
    drawCircle(Color(0xFF6E646B), radius * 1.32f, hole, style = Stroke(1.dp.toPx()))
    val pieces = 56
    for (i in 0 until pieces) {
        val angle = i * 2f * PI.toFloat() / pieces

        fun at(
            r: Float,
            turn: Float = 0f,
        ) = Offset(hole.x + cos(angle + turn) * r, hole.y + sin(angle + turn) * r)
        val half = PI.toFloat() / pieces * 0.6f
        val ink = Color(0xFFB4A6AE)
        drawLine(ink, at(radius * 1.06f), at(radius * 1.14f, half), 1.dp.toPx())
        drawLine(ink, at(radius * 1.14f, half), at(radius * 1.22f), 1.dp.toPx())
        drawLine(ink, at(radius * 1.22f), at(radius * 1.14f, -half), 1.dp.toPx())
        drawLine(ink, at(radius * 1.14f, -half), at(radius * 1.06f), 1.dp.toPx())
        drawCircle(ink, 1.2.dp.toPx(), at(radius * 1.14f, half * 1.7f))
    }

    // The fretboard, with its grain, frets and pearl dots.
    val top = stringY(h, 0) - h * 0.085f
    val tall = stringY(h, 5) - stringY(h, 0) + h * 0.17f
    val left = w * NECK
    drawRoundRect(
        Brush.verticalGradient(listOf(Color(0xFF7A3D24), Color(0xFF5B2B1A), Color(0xFF43200F)), top, top + tall),
        Offset(left, top),
        Size(w - left + 20.dp.toPx(), tall),
        CornerRadius(14.dp.toPx()),
    )
    for (i in 0 until 26) {
        val y = top + tall * ((i * 0.618f) % 1f)
        drawLine(Color(0x30200A04), Offset(left + 6.dp.toPx(), y), Offset(w, y + sin(i * 2.3f) * 3.dp.toPx()), 1.dp.toPx())
    }
    var x = left + w * 0.055f
    var space = w * 0.078f
    for (fret in 0 until 7) {
        drawLine(Color(0x99000000), Offset(x + 2.dp.toPx(), top), Offset(x + 2.dp.toPx(), top + tall), 3.dp.toPx())
        drawLine(Color(0xFFC9C6CC), Offset(x, top), Offset(x, top + tall), 2.5.dp.toPx())
        drawCircle(Color(0xFFE9E6EC), 3.5.dp.toPx(), Offset(x, top))
        if (fret == 2 || fret == 4) drawCircle(Color(0x88EDE7DA), 5.dp.toPx(), Offset(x - space / 2, h * 0.505f))
        x += space
        space *= 0.95f
    }
}

/** The bright bar notes are plucked at. [flash] is 1 just after a hit and falls to 0. */
internal fun DrawScope.strikeBar(flash: Float) {
    val x = size.width * STRIKE
    val top = stringY(size.height, 0) - size.height * 0.1f
    val tall = stringY(size.height, 5) - stringY(size.height, 0) + size.height * 0.2f
    val wide = 16.dp.toPx()
    drawRoundRect(Color(0xFFBFC8FF).copy(alpha = 0.16f + 0.2f * flash), Offset(x - wide, top), Size(wide * 2, tall), CornerRadius(wide))
    drawRoundRect(Color(0xFFDDE3FF).copy(alpha = 0.55f + 0.45f * flash), Offset(x - wide / 2, top), Size(wide, tall), CornerRadius(wide / 2))
}

/** Six strings, bronze wound above and plain steel below, shaking where they were plucked. */
internal fun DrawScope.strings(
    now: Float,
    plucked: FloatArray,
    pulled: Array<Offset?>,
) {
    val w = size.width
    for (s in 0..5) {
        val y = stringY(size.height, s)
        val since = (now - plucked[s]).coerceAtLeast(0f)
        val swing = 6.dp.toPx() * exp(-since * 3.5f)
        val wound = s < 4
        val thick = (4.6f - s * 0.55f).dp.toPx()

        fun run(
            color: Color,
            lift: Float,
            width: Float,
        ) {
            val held = pulled[s]
            if (held != null) {
                // Pulled tight over the finger.
                val tip = Offset(held.x, y + held.y + lift)
                drawLine(color, Offset(0f, y + lift), tip, width, StrokeCap.Round)
                drawLine(color, tip, Offset(w, y + lift), width, StrokeCap.Round)
                return
            }
            if (swing < 0.4f) {
                drawLine(color, Offset(0f, y + lift), Offset(w, y + lift), width)
                return
            }
            var from = Offset(0f, y + lift)
            for (i in 1..36) {
                val x = w * i / 36f
                val to = Offset(x, y + lift + swing * sin(PI.toFloat() * i / 36f) * sin(since * 90f + i * 0.5f))
                drawLine(color, from, to, width, StrokeCap.Round)
                from = to
            }
        }
        // A shadow, the string, and the light along its top.
        run(Color(0x88000000), thick * 0.9f, thick)
        run(if (wound) Color(0xFFB87A3C) else Color(0xFF9DA3B5), 0f, thick)
        run(if (wound) Color(0xFFF6D29A) else Color(0xFFF1F4FF), -thick * 0.22f, thick * 0.3f)
    }
}

/** A glowing dot on a string. */
internal fun DrawScope.noteDot(
    at: Offset,
    color: Color,
    near: Boolean,
) {
    val r = size.height * 0.052f * if (near) 1.2f else 1f
    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.7f), Color.Transparent), at, r * 2.2f), r * 2.2f, at)
    drawCircle(color, r, at)
    drawCircle(Color.White, r * 0.55f, at)
}
