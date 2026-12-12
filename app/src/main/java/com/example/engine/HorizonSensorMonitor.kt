package com.example.engine

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.atan2
import kotlin.math.PI

/**
 * Monitors the device accelerometer to provide a smoothed horizon roll angle
 * for the camera's level indicator.
 */
class HorizonSensorMonitor(context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accelerometer: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var onRollChanged: ((Float) -> Unit)? = null
    private var smoothedRoll = 0f
    private var listening = false

    fun start(listener: (Float) -> Unit) {
        onRollChanged = listener
        if (listening || accelerometer == null) return
        listening = sensorManager?.registerListener(
            this,
            accelerometer,
            SensorManager.SENSOR_DELAY_UI
        ) == true
    }

    fun stop() {
        if (listening) {
            sensorManager?.unregisterListener(this)
            listening = false
        }
        onRollChanged = null
    }

    override fun onSensorChanged(event: SensorEvent?) {
        val values = event?.values ?: return
        if (values.size < 2) return
        val ax = values[0]
        val ay = values[1]
        val rawDeg = (atan2(ax.toDouble(), ay.toDouble()) * 180.0 / PI).toFloat()
        // Low-pass filter for smooth fluid horizon response
        smoothedRoll = smoothedRoll * 0.8f + rawDeg * 0.2f
        onRollChanged?.invoke(smoothedRoll)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
