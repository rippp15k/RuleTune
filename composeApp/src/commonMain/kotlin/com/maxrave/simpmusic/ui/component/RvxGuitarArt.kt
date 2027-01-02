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

/** The colours of one guitar: its top, from the sound hole outwards, and its fretboard. */
internal class GuitarSkin(
    val top: List<Color>,
    val neck: List<Color>,
    val inlay: Color,
)

internal val SKINS =
    listOf(
        // Steel string: sunburst spruce.
        GuitarSkin(listOf(Color(0xFFE7A74E), Color(0xFF9C4E17), Color(0xFF2E1006)), listOf(Color(0xFF4A2A1C), Color(0xFF33180F), Color(0xFF24100A)), Color(0xFFF3E4C6)),
        // Nylon string: pale cedar.
        GuitarSkin(listOf(Color(0xFFF2D29A), Color(0xFFC68C4C), Color(0xFF5E3416)), listOf(Color(0xFF6B3A22), Color(0xFF512817), Color(0xFF3A1B0E)), Color(0xFF6A3515)),
        // Electric: deep red lacquer.
        GuitarSkin(listOf(Color(0xFFE0304A), Color(0xFF7A0C22), Color(0xFF16040A)), listOf(Color(0xFF2B2626), Color(0xFF1B1718), Color(0xFF100D0E)), Color(0xFFE9E6EC)),
    )

/** The guitar seen from the front: top, rosette or pickups, fretboard. */
internal fun DrawScope.guitarBody(tone: Int) {
    val skin = SKINS[tone.coerceIn(0, 2)]
    val w = size.width
    val h = size.height
    drawRect(Brush.radialGradient(skin.top, Offset(w * HOLE, h / 2), w * 0.8f))

    val hole = Offset(w * HOLE, h / 2)
    val radius = h * 0.40f
    if (tone == 2) {
        // Two pickups instead of a hole.
        for (side in intArrayOf(-1, 1)) {
            val x = w * HOLE + side * w * 0.065f
            drawRoundRect(Color(0xFF0B090B), Offset(x - w * 0.028f, h * 0.08f), Size(w * 0.056f, h * 0.84f), CornerRadius(14.dp.toPx()))
            drawRoundRect(Color(0xFFBDB8C0), Offset(x - w * 0.028f, h * 0.08f), Size(w * 0.056f, h * 0.84f), CornerRadius(14.dp.toPx()), style = Stroke(2.dp.toPx()))
            for (s in 0..5) drawCircle(Color(0xFFE6E3EA), 5.dp.toPx(), Offset(x, stringY(h, s)))
        }
    } else {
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
            val ink = skin.inlay
            drawLine(ink, at(radius * 1.06f), at(radius * 1.14f, half), 1.dp.toPx())
            drawLine(ink, at(radius * 1.14f, half), at(radius * 1.22f), 1.dp.toPx())
            drawLine(ink, at(radius * 1.22f), at(radius * 1.14f, -half), 1.dp.toPx())
            drawLine(ink, at(radius * 1.14f, -half), at(radius * 1.06f), 1.dp.toPx())
            drawCircle(ink, 1.2.dp.toPx(), at(radius * 1.14f, half * 1.7f))
        }
    }

    // The fretboard, with its grain, frets and pearl dots.
    val top = stringY(h, 0) - h * 0.085f
    val tall = stringY(h, 5) - stringY(h, 0) + h * 0.17f
    val left = w * NECK
    drawRoundRect(
        Brush.verticalGradient(skin.neck, top, top + tall),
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

/** The bridge the strings are tied to. [flash] is 1 just after a pluck and falls to 0. */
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
