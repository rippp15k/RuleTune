package com.maxrave.simpmusic.expect

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.atomic.AtomicReferenceArray
import kotlin.math.pow
import kotlin.math.tanh
import kotlin.random.Random

private const val RATE = 22_050
private const val BLOCK = 256

actual fun rvxGuitarVoice(): RvxGuitarVoice = MixedGuitar()

/**
 * One audio stream stays open and the six strings are mixed into it on a thread of their own, so a pluck
 * costs the screen nothing however fast the strings are swept.
 */
private class MixedGuitar : RvxGuitarVoice {
    private class Ringing(
        val samples: ShortArray,
    ) {
        var at = 0
    }

    @Volatile
    override var tone = 0

    @Volatile
    override var volume = 1f

    @Volatile
    private var running = true
    private val strings = AtomicReferenceArray<Ringing>(6)
    private val notes = HashMap<Int, ShortArray>()

    private val mixer =
        Thread {
            val track = open() ?: return@Thread
            val block = ShortArray(BLOCK)
            val sum = FloatArray(BLOCK)
            track.play()
            while (running) {
                sum.fill(0f)
                for (s in 0..5) {
                    val ringing = strings.get(s) ?: continue
                    val count = minOf(BLOCK, ringing.samples.size - ringing.at)
                    for (i in 0 until count) sum[i] += ringing.samples[ringing.at + i]
                    ringing.at += count
                    if (ringing.at >= ringing.samples.size) strings.compareAndSet(s, ringing, null)
                }
                val gain = volume * 0.55f
                for (i in 0 until BLOCK) block[i] = (sum[i] * gain).toInt().coerceIn(-32_768, 32_767).toShort()
                // Blocks until there is room, which is what paces this thread.
                if (track.write(block, 0, BLOCK) < 0) break
            }
            runCatching { track.stop() }
            track.release()
        }.apply {
            priority = Thread.MAX_PRIORITY
            start()
        }

    private fun open(): AudioTrack? =
        runCatching {
            val smallest = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            AudioTrack
                .Builder()
                .setAudioAttributes(
                    AudioAttributes
                        .Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                ).setAudioFormat(
                    AudioFormat
                        .Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                ).setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .setBufferSizeInBytes(maxOf(smallest, BLOCK * 4))
                .build()
        }.getOrNull()

    /** A plucked string (Karplus-Strong): a burst of noise going round a delay the length of one wave. */
    private fun note(midi: Int): ShortArray {
        val guitar = tone
        return notes.getOrPut(guitar * 1_000 + midi) {
            val frequency = 440.0 * 2.0.pow((midi - 69) / 12.0)
            val line = FloatArray((RATE / frequency).toInt().coerceAtLeast(2))
            val random = Random(midi)
            // Nylon starts softer and dies sooner; electric rings on and is driven a little.
            val soft = if (guitar == 1) 0.75f else 0.5f
            val hold = if (guitar == 2) 0.4996f else if (guitar == 1) 0.4968f else 0.498f
            var last = 0f
            for (i in line.indices) {
                last = last * soft + (random.nextFloat() * 2f - 1f) * (1f - soft)
                line[i] = last
            }
            var at = 0
            val length = if (guitar == 2) RATE * 11 / 5 else RATE * 8 / 5
            ShortArray(length) { n ->
                val next = (at + 1) % line.size
                var value = line[at]
                line[at] = (value + line[next]) * hold
                at = next
                if (guitar == 2) value = tanh(value * 3.2f) * 0.6f
                // A very short rise, so a new note does not click.
                val fade = minOf(1f, (length - n) / (RATE * 0.2f), (n + 1) / 44f)
                (value * fade * 26_000f).toInt().coerceIn(-32_768, 32_767).toShort()
            }
        }
    }

    override fun pluck(
        string: Int,
        midi: Int,
    ) {
        strings.set(string, Ringing(note(midi)))
    }

    override fun release() {
        running = false
    }
}
