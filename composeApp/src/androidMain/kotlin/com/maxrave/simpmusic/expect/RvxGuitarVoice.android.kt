package com.maxrave.simpmusic.expect

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.pow
import kotlin.random.Random

private const val RATE = 22_050

actual fun rvxGuitarVoice(): RvxGuitarVoice =
    object : RvxGuitarVoice {
        private val notes = HashMap<Int, ShortArray>()
        private val tracks = arrayOfNulls<AudioTrack>(6)

        /** A plucked string (Karplus-Strong): a burst of noise going round a delay the length of one wave. */
        private fun note(midi: Int): ShortArray =
            notes.getOrPut(midi) {
                val frequency = 440.0 * 2.0.pow((midi - 69) / 12.0)
                val line = FloatArray((RATE / frequency).toInt().coerceAtLeast(2))
                val random = Random(midi)
                var last = 0f
                for (i in line.indices) {
                    // Slightly softened noise, like a finger rather than a needle.
                    last = (last + (random.nextFloat() * 2f - 1f)) * 0.5f
                    line[i] = last
                }
                var at = 0
                val length = RATE * 8 / 5
                ShortArray(length) { n ->
                    val next = (at + 1) % line.size
                    val value = line[at]
                    line[at] = (value + line[next]) * 0.498f
                    at = next
                    val fade = ((length - n) / (RATE * 0.2f)).coerceAtMost(1f)
                    (value * fade * 26_000f).toInt().coerceIn(-32_768, 32_767).toShort()
                }
            }

        override fun pluck(
            string: Int,
            midi: Int,
        ) {
            val data = note(midi)
            tracks[string]?.release()
            tracks[string] =
                runCatching {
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
                        ).setTransferMode(AudioTrack.MODE_STATIC)
                        .setBufferSizeInBytes(data.size * 2)
                        .build()
                        .apply {
                            write(data, 0, data.size)
                            play()
                        }
                }.getOrNull()
        }

        override fun release() {
            for (i in tracks.indices) {
                tracks[i]?.release()
                tracks[i] = null
            }
        }
    }
