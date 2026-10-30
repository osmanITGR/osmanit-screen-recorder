package com.osmanit.screenrecorder.recording

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import kotlin.math.sqrt

/** Counts acceleration peaks; several strong peaks within a short window count as a deliberate shake. */
class ShakeCounter(
    private val thresholdG: Float = 2.7f,
    private val requiredPeaks: Int = 3,
    private val windowMs: Long = 1000,
    private val minPeakGapMs: Long = 120,
) {
    private var windowStartMs = 0L
    private var lastPeakMs = Long.MIN_VALUE / 2
    private var peaks = 0

    /** Returns true when this sample completes a shake. */
    fun onSample(gForce: Float, timeMs: Long): Boolean {
        if (gForce < thresholdG || timeMs - lastPeakMs < minPeakGapMs) return false
        lastPeakMs = timeMs
        if (peaks == 0 || timeMs - windowStartMs > windowMs) {
            windowStartMs = timeMs
            peaks = 0
        }
        peaks++
        if (peaks < requiredPeaks) return false
        peaks = 0
        return true
    }
}

class ShakeDetector(context: Context, private val onShake: () -> Unit) : SensorEventListener {

    private val sensorManager = context.getSystemService(SensorManager::class.java)
    private val counter = ShakeCounter()

    fun start() {
        val accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        sensorManager.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_UI)
    }

    fun stop() {
        sensorManager?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        val (x, y, z) = event.values
        val gForce = sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH
        if (counter.onSample(gForce, SystemClock.elapsedRealtime())) onShake()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
