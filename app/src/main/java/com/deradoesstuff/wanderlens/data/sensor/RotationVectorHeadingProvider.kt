package com.deradoesstuff.wanderlens.data.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.SystemClock
import android.view.Display
import android.view.Surface
import com.deradoesstuff.wanderlens.core.sensor.HeadingAccuracy
import com.deradoesstuff.wanderlens.core.sensor.HeadingAvailability
import com.deradoesstuff.wanderlens.core.sensor.HeadingProvider
import com.deradoesstuff.wanderlens.core.sensor.HeadingSource
import com.deradoesstuff.wanderlens.domain.model.Heading
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlin.math.abs

/**
 * Android [SensorManager] implementation of [HeadingProvider].
 *
 * Sensor choice, in order:
 * 1. `TYPE_ROTATION_VECTOR` — the platform's fused orientation sensor. On Android it is
 *    gyroscope-assisted: the sensor stack fuses accelerometer, magnetometer and gyroscope, so
 *    this path already satisfies "gyroscope-assisted where supported".
 * 2. `TYPE_ACCELEROMETER` + `TYPE_MAGNETIC_FIELD` — classic fallback when the fused sensor is
 *    absent.
 * 3. No magnetometer → [HeadingAvailability.UNAVAILABLE]. A gyroscope alone cannot determine
 *    absolute north, so it is deliberately not used to invent one.
 *
 * The display rotation is re-read on every event, so the heading is relative to the top of the
 * screen in portrait, landscape and reverse orientations. Readings are magnetic; declination is
 * applied by the ViewModel once a real position exists.
 */
class RotationVectorHeadingProvider(
    context: Context,
    private val displayRotation: () -> Int = { defaultDisplayRotation(context) },
) : HeadingProvider {

    private val appContext: Context = context.applicationContext
    private val sensorManager: SensorManager? =
        appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    private val rotationVector: Sensor? =
        sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val accelerometer: Sensor? =
        sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val magnetometer: Sensor? =
        sensorManager?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

    override fun availability(): HeadingAvailability = when {
        sensorManager == null -> HeadingAvailability.UNAVAILABLE
        rotationVector != null -> HeadingAvailability.AVAILABLE
        (accelerometer != null) && (magnetometer != null) -> HeadingAvailability.AVAILABLE
        else -> HeadingAvailability.UNAVAILABLE
    }

    override fun headings(): Flow<Heading> = callbackFlow {
        val manager = sensorManager ?: run {
            close()
            return@callbackFlow
        }
        val fused = rotationVector
        val gravitySensor = accelerometer
        val magneticSensor = magnetometer

        val canUseFused = fused != null
        val canUseFallback = (gravitySensor != null) && (magneticSensor != null)
        if (!canUseFused && !canUseFallback) {
            close()
            return@callbackFlow
        }

        val source = if (canUseFused) {
            HeadingSource.ROTATION_VECTOR
        } else {
            HeadingSource.ACCELEROMETER_MAGNETOMETER
        }

        val rotationMatrix = FloatArray(9)
        val remappedMatrix = FloatArray(9)
        val orientation = FloatArray(3)
        val gravity = FloatArray(3)
        val geomagnetic = FloatArray(3)

        var hasGravity = false
        var hasGeomagnetic = false
        var lastGravityAt = 0L
        var lastGeomagneticAt = 0L

        fun publish(matrix: FloatArray, accuracyCode: Int) {
            val screenRotation = displayRotation()
            val remapped = remapForDisplay(matrix, screenRotation, remappedMatrix)
            SensorManager.getOrientation(remapped, orientation)
            val degrees = Math.toDegrees(orientation[0].toDouble()).toFloat()
            trySend(
                Heading.of(
                    degreesFromNorth = degrees,
                    isTrueNorth = false,
                    source = source,
                    accuracy = accuracyFromSensorStatus(accuracyCode),
                ),
            )
        }

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                when (event.sensor.type) {
                    Sensor.TYPE_ROTATION_VECTOR -> {
                        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                        publish(rotationMatrix, event.accuracy)
                    }

                    Sensor.TYPE_ACCELEROMETER -> {
                        System.arraycopy(event.values, 0, gravity, 0, gravity.size)
                        hasGravity = true
                        lastGravityAt = SystemClock.elapsedRealtime()
                    }

                    Sensor.TYPE_MAGNETIC_FIELD -> {
                        System.arraycopy(event.values, 0, geomagnetic, 0, geomagnetic.size)
                        hasGeomagnetic = true
                        lastGeomagneticAt = SystemClock.elapsedRealtime()
                    }
                }

                // The fallback needs a recent accelerometer *and* magnetometer sample; pairing
                // two stale readings would produce a heading that never existed.
                if ((fused == null) && hasGravity && hasGeomagnetic) {
                    val paired = abs(lastGravityAt - lastGeomagneticAt) <= FALLBACK_PAIRING_WINDOW_MILLIS
                    if (paired && SensorManager.getRotationMatrix(rotationMatrix, null, gravity, geomagnetic)) {
                        publish(rotationMatrix, event.accuracy)
                    }
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        val registered = if (fused != null) {
            manager.registerListener(listener, fused, SensorManager.SENSOR_DELAY_UI)
        } else {
            // The guard above guarantees the fallback pair exists.
            val gravity = requireNotNull(gravitySensor)
            val magnetic = requireNotNull(magneticSensor)
            manager.registerListener(listener, gravity, SensorManager.SENSOR_DELAY_UI) &&
                manager.registerListener(listener, magnetic, SensorManager.SENSOR_DELAY_UI)
        }

        if (!registered) {
            close()
            return@callbackFlow
        }

        awaitClose { manager.unregisterListener(listener) }
    }

    private companion object {
        /**
         * Accelerometer and magnetometer samples this far apart are still considered a pair.
         * Both run at `SENSOR_DELAY_UI`, so normal spacing is tens of milliseconds.
         */
        const val FALLBACK_PAIRING_WINDOW_MILLIS = 1_000L

        fun accuracyFromSensorStatus(status: Int): HeadingAccuracy = when (status) {
            SensorManager.SENSOR_STATUS_ACCURACY_HIGH -> HeadingAccuracy.HIGH
            SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM -> HeadingAccuracy.MEDIUM
            SensorManager.SENSOR_STATUS_ACCURACY_LOW -> HeadingAccuracy.LOW
            SensorManager.SENSOR_STATUS_UNRELIABLE -> HeadingAccuracy.UNRELIABLE
            else -> HeadingAccuracy.UNKNOWN
        }

        /**
         * Rotates the device-to-world matrix so that "up" on screen is the reference direction.
         * Without this the compass is correct in portrait and wrong by 90/180/270° in landscape.
         */
        fun remapForDisplay(
            source: FloatArray,
            displayRotation: Int,
            destination: FloatArray,
        ): FloatArray {
            val remapped = when (displayRotation) {
                Surface.ROTATION_90 -> SensorManager.remapCoordinateSystem(
                    source,
                    SensorManager.AXIS_Y,
                    SensorManager.AXIS_MINUS_X,
                    destination,
                )

                Surface.ROTATION_180 -> SensorManager.remapCoordinateSystem(
                    source,
                    SensorManager.AXIS_MINUS_X,
                    SensorManager.AXIS_MINUS_Y,
                    destination,
                )

                Surface.ROTATION_270 -> SensorManager.remapCoordinateSystem(
                    source,
                    SensorManager.AXIS_MINUS_Y,
                    SensorManager.AXIS_X,
                    destination,
                )

                else -> SensorManager.remapCoordinateSystem(
                    source,
                    SensorManager.AXIS_X,
                    SensorManager.AXIS_Y,
                    destination,
                )
            }
            return if (remapped) destination else source
        }

        @Suppress("DEPRECATION")
        fun defaultDisplayRotation(context: Context): Int {
            val displayManager =
                context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
                    ?: return Surface.ROTATION_0
            val display: Display = displayManager.getDisplay(Display.DEFAULT_DISPLAY)
                ?: return Surface.ROTATION_0
            return display.rotation
        }
    }
}
