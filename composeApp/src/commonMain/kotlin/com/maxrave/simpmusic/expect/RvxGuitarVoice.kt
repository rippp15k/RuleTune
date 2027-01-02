package com.maxrave.simpmusic.expect

/** Plays single plucked guitar notes for the guitar game. */
interface RvxGuitarVoice {
    /** Which guitar sounds: 0 acoustic, 1 nylon, 2 clean, 3 crunch, 4 distortion, 5 metal. */
    var tone: Int

    /** 0 silent, 1 full. */
    var volume: Float

    /** Sounds [midi] on [string] (0..5), cutting off what that string was still playing. */
    fun pluck(
        string: Int,
        midi: Int,
    )

    fun release()
}

expect fun rvxGuitarVoice(): RvxGuitarVoice
