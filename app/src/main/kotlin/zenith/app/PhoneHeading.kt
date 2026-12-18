package zenith.app

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.view.Surface
import android.view.WindowManager
import zenith.core.Compass
import zenith.core.LatLon

/**
 * Which way the phone looks, from its rotation sensor, for the beam around the dot on the map
 * (core [Compass]: the top of the phone flat in the hand, its back upright in a mount), turned to
 * true north. Runs only while the dot is shown on a visible map: the sensor costs a little battery.
 * A device without the sensor (some head units) has no beam, nothing else changes.
 */
class PhoneHeading(private val context: Context, private val onHeading: (Double) -> Unit) : SensorEventListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val sensor = runCatching { sensors?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) }.getOrNull()
    private val matrix = FloatArray(9)
    private val screen = FloatArray(9)
    private var declination = 0.0
    private var running = false

    fun start(at: LatLon?) {
        val s = sensor ?: return
        if (running) return
        declination = at?.let {
            runCatching { GeomagneticField(it.lat.toFloat(), it.lon.toFloat(), 0f, System.currentTimeMillis()).declination.toDouble() }.getOrNull()
        } ?: 0.0
        running = runCatching { sensors?.registerListener(this, s, SensorManager.SENSOR_DELAY_UI) == true }.getOrDefault(false)
    }

    fun stop() {
        if (!running) return
        running = false
        runCatching { sensors?.unregisterListener(this) }
    }

    override fun onSensorChanged(event: SensorEvent) {
        runCatching {
            // Some old phones send 5 values, which the conversion refuses.
            val values = if (event.values.size > 4) event.values.copyOf(4) else event.values
            SensorManager.getRotationMatrixFromVector(matrix, values)
            // Turned the screen's way (landscape): "the top of the phone" is the top of the picture.
            val m = when (rotation()) {
                Surface.ROTATION_90 -> screen.also { SensorManager.remapCoordinateSystem(matrix, SensorManager.AXIS_Y, SensorManager.AXIS_MINUS_X, it) }
                Surface.ROTATION_180 -> screen.also { SensorManager.remapCoordinateSystem(matrix, SensorManager.AXIS_MINUS_X, SensorManager.AXIS_MINUS_Y, it) }
                Surface.ROTATION_270 -> screen.also { SensorManager.remapCoordinateSystem(matrix, SensorManager.AXIS_MINUS_Y, SensorManager.AXIS_X, it) }
                else -> matrix
            }
            Compass.facing(DoubleArray(9) { m[it].toDouble() })?.let { onHeading(Compass.trueNorth(it, declination)) }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun rotation(): Int = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            context.display?.rotation
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(WindowManager::class.java)?.defaultDisplay?.rotation
        }
    }.getOrNull() ?: Surface.ROTATION_0
}
