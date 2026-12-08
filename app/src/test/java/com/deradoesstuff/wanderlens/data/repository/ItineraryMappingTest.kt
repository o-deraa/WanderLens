package com.deradoesstuff.wanderlens.data.repository

import com.deradoesstuff.wanderlens.data.api.dto.GeoPointDto
import com.deradoesstuff.wanderlens.data.api.dto.ItineraryLegDto
import com.deradoesstuff.wanderlens.data.api.dto.ItineraryResponseDto
import com.deradoesstuff.wanderlens.data.api.dto.ItineraryStopDto
import com.deradoesstuff.wanderlens.data.api.dto.ItineraryTotalsDto
import com.deradoesstuff.wanderlens.data.api.dto.ScheduleConflictDto
import com.deradoesstuff.wanderlens.domain.model.AiGrounding
import com.deradoesstuff.wanderlens.domain.model.ItineraryStatus
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Itinerary wire-to-domain mapping.
 *
 * The rules that matter: a missing duration stays null (never zero), provider geometry keeps
 * its segments, and the origin hop is not confused with a stop-to-stop leg.
 */
class ItineraryMappingTest {

    private fun stop(order: Int, id: String) = ItineraryStopDto(
        order = order,
        placeId = id,
        name = "Place $id",
        point = GeoPointDto(-7.25, 112.75),
        visitMinutes = 30,
        arrivalTime = "09:05",
        departureTime = "09:35",
        openingHours = "Mo-Su 08:00-20:00",
        formattedAddress = "Place $id Street",
    )

    private fun response(
        legs: List<ItineraryLegDto> = listOf(
            ItineraryLegDto(
                order = 1,
                fromPlaceId = "a",
                toPlaceId = "b",
                mode = "walk",
                distanceMeters = 800.0,
                durationSeconds = 600.0,
            ),
        ),
        originLeg: ItineraryLegDto? = null,
        status: String = "ok",
        geometry: List<List<GeoPointDto>> = listOf(
            listOf(GeoPointDto(-7.25, 112.75), GeoPointDto(-7.26, 112.76)),
        ),
    ) = ItineraryResponseDto(
        title = "A day out",
        summary = "Two stops",
        stops = listOf(stop(1, "a"), stop(2, "b")),
        legs = legs,
        originLeg = originLeg,
        totals = ItineraryTotalsDto(
            travelMinutes = 10,
            visitMinutes = 60,
            totalMinutes = 70,
            distanceMeters = 800.0,
            stopCount = 2,
            legCount = legs.size,
        ),
        status = status,
        geometry = geometry,
        grounding = "verified",
        conflicts = listOf(ScheduleConflictDto(kind = "time", message = "needs 70 min")),
        assumptions = listOf("transport=walk (default)"),
    )

    @Test
    fun `stops and legs map without inventing values`() {
        val itinerary = mapItinerary(response())

        assertEquals("A day out", itinerary.title)
        assertEquals(listOf("a", "b"), itinerary.stops.map { it.placeId })
        assertEquals("09:05", itinerary.stops[0].arrivalTime)
        assertEquals("Mo-Su 08:00-20:00", itinerary.stops[0].openingHours)
        assertEquals(TravelMode.WALK, itinerary.legs.single().mode)
        assertEquals(600.0, itinerary.legs.single().durationSeconds!!, 0.001)
        assertEquals(ItineraryStatus.OK, itinerary.status)
        assertEquals(AiGrounding.VERIFIED, itinerary.grounding)
    }

    @Test
    fun `an unrouted leg keeps null duration instead of zero`() {
        val itinerary = mapItinerary(
            response(
                legs = listOf(
                    ItineraryLegDto(
                        order = 1,
                        fromPlaceId = "a",
                        toPlaceId = "b",
                        status = "unavailable",
                        distanceMeters = null,
                        durationSeconds = null,
                    ),
                ),
                status = "unroutable",
            ),
        )

        val leg = itinerary.legs.single()
        assertNull(leg.durationSeconds)
        assertNull(leg.distanceMeters)
        assertFalse(leg.isRouted)
        assertEquals(ItineraryStatus.UNROUTABLE, itinerary.status)
    }

    @Test
    fun `provider geometry keeps its segments`() {
        val itinerary = mapItinerary(
            response(
                geometry = listOf(
                    listOf(GeoPointDto(-7.25, 112.75), GeoPointDto(-7.26, 112.76)),
                    listOf(GeoPointDto(-7.27, 112.77)),
                ),
            ),
        )

        assertEquals(2, itinerary.geometry.size)
        assertEquals(2, itinerary.geometry[0].size)
        assertEquals(1, itinerary.geometry[1].size)
    }

    @Test
    fun `the origin hop is mapped separately from stop legs`() {
        val itinerary = mapItinerary(
            response(
                originLeg = ItineraryLegDto(
                    order = 1,
                    fromPlaceId = "origin",
                    toPlaceId = "a",
                    mode = "walk",
                    distanceMeters = 400.0,
                    durationSeconds = 300.0,
                ),
            ),
        )

        assertEquals("origin", itinerary.originLeg?.fromPlaceId)
        assertEquals(300.0, itinerary.originLeg!!.durationSeconds!!, 0.001)
        // The stop-to-stop list is untouched.
        assertEquals(1, itinerary.legs.size)
    }

    @Test
    fun `conflicts and assumptions survive the mapping`() {
        val itinerary = mapItinerary(response())

        assertEquals("time", itinerary.conflicts.single().kind)
        assertTrue(itinerary.assumptions.single().contains("transport"))
    }

    @Test
    fun `an overlay carries only what the map can draw`() {
        val overlay = mapItinerary(response()).toOverlay()

        assertEquals(2, overlay.stops.size)
        assertEquals(1, overlay.segments.size)
        assertEquals(800.0, overlay.distanceMeters, 0.001)
        assertEquals("800 m", overlay.distanceLabel)
        assertFalse(overlay.isLowerBound)
        // The camera fits the routed geometry, not the stop markers.
        assertEquals(2, overlay.allPoints.size)
    }
}
