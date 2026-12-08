package com.deradoesstuff.wanderlens.feature.planner

import com.deradoesstuff.wanderlens.domain.model.AiError
import com.deradoesstuff.wanderlens.domain.model.AiResult
import com.deradoesstuff.wanderlens.domain.model.Itinerary
import com.deradoesstuff.wanderlens.domain.model.ItineraryDestination
import com.deradoesstuff.wanderlens.domain.model.ItineraryDraft
import com.deradoesstuff.wanderlens.domain.model.PlaceRecommendation
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import com.deradoesstuff.wanderlens.domain.model.VerifiedAttributes

/**
 * Trip editing and generation (P5.4–P5.6).
 *
 * Three rules drive the invalidation logic:
 *
 * 1. **Edits that change geography or timing make the route stale.** Adding, removing,
 *    reordering, changing the origin or the travel mode all invalidate leg durations and
 *    route-dependent totals immediately.
 * 2. **Visit-length and departure-time edits are schedule-only.** They recompute locally
 *    and never invalidate the route, so they cost no AI or routing call.
 * 3. **Nothing is invented locally.** A missing leg stays unknown and the preview says the
 *    totals are a lower bound.
 */
object TripActions {

    /** Neutral instruction used when the user gave stops but no wording. Contains no facts. */
    const val DEFAULT_PROMPT = "Plan a single day visiting the destinations I chose."

    /** The prompt actually sent: the user's words, or the neutral instruction. */
    fun promptFor(prompt: String): String = prompt.trim().ifEmpty { DEFAULT_PROMPT }

    /**
     * The draft that matches a generated plan.
     *
     * Generation used to leave the draft untouched, which is why the counter read 0 while a
     * nine-stop plan was on screen and why a later recalculation sent only the two places
     * the user had added by hand. The draft and the plan must be one ordered collection.
     *
     * Visit lengths are **not** copied into the draft: that map holds the user's own
     * overrides, and writing an AI suggestion there would relabel it as a user choice.
     * The preview falls back to the plan's own durations already.
     */
    fun draftFrom(itinerary: Itinerary, current: ItineraryDraft): ItineraryDraft {
        if (itinerary.stops.isEmpty()) return current
        val places = itinerary.stops
            .sortedBy { it.order }
            .map { stop ->
                PlaceRecommendation(
                    placeId = stop.placeId,
                    name = stop.name,
                    point = stop.point,
                    // Facts the plan already carried through from the provider.
                    verified = VerifiedAttributes(
                        formattedAddress = stop.formattedAddress,
                        openingHours = stop.openingHours,
                    ),
                )
            }
        return current.withPlaces(places)
    }

    /** Actionable reason a stop could not be added. */
    fun capacityMessage(draft: ItineraryDraft, placeId: String, name: String): String = when {
        draft.contains(placeId) -> "$name is already in your trip."
        draft.origin != null ->
            "Your trip already has ${draft.size} of ${draft.capacityForPlaces} stops with a " +
                "start point. Remove a stop or clear the start point to add another."
        else ->
            "Your trip already has ${ItineraryDraft.MAX_WAYPOINTS} stops, the maximum for one " +
                "route. Remove one to add another."
    }

    /**
     * Destinations for a request, in draft order.
     *
     * Visit lengths and activities are taken from the user's edits first, then from the plan
     * already on screen. That is what lets a route recalculation keep the existing schedule
     * without asking the model again.
     */
    fun destinationsFor(
        draft: ItineraryDraft,
        itinerary: Itinerary?,
    ): List<ItineraryDestination> {
        if (draft.places.isNotEmpty()) {
            return draft.places.map { place ->
                val previous = itinerary?.stops?.firstOrNull { it.placeId == place.placeId }
                ItineraryDestination(
                    place = place,
                    visitMinutes = draft.visitMinutesFor(place.placeId) ?: previous?.visitMinutes,
                    activity = previous?.activity.orEmpty(),
                )
            }
        }
        // No draft stops: reuse the places the last plan already verified, so a route refresh
        // never rediscovers (or invents) anything.
        return itinerary?.stops.orEmpty().map { stop ->
            ItineraryDestination(
                place = PlaceRecommendation(
                    placeId = stop.placeId,
                    name = stop.name,
                    point = stop.point,
                    verified = VerifiedAttributes(
                        formattedAddress = stop.formattedAddress,
                        openingHours = stop.openingHours,
                    ),
                ),
                visitMinutes = stop.visitMinutes,
                activity = stop.activity,
            )
        }
    }

    /** Recompute the local schedule from the draft and the last known legs. */
    fun preview(draft: ItineraryDraft, itinerary: Itinerary?): LocalSchedulePreview {
        val legs = itinerary?.legs.orEmpty()
        var cursor = draft.departureTime?.let { parseClock(it) }
        var travel = 0
        var visit = 0
        var unknown = 0
        val entries = mutableListOf<LocalScheduleEntry>()

        draft.places.forEachIndexed { index, place ->
            var travelIn: Int? = null
            if (index == 0) {
                // The origin hop is reported separately: `legs` only holds stop-to-stop legs.
                if (draft.origin != null) {
                    val minutes = itinerary?.originLeg?.durationSeconds
                        ?.let { Math.round(it / 60.0).toInt() }
                    if (minutes == null) {
                        // Unknown, so every later clock time is unknown too rather than guessed.
                        unknown++
                        cursor = null
                    } else {
                        travelIn = minutes
                        travel += minutes
                        if (cursor != null) cursor += minutes
                    }
                }
            } else {
                val leg = legs.getOrNull(index - 1)
                val minutes = leg?.durationSeconds?.let { Math.round(it / 60.0).toInt() }
                if (minutes == null) {
                    unknown++
                    cursor = null
                } else {
                    travelIn = minutes
                    travel += minutes
                    if (cursor != null) cursor += minutes
                }
            }
            val stay = draft.visitMinutesFor(place.placeId) ?: defaultVisit(itinerary, place.placeId)
            visit += stay
            val arrival = cursor?.let(::clock)
            if (cursor != null) cursor += stay
            entries += LocalScheduleEntry(
                placeId = place.placeId,
                order = index + 1,
                arrivalTime = arrival,
                departureTime = cursor?.let(::clock),
                visitMinutes = stay,
                travelMinutesIn = travelIn,
            )
        }

        return LocalSchedulePreview(
            departureTime = draft.departureTime,
            entries = entries,
            travelMinutes = travel,
            visitMinutes = visit,
            totalMinutes = travel + visit,
            unknownLegs = unknown,
            availableMinutes = draft.availableMinutes,
        )
    }

    /**
     * Places a generated itinerary visited that the draft no longer contains.
     *
     * Used to tell the user that the plan on screen describes a different trip than the draft,
     * instead of silently rendering a stale timeline as if it were current.
     */
    fun removedSinceGeneration(draft: ItineraryDraft, itinerary: Itinerary?): List<String> {
        val stops = itinerary?.stops.orEmpty()
        if (stops.isEmpty()) return emptyList()
        val current = draft.places.map(PlaceRecommendation::placeId).toSet()
        return stops.map { it.placeId }.filterNot { it in current }
    }

    /** Visit length already attached to a stop by a previous itinerary, if any. */
    private fun defaultVisit(itinerary: Itinerary?, placeId: String): Int =
        itinerary?.stops?.firstOrNull { it.placeId == placeId }?.visitMinutes
            ?: DEFAULT_VISIT_MINUTES

    private const val DEFAULT_VISIT_MINUTES = 45

    internal fun parseClock(value: String): Int? {
        val parts = value.split(":")
        if (parts.size != 2) return null
        val hours = parts[0].toIntOrNull() ?: return null
        val minutes = parts[1].toIntOrNull() ?: return null
        if (hours !in 0..23 || minutes !in 0..59) return null
        return hours * 60 + minutes
    }

    internal fun clock(minutesAfterMidnight: Int): String {
        val total = ((minutesAfterMidnight % 1440) + 1440) % 1440
        return "%02d:%02d".format(total / 60, total % 60)
    }
}

/** Result of an itinerary request, kept separate so failures are explicit. */
sealed interface TripGenerationOutcome {
    data class Success(val itinerary: Itinerary) : TripGenerationOutcome
    data class Failure(val error: AiError) : TripGenerationOutcome
}

internal fun AiResult<Itinerary>.toOutcome(): TripGenerationOutcome = when (this) {
    is AiResult.Success -> TripGenerationOutcome.Success(data)
    is AiResult.Failure -> TripGenerationOutcome.Failure(error)
}

internal fun TravelMode.isRoutable(): Boolean =
    this == TravelMode.WALK || this == TravelMode.DRIVE || this == TravelMode.BICYCLE
