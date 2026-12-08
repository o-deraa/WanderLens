package com.deradoesstuff.wanderlens.domain.model

/**
 * In-memory itinerary draft.
 *
 * This is the reusable core P5.4–P5.6 will build on: it is a plain, immutable value with
 * pure operations, so it can be unit-tested without Android and later persisted or sent to
 * the backend for full itinerary generation.
 *
 * Invariants enforced by [add] / [move] / [remove]:
 * * no duplicate place ids,
 * * at most [MAX_WAYPOINTS] entries (the backend's routing ceiling, origin included).
 */
data class ItineraryDraft(
    val places: List<PlaceRecommendation> = emptyList(),
    /** When set, this position is the route origin and counts toward the waypoint limit. */
    val origin: GeoPoint? = null,
    val originLabel: String? = null,
    /** Per-place visit length in minutes, keyed by place id. Absent means "let the AI suggest". */
    val visitMinutes: Map<String, Int> = emptyMap(),
    /** ``HH:MM`` departure time. Absent means no clock times are shown. */
    val departureTime: String? = null,
    /** Optional time budget for the whole day, in minutes. Absent means "not stated". */
    val availableMinutes: Int? = null,
    val transport: TravelMode = TravelMode.WALK,
) {
    val size: Int get() = places.size
    val isEmpty: Boolean get() = places.isEmpty()

    /** Waypoints including the origin, which is what the routing API counts. */
    val waypointCount: Int get() = size + if (origin != null) 1 else 0

    /**
     * Stops allowed right now.
     *
     * The backend ceiling counts waypoints, so an origin consumes one slot. This is the
     * same rule the request contract enforces, which keeps the app's counter and the
     * backend limit describing the same thing.
     */
    val capacityForPlaces: Int get() = MAX_WAYPOINTS - if (origin != null) 1 else 0

    val canAddMore: Boolean get() = waypointCount < MAX_WAYPOINTS

    fun contains(placeId: String): Boolean = places.any { it.placeId == placeId }

    /**
     * Append a place.
     *
     * Returns the same instance when the place is already present or the draft is at its
     * waypoint ceiling, so callers can cheaply detect a no-op.
     */
    fun add(place: PlaceRecommendation): ItineraryDraft {
        if (contains(place.placeId)) return this
        if (!canAddMore) return this
        return copy(places = places + place)
    }

    fun remove(placeId: String): ItineraryDraft {
        if (!contains(placeId)) return this
        return copy(
            places = places.filterNot { it.placeId == placeId },
            // A removed stop must not leave a stale visit length behind.
            visitMinutes = visitMinutes - placeId,
        )
    }

    /** Move a place by [offset] positions, clamped to the valid range. */
    fun move(placeId: String, offset: Int): ItineraryDraft {
        val index = places.indexOfFirst { it.placeId == placeId }
        if (index < 0) return this
        val target = (index + offset).coerceIn(0, places.lastIndex)
        if (target == index) return this
        val reordered = places.toMutableList().apply { add(target, removeAt(index)) }
        return copy(places = reordered)
    }

    /** Order of the place ids, useful for assertions and for sending to the backend. */
    val placeIds: List<String> get() = places.map { it.placeId }

    fun withOrigin(point: GeoPoint, label: String? = null): ItineraryDraft =
        copy(origin = point, originLabel = label)

    fun clearOrigin(): ItineraryDraft = copy(origin = null, originLabel = null)

    fun withDepartureTime(value: String?): ItineraryDraft = copy(departureTime = value)

    /** Set or clear the time budget. An unstated budget stays null rather than becoming a guess. */
    fun withAvailableMinutes(minutes: Int?): ItineraryDraft =
        copy(availableMinutes = minutes?.coerceIn(MIN_AVAILABLE_MINUTES, MAX_AVAILABLE_MINUTES))

    fun withTransport(mode: TravelMode): ItineraryDraft = copy(transport = mode)

    /**
     * Set a visit length for one stop.
     *
     * Clamped to the backend's accepted range so an edit can never make the request
     * invalid. This is a schedule-only change: it needs no routing or AI call.
     */
    fun withVisitMinutes(placeId: String, minutes: Int): ItineraryDraft {
        if (!contains(placeId)) return this
        return copy(visitMinutes = visitMinutes + (placeId to minutes.coerceIn(MIN_VISIT, MAX_VISIT)))
    }

    fun visitMinutesFor(placeId: String): Int? = visitMinutes[placeId]

    /**
     * Replace the whole stop list.
     *
     * Used when a generated itinerary becomes the active trip: the plan and the editable
     * draft must describe the *same* ordered collection, otherwise the counter reads 0
     * while a nine-stop plan is on screen and a recalculation sends the wrong stops.
     *
     * Duplicates are dropped and the waypoint ceiling is enforced here too, so a plan
     * can never put the draft into a state the backend would reject. Visit lengths for
     * ids that survive are kept.
     */
    fun withPlaces(replacement: List<PlaceRecommendation>): ItineraryDraft {
        val seen = LinkedHashSet<String>()
        val kept = replacement
            .filter { it.placeId.isNotBlank() && seen.add(it.placeId) }
            .take(capacityForPlaces)
        val keptIds = kept.mapTo(HashSet()) { it.placeId }
        return copy(
            places = kept,
            visitMinutes = visitMinutes.filterKeys { it in keptIds },
        )
    }

    fun clear(): ItineraryDraft = copy(places = emptyList(), visitMinutes = emptyMap())

    companion object {
        /** Backend routing ceiling: 10 waypoints total, including the origin. */
        const val MAX_WAYPOINTS = 10

        /** Places allowed when no origin is set. */
        const val MAX_PLACES = MAX_WAYPOINTS

        /** Backend bounds for a single visit length. */
        const val MIN_VISIT = 5
        const val MAX_VISIT = 600

        /** Backend bounds for the optional time budget. */
        const val MIN_AVAILABLE_MINUTES = 15
        const val MAX_AVAILABLE_MINUTES = 1440
    }
}
