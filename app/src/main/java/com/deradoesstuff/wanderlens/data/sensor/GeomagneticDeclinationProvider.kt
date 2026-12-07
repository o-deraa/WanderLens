package com.deradoesstuff.wanderlens.data.sensor

import android.hardware.GeomagneticField
import com.deradoesstuff.wanderlens.core.sensor.MagneticDeclinationProvider
import com.deradoesstuff.wanderlens.domain.model.GeoPoint

/**
 * Applies the World Magnetic Model through the framework's [GeomagneticField].
 *
 * Altitude is unknown to the app and is passed as sea level. The resulting declination error is
 * well below the compass's own accuracy for the altitudes a walking traveller occupies; it is
 * recorded as a limitation rather than guessed from a fix's accuracy.
 */
class GeomagneticDeclinationProvider : MagneticDeclinationProvider {

    override fun declinationDegrees(point: GeoPoint, timestampMillis: Long): Float =
        GeomagneticField(
            point.latitude.toFloat(),
            point.longitude.toFloat(),
            SEA_LEVEL_METERS,
            timestampMillis,
        ).declination

    private companion object {
        const val SEA_LEVEL_METERS = 0f
    }
}
