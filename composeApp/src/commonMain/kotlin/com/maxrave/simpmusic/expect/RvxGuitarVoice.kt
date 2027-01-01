package com.maxrave.simpmusic.expect

/** Plays single plucked guitar notes for the guitar game. */
interface RvxGuitarVoice {
    /** Sounds [midi] on [string] (0..5), cutting off what that string was still playing. */
    fun pluck(
        string: Int,
        midi: Int,
    )

    fun release()
}

expect fun rvxGuitarVoice(): RvxGuitarVoice
