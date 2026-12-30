package com.omnifile.app.design

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect

/** Where the light comes from, as a direction on the screen. Glass reads it while drawing, so a change repaints and never recomposes. */
val LocalLight = staticCompositionLocalOf<State<Offset>> { mutableStateOf(REST) }
private val REST = Offset(-.62f, -.78f)

/** Follows the phone's tilt while the app is on screen. Small tremors are ignored, so a phone held still costs nothing. */
@Composable fun rememberLight(on: Boolean): State<Offset> {
    val c = LocalContext.current; val at = remember { mutableStateOf(REST) }
    LifecycleResumeEffect(on) {
        val m = if (on) c.getSystemService(Context.SENSOR_SERVICE) as? SensorManager else null; val s = m?.getDefaultSensor(Sensor.TYPE_GRAVITY); var x = 0f; var z = 6f; var first = true
        val l = object : SensorEventListener { override fun onAccuracyChanged(s: Sensor?, a: Int) {}
            override fun onSensorChanged(e: SensorEvent) { if (first) { x = e.values[0]; z = e.values[2]; first = false } else { x += (e.values[0] - x) * .18f; z += (e.values[2] - z) * .18f }
                val v = Offset(REST.x + x / 9.81f * 1.1f, REST.y + (z / 9.81f - .6f) * .7f); val n = v / v.getDistance().coerceAtLeast(.2f); if ((n - at.value).getDistance() > .06f) at.value = n } }
        if (s != null) m.registerListener(l, s, SensorManager.SENSOR_DELAY_UI, 60_000) else at.value = REST
        onPauseOrDispose { m?.unregisterListener(l) }
    }
    return at
}
