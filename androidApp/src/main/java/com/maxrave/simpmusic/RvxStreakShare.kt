package com.maxrave.simpmusic

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.FileProvider
import java.io.File

/** Draws the listening streak as a story-sized picture and hands it to the share sheet. */
object RvxStreakShare {
    fun share(
        context: Context,
        days: Int,
    ) {
        runCatching {
            val file = File(context.cacheDir, "rvx_streak.png")
            val picture = draw(days)
            file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
            picture.recycle()
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.FileProvider", file)
            val send =
                Intent(Intent.ACTION_SEND)
                    .setType("image/png")
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = ClipData.newRawUri("streak", uri)
            context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** The same stages as the flame in the app: orange, then purple, blue, green and black. */
    private fun colours(days: Int): Pair<IntArray, Int> =
        when {
            days >= 1000 -> intArrayOf(c("#4A4A55"), c("#17171C"), c("#000000")) to c("#FFFFFF")
            days >= 500 -> intArrayOf(c("#4BF08A"), c("#12B95A"), c("#067A3C")) to c("#C8FFB0")
            days >= 100 -> intArrayOf(c("#4CC3FF"), c("#1877F2"), c("#1B3FC4")) to c("#B8EEFF")
            days >= 30 -> intArrayOf(c("#D57BFF"), c("#9B3DF0"), c("#5E1BB8")) to c("#F6D5FF")
            else -> intArrayOf(c("#FFB321"), c("#FF6A13"), c("#E8341C")) to c("#FFE259")
        }

    private fun c(hex: String) = Color.parseColor(hex)

    /** A flame tongue inside the box [left]..[left]+[width], [top]..[top]+[height]. */
    private fun flame(
        left: Float,
        top: Float,
        width: Float,
        height: Float,
    ): Path {
        fun x(part: Float) = left + width * part

        fun y(part: Float) = top + height * part
        return Path().apply {
            moveTo(x(0.52f), y(0f))
            cubicTo(x(0.60f), y(0.20f), x(0.95f), y(0.34f), x(0.95f), y(0.66f))
            cubicTo(x(0.95f), y(0.87f), x(0.76f), y(1f), x(0.50f), y(1f))
            cubicTo(x(0.24f), y(1f), x(0.05f), y(0.86f), x(0.05f), y(0.64f))
            cubicTo(x(0.05f), y(0.45f), x(0.20f), y(0.36f), x(0.24f), y(0.24f))
            cubicTo(x(0.32f), y(0.32f), x(0.34f), y(0.40f), x(0.36f), y(0.46f))
            cubicTo(x(0.52f), y(0.34f), x(0.56f), y(0.18f), x(0.52f), y(0f))
            close()
        }
    }

    private fun draw(days: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(c("#0B0B0D"))
        val (outer, inner) = colours(days)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val glow = if (days >= 1000) c("#66FFFFFF") else (outer[1] and 0x00FFFFFF) or 0x66000000
        paint.shader = RadialGradient(540f, 700f, 620f, glow, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1080f, 1920f, paint)
        paint.shader = LinearGradient(0f, 340f, 0f, 1040f, outer, null, Shader.TileMode.CLAMP)
        canvas.drawPath(flame(270f, 340f, 540f, 700f), paint)
        paint.shader = LinearGradient(0f, 640f, 0f, 1020f, inner, outer[0], Shader.TileMode.CLAMP)
        canvas.drawPath(flame(395f, 640f, 290f, 380f), paint)
        paint.shader = null
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        paint.color = Color.WHITE
        paint.textSize = 280f
        canvas.drawText(days.toString(), 540f, 1370f, paint)
        paint.textSize = 72f
        canvas.drawText(if (tr("id", "en") == "id") "hari beruntun" else "day streak", 540f, 1480f, paint)
        paint.textSize = 48f
        paint.color = c("#FA2D48")
        canvas.drawText("RvxMusic", 540f, 1790f, paint)
        return bitmap
    }
}
