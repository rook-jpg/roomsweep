package com.rookjpg.roomsweep.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.sqrt

/**
 * Watches the magnetometer for a local magnetic anomaly.
 *
 * A camera module, its ribbon cable, or a nearby speaker and its magnet distort
 * the Earth's field close by. Walking the phone slowly over a wall and watching
 * for a jump of tens of microtesla is the same trick a cheap magnetic detector
 * uses.
 *
 * This is the noisiest of the three methods. Fridges, door frames, metal studs,
 * speakers and phone cases all set it off. Treat a spike as a place to look
 * closer with the lens scan, never as an answer on its own.
 */
class MagneticMonitor(
    context: Context,
    private val onReading: (magnitude: Float, delta: Float, baseline: Float) -> Unit
) : SensorEventListener {

    private val sensorManager: SensorManager? =
        context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    private val sensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

    private var baseline = 0f
    private var baselineSamples = 0
    private var smoothed = 0f

    val isAvailable: Boolean
        get() = sensor != null

    fun start(): Boolean {
        val target = sensor ?: return false
        baseline = 0f
        baselineSamples = 0
        smoothed = 0f
        return sensorManager?.registerListener(this, target, SensorManager.SENSOR_DELAY_UI) == true
    }

    fun stop() {
        sensorManager?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.values.size < 3) return
        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        val magnitude = sqrt(x * x + y * y + z * z)

        smoothed = if (smoothed == 0f) magnitude else smoothed * 0.8f + magnitude * 0.2f

        // The first couple of seconds establish the ambient field for this room.
        if (baselineSamples < 40) {
            baseline = (baseline * baselineSamples + smoothed) / (baselineSamples + 1)
            baselineSamples++
        }

        onReading(smoothed, smoothed - baseline, baseline)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // Nothing to do: a rough magnetometer is still useful here.
    }
}
