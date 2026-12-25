package com.lumencamera.app.core.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

data class LevelState(
    val rollDegrees: Float = 0f,
    val pitchDegrees: Float = 0f,
    val yawDeltaDegrees: Float = 0f,
    val isLevel: Boolean = true,
    val isFlat: Boolean = false
)

class OrientationSensorManager(context: Context) : SensorEventListener {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val gravitySensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
        ?: sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gyroSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

    private val _levelState = MutableStateFlow(LevelState())
    val levelState: StateFlow<LevelState> = _levelState.asStateFlow()

    private var smoothRoll = 0f
    private var smoothPitch = 0f
    private var accumulatedYawRad = 0f
    private var lastGyroTimestampNs = 0L
    private var trackingPanorama = false

    fun start() {
        gravitySensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
        gyroSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    fun stop() {
        sensorManager.unregisterListener(this)
        lastGyroTimestampNs = 0L
    }

    fun resetPanoramaYaw() {
        accumulatedYawRad = 0f
        lastGyroTimestampNs = 0L
        trackingPanorama = true
    }

    fun stopPanoramaYaw() {
        trackingPanorama = false
        accumulatedYawRad = 0f
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_GRAVITY, Sensor.TYPE_ACCELEROMETER -> {
                val x = event.values[0]
                val y = event.values[1]
                val z = event.values[2]
                val norm = sqrt(x * x + y * y + z * z)
                if (norm < 0.1f) return

                val isFlat = abs(z / norm) > 0.85f
                val rawRoll = Math.toDegrees(atan2(x.toDouble(), y.toDouble())).toFloat()
                val rawPitch = Math.toDegrees(atan2(z.toDouble(), sqrt((x * x + y * y).toDouble()))).toFloat()

                // Low-pass filter for silky smooth horizon indicator
                val alpha = 0.18f
                smoothRoll += alpha * (rawRoll - smoothRoll)
                smoothPitch += alpha * (rawPitch - smoothPitch)

                val angleMod90 = abs(((smoothRoll % 90f) + 90f) % 90f).let {
                    if (it > 45f) 90f - it else it
                }
                val isLevel = if (isFlat) {
                    abs(smoothPitch - 90f) < 2f || abs(smoothPitch + 90f) < 2f
                } else {
                    angleMod90 < 1.2f
                }

                _levelState.value = LevelState(
                    rollDegrees = smoothRoll,
                    pitchDegrees = smoothPitch,
                    yawDeltaDegrees = Math.toDegrees(accumulatedYawRad.toDouble()).toFloat(),
                    isLevel = isLevel,
                    isFlat = isFlat
                )
            }

            Sensor.TYPE_GYROSCOPE -> {
                if (trackingPanorama) {
                    if (lastGyroTimestampNs != 0L) {
                        val dt = (event.timestamp - lastGyroTimestampNs) * 1e-9f
                        // Y-axis rotation when phone held upright in portrait
                        accumulatedYawRad += event.values[1] * dt
                    }
                    lastGyroTimestampNs = event.timestamp
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
