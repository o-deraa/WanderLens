package com.deradoesstuff.wanderlens.feature.planner

import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.Itinerary
import com.deradoesstuff.wanderlens.domain.model.ItineraryDraft
import com.deradoesstuff.wanderlens.domain.model.ItineraryLeg
import com.deradoesstuff.wanderlens.domain.model.ItineraryStop
import com.deradoesstuff.wanderlens.domain.model.ItineraryTotals
import com.deradoesstuff.wanderlens.domain.model.PlaceRecommendation
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import com.deradoesstuff.wanderlens.domain.model.VerifiedAttributes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure trip logic: local scheduling, request building and timeline assembly.
 *
 * These tests are the reason a visit-length or departure-time edit costs no AI or routing
 * call: the schedule is recomputed here from the last known legs, and a missing leg is
 * reported as unknown instead of being guessed.
 */
class TripActionsTest {

    private fun place(id: String, name: String = "Place $id") = PlaceRecommendation(
        placeId = id,
        name = name,
        point = GeoPoint(-7.25, 112.75),
        verified = VerifiedAttributes(formattedAddress = "$name Street"),
    )

    private fun leg(from: String, to: String, seconds: Double, routed: Boolean = true) =
        ItineraryLeg(
            order = 1,
            fromPlaceId = from,
            toPlaceId = to,
            mode = TravelMode.WALK,
            distanceMeters = if (routed) 800.0 else null,
            durationSeconds = if (routed) seconds else null,
            isRouted = routed,
        )

    private fun itinerary(
        legs: List<ItineraryLeg> = listOf(leg("a", "b", 600.0)),
        originLeg: ItineraryLeg? = leg("origin", "a", 300.0),
        visits: List<Int> = listOf(30, 60),
        times: List<Pair<String?, String?>> = listOf("09:05" to "09:35", "09:45" to "10:45"),
    ) = Itinerary(
        title = "A day out",
        stops = listOf("a", "b").mapIndexed { index, id ->
            ItineraryStop(
                order = index + 1,
                placeId = id,
                name = "Place $id",
                point = GeoPoint(-7.25, 112.75),
                activity = if (index == 0) "coffee" else "museum",
                visitMinutes = visits[index],
                visitSource = "ai",
                arrivalTime = times[index].first,
                departureTime = times[index].second,
                formattedAddress = "Place $id Street",
            )
        },
        legs = legs,
        originLeg = originLeg,
        totals = ItineraryTotals(
            travelMinutes = 15,
            visitMinutes = visits.sum(),
            totalMinutes = 15 + visits.sum(),
            distanceMeters = 1000.0,
            stopCount = 2,
            legCount = legs.size,
        ),
    )

    // ------------------------------------------------------------- local preview
    @Test
    fun `preview schedules from real legs without a provider call`() {
        val draft = ItineraryDraft()
            .add(place("a"))
            .add(place("b"))
            .withOrigin(GeoPoint(-7.25, 112.75), "Start")
            .withDepartureTime("09:00")

        val preview = TripActions.preview(draft, itinerary())

        // 09:00 + 5 min origin hop = 09:05 arrival, + 30 min visit = 09:35 departure.
        assertEquals("09:05", preview.entries[0].arrivalTime)
        assertEquals("09:35", preview.entries[0].departureTime)
        // + 10 min walk = 09:45, + 60 min visit = 10:45.
        assertEquals("09:45", preview.entries[1].arrivalTime)
        assertEquals("10:45", preview.entries[1].departureTime)
        assertEquals(15, preview.travelMinutes)
        assertEquals(90, preview.visitMinutes)
        assertEquals(105, preview.totalMinutes)
        assertEquals(0, preview.unknownLegs)
        assertFalse(preview.isLowerBound)
    }

    @Test
    fun `preview without an origin starts at the first stop`() {
        val draft = ItineraryDraft().add(place("a")).add(place("b")).withDepartureTime("09:00")

        val preview = TripActions.preview(draft, itinerary())

        assertEquals("09:00", preview.entries[0].arrivalTime)
        assertEquals("09:30", preview.entries[0].departureTime)
        // The A → B leg is the only leg now, so it is applied to the second stop.
        assertEquals("09:40", preview.entries[1].arrivalTime)
        assertEquals(10, preview.travelMinutes)
        assertEquals(90, preview.visitMinutes)
        assertEquals(100, preview.totalMinutes)
        assertEquals(0, preview.unknownLegs)
    }

    @Test
    fun `an unknown origin hop makes the times unknown rather than guessed`() {
        val draft = ItineraryDraft()
            .add(place("a"))
            .add(place("b"))
            .withOrigin(GeoPoint(-7.25, 112.75), "Start")
            .withDepartureTime("09:00")

        val preview = TripActions.preview(draft, itinerary(originLeg = null))

        assertEquals(1, preview.unknownLegs)
        assertNull(preview.entries[0].arrivalTime)
        assertNull(preview.entries[1].arrivalTime)
        assertTrue(preview.isLowerBound)
    }

    @Test
    fun `preview uses the edited visit length immediately`() {
        val draft = ItineraryDraft()
            .add(place("a"))
            .add(place("b"))
            .withDepartureTime("09:00")
            .withVisitMinutes("a", 15)

        val preview = TripActions.preview(draft, itinerary())

        assertEquals(15, preview.entries[0].visitMinutes)
        assertEquals("09:15", preview.entries[0].departureTime)
        assertEquals(75, preview.visitMinutes)
    }

    @Test
    fun `a stated budget is only claimed as met when the maths supports it`() {
        val fits = ItineraryDraft()
            .add(place("a"))
            .add(place("b"))
            .withAvailableMinutes(240)
        val tooShort = fits.withAvailableMinutes(60)

        assertTrue(TripActions.preview(fits, itinerary()).fitsBudget)
        assertNull(TripActions.preview(fits, itinerary()).overBudgetMinutes)
        assertFalse(TripActions.preview(tooShort, itinerary()).fitsBudget)
        assertEquals(40, TripActions.preview(tooShort, itinerary()).overBudgetMinutes)
    }

    @Test
    fun `an unroutable trip never claims to fit`() {
        val draft = ItineraryDraft()
            .add(place("a"))
            .add(place("b"))
            .withAvailableMinutes(600)

        val preview = TripActions.preview(
            draft,
            itinerary(legs = listOf(leg("a", "b", 0.0, routed = false))),
        )

        assertFalse(preview.fitsBudget)
        assertNull(preview.overBudgetMinutes)
    }

    // -------------------------------------------------------------- request body
    @Test
    fun `destinations keep draft order and carry the previous plan`() {
        val draft = ItineraryDraft().add(place("b")).add(place("a")).withVisitMinutes("a", 20)

        val destinations = TripActions.destinationsFor(draft, itinerary())

        assertEquals(listOf("b", "a"), destinations.map { it.place.placeId })
        // The user's edit wins for "a"; the plan's own visit length is reused for "b".
        assertEquals(20, destinations[1].visitMinutes)
        assertEquals(60, destinations[0].visitMinutes)
        // Activities already shown are carried back, so a refresh does not drop them.
        assertEquals("museum", destinations[0].activity)
    }

    @Test
    fun `an empty draft reuses the itinerary stops instead of rediscovering`() {
        val destinations = TripActions.destinationsFor(ItineraryDraft(), itinerary())

        assertEquals(listOf("a", "b"), destinations.map { it.place.placeId })
        assertEquals("coffee", destinations[0].activity)
        assertEquals(30, destinations[0].visitMinutes)
        // Provider facts survive the round trip unchanged.
        assertEquals("Place a Street", destinations[0].place.verified.formattedAddress)
    }

    @Test
    fun `a blank prompt becomes a neutral instruction`() {
        assertEquals(TripActions.DEFAULT_PROMPT, TripActions.promptFor("   "))
        assertEquals("coffee and a museum", TripActions.promptFor(" coffee and a museum "))
    }

    @Test
    fun `removed stops are detectable`() {
        val draft = ItineraryDraft().add(place("a"))

        assertEquals(listOf("b"), TripActions.removedSinceGeneration(draft, itinerary()))
        assertEquals(emptyList<String>(), TripActions.removedSinceGeneration(draft, null))
    }

    // ------------------------------------------------------------------ timeline
    @Test
    fun `timeline separates travel from visiting`() {
        val rows = buildTripTimeline(itinerary(), TripActions.preview(ItineraryDraft(), null))

        assertEquals(2, rows.size)
        // The first stop still has travel into it: the origin hop, reported separately.
        assertEquals(5, rows[0].travelMinutes)
        assertEquals(10, rows[1].travelMinutes)
        assertEquals(60, rows[1].visitMinutes)
        assertEquals("10 min walking · 800 m", rows[1].travelLabel)
        assertTrue(rows[1].visitLabel.contains("visit"))
    }

    @Test
    fun `timeline reports an unroutable leg as unknown`() {
        val plan = itinerary(legs = listOf(leg("a", "b", 0.0, routed = false)))

        val rows = buildTripTimeline(plan, null)

        assertNull(rows[1].travelMinutes)
        assertFalse(rows[1].travelKnown)
        assertEquals("route unavailable", rows[1].travelLabel)
    }

    @Test
    fun `timeline prefers locally recomputed times`() {
        val draft = ItineraryDraft()
            .add(place("a"))
            .add(place("b"))
            .withDepartureTime("10:00")
            .withVisitMinutes("a", 20)
        val preview = TripActions.preview(draft, itinerary())

        val rows = buildTripTimeline(itinerary(), preview)

        assertEquals("10:00", rows[0].arrivalTime)
        assertEquals("10:20", rows[0].departureTime)
        assertEquals(20, rows[0].visitMinutes)
        assertNotNull(rows[0].arrivalTime)
        // The second stop's time shifts with the edit instead of showing the stale plan time.
        assertEquals("10:30", rows[1].arrivalTime)
    }
}
