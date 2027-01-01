package com.maxrave.simpmusic.expect

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

@Composable
actual fun RvxGameWindow(onTurnedRight: () -> Unit) {
    val view = LocalView.current
    val context = LocalContext.current
    val turned by rememberUpdatedState(onTurnedRight)

    // The app's own window: bars hidden while the game is up, and put back when it closes.
    DisposableEffect(view) {
        var owner: Context? = view.context
        while (owner != null && owner !is Activity) owner = (owner as? ContextWrapper)?.baseContext
        val window = (owner as? Activity)?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            bars?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    DisposableEffect(context) {
        val sensors = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val listener =
            object : SensorEventListener {
                private var held = 0

                override fun onSensorChanged(event: SensorEvent) {
                    // Turned with the top to the right, gravity pulls along the negative x axis.
                    held = if (event.values[0] < -7f) held + 1 else 0
                    if (held == 4) turned()
                }

                override fun onAccuracyChanged(
                    sensor: Sensor?,
                    accuracy: Int,
                ) = Unit
            }
        sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { sensors.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI) }
        onDispose { sensors?.unregisterListener(listener) }
    }
}
