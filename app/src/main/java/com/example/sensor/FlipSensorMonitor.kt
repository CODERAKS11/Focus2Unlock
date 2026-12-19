package com.example.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.example.data.SensorReading
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

class FlipSensorMonitor(context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accelerometer: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val proximitySensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_PROXIMITY)

    private var filteredX = 0f
    private var filteredY = 0f
    private var filteredZ = 9.8f
    private var isNear = false
    private var listening = false

    private val _reading = MutableStateFlow(
        SensorReading(
            hasAccelerometer = accelerometer != null,
            hasProximity = proximitySensor != null,
            isActive = false
        )
    )
    val reading: StateFlow<SensorReading> = _reading.asStateFlow()

    fun start() {
        if (listening || sensorManager == null) return
        accelerometer?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
        proximitySensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
        listening = true
        _reading.value = _reading.value.copy(isActive = accelerometer != null)
    }

    fun stop() {
        if (!listening || sensorManager == null) return
        sensorManager.unregisterListener(this)
        listening = false
        _reading.value = _reading.value.copy(isActive = false)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        event ?: return
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                val alpha = 0.25f
                filteredX += alpha * (event.values[0] - filteredX)
                filteredY += alpha * (event.values[1] - filteredY)
                filteredZ += alpha * (event.values[2] - filteredZ)

                // Face-down hysteresis prevents flicker right on the threshold.
                val wasFaceDown = _reading.value.isFaceDown
                val flatEnough = abs(filteredX) < 4.2f && abs(filteredY) < 4.2f
                val isFaceDown = if (wasFaceDown) {
                    filteredZ < -6.2f && abs(filteredX) < 5.5f && abs(filteredY) < 5.5f
                } else {
                    filteredZ < -7.8f && flatEnough
                }

                _reading.value = SensorReading(
                    hasAccelerometer = true,
                    hasProximity = proximitySensor != null,
                    x = filteredX,
                    y = filteredY,
                    z = filteredZ,
                    isFaceDown = isFaceDown,
                    isNear = isNear,
                    isActive = true
                )
            }

            Sensor.TYPE_PROXIMITY -> {
                val maxRange = event.sensor.maximumRange.coerceAtLeast(1f)
                isNear = event.values[0] < minOf(maxRange, 4f)
                _reading.value = _reading.value.copy(isNear = isNear)
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
