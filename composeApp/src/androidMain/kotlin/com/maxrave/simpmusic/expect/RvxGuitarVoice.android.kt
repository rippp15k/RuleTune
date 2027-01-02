package com.maxrave.simpmusic.expect

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicIntegerArray
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.atomic.AtomicReferenceArray
import kotlin.math.pow
import kotlin.math.tanh
import kotlin.random.Random

private const val RATE = 22_050
private const val BLOCK = 256

// One entry a guitar: how soft the pluck is, how much of the wave is kept each turn, how long it rings
// and how hard it is driven.
private val SOFT = floatArrayOf(0.5f, 0.75f, 0.35f, 0.4f, 0.45f, 0.3f)
private val HOLD = floatArrayOf(0.498f, 0.4968f, 0.4992f, 0.4994f, 0.4997f, 0.4998f)
private val SECONDS = floatArrayOf(1.6f, 1.6f, 2f, 2f, 2.4f, 2.2f)
private val DRIVE = floatArrayOf(0f, 0f, 0f, 2f, 5f, 9f)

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
    private val notes = ConcurrentHashMap<Int, ShortArray>()
    /** New notes are made here, off the screen's thread. */
    private val maker = Executors.newSingleThreadExecutor()
    private val asked = AtomicIntegerArray(6)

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
                val gain = volume * 1.2f / 32_768f
                for (i in 0 until BLOCK) block[i] = (tanh(sum[i] * gain) * 32_000f).toInt().toShort()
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
    private fun note(
        guitar: Int,
        midi: Int,
    ): ShortArray {
        return notes.getOrPut(guitar * 1_000 + midi) {
            val frequency = 440.0 * 2.0.pow((midi - 69) / 12.0)
            val line = FloatArray((RATE / frequency).toInt().coerceAtLeast(2))
            val random = Random(midi)
            val soft = SOFT[guitar]
            val hold = HOLD[guitar]
            val drive = DRIVE[guitar]
            var last = 0f
            for (i in line.indices) {
                last = last * soft + (random.nextFloat() * 2f - 1f) * (1f - soft)
                line[i] = last
            }
            var at = 0
            val length = (RATE * SECONDS[guitar]).toInt()
            ShortArray(length) { n ->
                val next = (at + 1) % line.size
                var value = line[at]
                line[at] = (value + line[next]) * hold
                at = next
                // The driven guitars are pushed into a soft ceiling, which is their growl.
                if (drive > 0f) value = tanh(value * drive) * 0.55f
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
        if (!running) return
        val guitar = tone.coerceIn(0, SOFT.lastIndex)
        val turn = asked.incrementAndGet(string)
        val ready = notes[guitar * 1_000 + midi]
        if (ready != null) {
            strings.set(string, Ringing(ready))
            return
        }
        maker.execute {
            val made = note(guitar, midi)
            // A later pluck of this string wins.
            if (asked.get(string) == turn) strings.set(string, Ringing(made))
        }
    }

    override fun release() {
        running = false
        maker.shutdown()
    }
}
