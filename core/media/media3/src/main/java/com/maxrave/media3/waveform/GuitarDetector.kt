package com.maxrave.media3.waveform

import android.content.Context
import com.maxrave.logger.Logger
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Says on which beats a guitar is heard, with Google's YAMNet sound classifier (Apache 2.0) run on the
 * phone. It listens to about a second at a time, so it tells which parts have a guitar, not which single
 * strum is one. A guitar buried under a loud mix can be missed.
 */
internal object GuitarDetector {
    const val RATE = 16_000
    private const val WINDOW = 15_600
    private const val HOP = 8_000
    private const val CLASSES = 521

    // AudioSet: plucked string, guitar, electric, acoustic, steel, tapping, strum. Bass guitar is left out.
    private val GUITAR = intArrayOf(134, 135, 136, 138, 139, 140, 141)

    /** One flag per beat. Null when the model cannot be run; then every beat is taken as guitar. */
    fun listen(
        context: Context,
        pcm: ShortArray,
        beats: List<Long>,
    ): BooleanArray? =
        runCatching {
            val bytes = context.assets.open("yamnet.tflite").use { it.readBytes() }
            val model = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
            model.put(bytes).rewind()
            val input = ByteBuffer.allocateDirect(WINDOW * 4).order(ByteOrder.nativeOrder())
            val output = ByteBuffer.allocateDirect(CLASSES * 4).order(ByteOrder.nativeOrder())
            val windows = maxOf(1, (pcm.size - WINDOW) / HOP + 1)
            val scores = FloatArray(windows)
            val interpreter = Interpreter(model, Interpreter.Options().setNumThreads(2))
            try {
                for (w in 0 until windows) {
                    input.rewind()
                    for (i in 0 until WINDOW) input.putFloat(pcm.getOrElse(w * HOP + i) { 0 } / 32768f)
                    input.rewind()
                    output.rewind()
                    interpreter.run(input, output)
                    var best = 0f
                    for (label in GUITAR) best = maxOf(best, output.getFloat(label * 4))
                    scores[w] = best
                }
            } finally {
                interpreter.close()
            }
            BooleanArray(beats.size) { b ->
                // The windows centred within a second and a half of the beat.
                val centre = ((beats[b] * RATE / 1_000 - WINDOW / 2) / HOP).toInt()
                val from = (centre - 3).coerceIn(0, windows - 1)
                val to = (centre + 3).coerceIn(0, windows - 1)
                var sum = 0f
                var peak = 0f
                for (w in from..to) {
                    sum += scores[w]
                    peak = maxOf(peak, scores[w])
                }
                sum / (to - from + 1) >= 0.005f || peak >= 0.02f
            }
        }.onFailure { Logger.w("GuitarDetector", "Not run: ${it.message}") }.getOrNull()
}
