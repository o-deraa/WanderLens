package com.deradoesstuff.wanderlens.feature.planner

import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.Itinerary
import com.deradoesstuff.wanderlens.domain.model.ItineraryLeg
import com.deradoesstuff.wanderlens.domain.model.ItineraryStatus
import com.deradoesstuff.wanderlens.domain.model.ItineraryStop
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Timeline and map markers share one numbering rule: the provider's `order`, never the list
 * index. These tests pin that, because the route card and the timeline must agree.
 */
class TripTimelineNumberingTest {

    private fun stop(order: Int, name: String, id: String = "p$order") = ItineraryStop(
        order = order,
        placeId = id,
        name = name,
        point = GeoPoint(0.0, 0.0),
        activity = "visit",
        visitMinutes = 30,
    )

    private fun itinerary(stops: List<ItineraryStop>, legs: List<ItineraryLeg> = emptyList()) =
        Itinerary(
            title = "t",
            summary = "",
            status = ItineraryStatus.OK,
            stops = stops,
            legs = legs,
            originLeg = null,
        )

    @Test
    fun `rows keep the itinerary order, not the list index`() {
        // Deliberately not sorted: a timeline that renumbered would disagree with the map.
        val plan = itinerary(listOf(stop(3, "C"), stop(1, "A"), stop(2, "B")))
        val rows = buildTripTimeline(plan, preview = null)

        assertEquals(listOf(3, 1, 2), rows.map { it.order })
    }

    @Test
    fun `every stop gets exactly one row`() {
        val plan = itinerary(listOf(stop(1, "A"), stop(2, "B"), stop(3, "C")))
        assertEquals(3, buildTripTimeline(plan, null).size)
    }

    @Test
    fun `a leg duration is reported in minutes`() {
        val plan = itinerary(
            stops = listOf(stop(1, "A"), stop(2, "B")),
            legs = listOf(
                ItineraryLeg(
                    order = 1,
                    fromPlaceId = "p1",
                    toPlaceId = "p2",
                    mode = TravelMode.WALK,
                    distanceMeters = 1100.0,
                    durationSeconds = 900.0,
                    isRouted = true,
                ),
            ),
        )
        val second = buildTripTimeline(plan, null).first { it.placeId == "p2" }
        assertEquals(15, second.travelMinutes)
        assertTrue(second.travelKnown)
        // Distance is formatted by the shared helper, never divided across legs.
        assertTrue(second.travelLabel.contains("1.1 km"))
    }

    @Test
    fun `an unrouted leg stays unknown rather than becoming zero`() {
        val plan = itinerary(
            stops = listOf(stop(1, "A"), stop(2, "B")),
            legs = listOf(
                ItineraryLeg(
                    order = 1,
                    fromPlaceId = "p1",
                    toPlaceId = "p2",
                    mode = TravelMode.WALK,
                    distanceMeters = null,
                    durationSeconds = null,
                    isRouted = false,
                ),
            ),
        )
        val second = buildTripTimeline(plan, null).first { it.placeId == "p2" }
        assertEquals(null, second.travelMinutes)
        assertTrue(second.travelLabel.contains("unavailable"))
    }
}
