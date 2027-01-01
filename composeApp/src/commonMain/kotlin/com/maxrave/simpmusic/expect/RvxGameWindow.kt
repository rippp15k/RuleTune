package com.maxrave.simpmusic.expect

import androidx.compose.runtime.Composable

/**
 * Put inside the game's dialog: hides the system bars, keeps the screen awake, and reports the phone being
 * turned so its top points to the right. The sensor is read directly, so the rotation lock does not matter.
 */
@Composable
expect fun RvxGameWindow(onTurnedRight: () -> Unit)
