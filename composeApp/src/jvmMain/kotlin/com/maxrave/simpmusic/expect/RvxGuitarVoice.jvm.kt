package com.maxrave.simpmusic.expect

/** The guitar game is offered on phones running Android; elsewhere it is silent. */
actual fun rvxGuitarVoice(): RvxGuitarVoice =
    object : RvxGuitarVoice {
        override var tone = 0
        override var volume = 1f

        override fun pluck(
            string: Int,
            midi: Int,
        ) = Unit

        override fun release() = Unit
    }
