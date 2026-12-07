package com.deradoesstuff.wanderlens.core.location

import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.UserLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationPolicyTest {

    private val now = 1_700_000_000_000L

    private fun fix(
        ageMillis: Long = 0L,
        accuracyMeters: Float = 10f,
        bearing: Float? = null,
        speed: Float? = null,
    ) = UserLocation(
        point = GeoPoint(-7.2575, 112.7521),
        accuracyMeters = accuracyMeters,
        timestampMillis = now - ageMillis,
        bearingDegrees = bearing,
        speedMetersPerSecond = speed,
    )

    @Test
    fun ageNeverGoesNegativeWhenTheClockJumpsBackwards() {
        assertEquals(0L, LocationPolicy.ageMillis(fix(ageMillis = -5_000L), now))
    }

    @Test
    fun stalenessUsesTheDocumentedThreshold() {
        assertFalse(LocationPolicy.isStale(fix(ageMillis = LocationPolicy.STALE_AFTER_MILLIS), now))
        assertTrue(LocationPolicy.isStale(fix(ageMillis = LocationPolicy.STALE_AFTER_MILLIS + 1), now))
    }

    @Test
    fun centeringNeedsAFreshAndAccurateFix() {
        assertTrue(LocationPolicy.isSuitableForCentering(fix(), now))
        assertFalse(
            "A coarse fix must not move the camera",
            LocationPolicy.isSuitableForCentering(
                fix(accuracyMeters = LocationPolicy.SUITABLE_ACCURACY_METERS + 1f),
                now,
            ),
        )
        assertFalse(
            "A stale fix must not move the camera",
            LocationPolicy.isSuitableForCentering(fix(ageMillis = LocationPolicy.STALE_AFTER_MILLIS + 1), now),
        )
    }

    @Test
    fun accuracyExactlyAtTheThresholdIsStillSuitable() {
        assertTrue(
            LocationPolicy.isSuitableForCentering(
                fix(accuracyMeters = LocationPolicy.SUITABLE_ACCURACY_METERS),
                now,
            ),
        )
    }

    @Test
    fun optionalBearingAndSpeedAreCarriedButNotRequired() {
        val moving = fix(bearing = 42f, speed = 1.4f)
        assertTrue(moving.hasBearing)
        assertTrue(moving.hasSpeed)
        assertEquals(42f, moving.bearingDegrees!!, 0f)

        val still = fix()
        assertFalse(still.hasBearing)
        assertFalse(still.hasSpeed)
    }

    @Test
    fun negativeAccuracyIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            UserLocation(GeoPoint(0.0, 0.0), accuracyMeters = -1f, timestampMillis = now)
        }
    }

    @Test
    fun unknownAccuracyIsConservativeEnoughToBlockAutoCentering() {
        assertTrue(
            UserLocation.UNKNOWN_ACCURACY_METERS > LocationPolicy.SUITABLE_ACCURACY_METERS,
        )
    }
}
