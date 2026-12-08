package com.deradoesstuff.wanderlens.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Itinerary draft invariants.
 *
 * These are the rules P5.4–P5.6 will depend on, so they are pinned here rather than in the UI.
 */
class ItineraryDraftTest {

    private fun place(id: String, name: String = "Place $id") = PlaceRecommendation(
        placeId = id,
        name = name,
        point = GeoPoint(-7.25, 112.75),
    )

    @Test
    fun `starts empty`() {
        val draft = ItineraryDraft()
        assertTrue(draft.isEmpty)
        assertEquals(0, draft.size)
        assertEquals(0, draft.waypointCount)
        assertTrue(draft.canAddMore)
    }

    @Test
    fun `add appends in order`() {
        val draft = ItineraryDraft().add(place("a")).add(place("b")).add(place("c"))
        assertEquals(listOf("a", "b", "c"), draft.placeIds)
    }

    @Test
    fun `duplicate place ids are rejected`() {
        val once = ItineraryDraft().add(place("a"))
        val twice = once.add(place("a", name = "Different name, same id"))

        assertEquals(1, twice.size)
        assertEquals("Place a", twice.places.single().name)
        // A no-op returns the same instance so callers can detect it cheaply.
        assertSame(once, twice)
    }

    @Test
    fun `remove drops only the requested place`() {
        val draft = ItineraryDraft().add(place("a")).add(place("b"))
        assertEquals(listOf("b"), draft.remove("a").placeIds)
        // Removing something absent is a no-op.
        assertSame(draft, draft.remove("zzz"))
    }

    @Test
    fun `move reorders and clamps at the edges`() {
        val draft = ItineraryDraft().add(place("a")).add(place("b")).add(place("c"))

        assertEquals(listOf("b", "a", "c"), draft.move("a", 1).placeIds)
        assertEquals(listOf("a", "c", "b"), draft.move("b", 1).placeIds)
        // Already first: moving up is a no-op.
        assertSame(draft, draft.move("a", -1))
        // Already last: moving down is a no-op.
        assertSame(draft, draft.move("c", 1))
        // Unknown id is a no-op.
        assertSame(draft, draft.move("zzz", 1))
    }

    @Test
    fun `waypoint limit includes the origin`() {
        var draft = ItineraryDraft()
        repeat(ItineraryDraft.MAX_WAYPOINTS) { index ->
            draft = draft.add(place("p$index"))
        }
        assertEquals(ItineraryDraft.MAX_WAYPOINTS, draft.size)
        assertFalse(draft.canAddMore)

        // Adding beyond the ceiling is refused rather than silently resizing.
        val overflow = draft.add(place("extra"))
        assertSame(draft, overflow)
        assertEquals(ItineraryDraft.MAX_WAYPOINTS, overflow.size)
    }

    @Test
    fun `setting an origin consumes one waypoint slot`() {
        var draft = ItineraryDraft().withOrigin(GeoPoint(-7.25, 112.75), "Start")
        assertEquals(1, draft.waypointCount)
        assertEquals(0, draft.size)

        repeat(ItineraryDraft.MAX_WAYPOINTS - 1) { index ->
            draft = draft.add(place("p$index"))
        }
        assertEquals(ItineraryDraft.MAX_WAYPOINTS, draft.waypointCount)
        assertFalse(draft.canAddMore)

        // One more would exceed the routing ceiling, origin included.
        assertSame(draft, draft.add(place("nope")))
    }

    @Test
    fun `contains reports membership`() {
        val draft = ItineraryDraft().add(place("a"))
        assertTrue(draft.contains("a"))
        assertFalse(draft.contains("b"))
    }

    @Test
    fun `clear keeps the origin`() {
        val draft = ItineraryDraft()
            .withOrigin(GeoPoint(-7.25, 112.75), "Start")
            .add(place("a"))
            .clear()

        assertTrue(draft.isEmpty)
        assertEquals(1, draft.waypointCount)
    }
}
