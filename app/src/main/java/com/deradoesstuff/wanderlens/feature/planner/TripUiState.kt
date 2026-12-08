package com.deradoesstuff.wanderlens.feature.planner

import com.deradoesstuff.wanderlens.domain.model.AiError
import com.deradoesstuff.wanderlens.domain.model.Itinerary
import com.deradoesstuff.wanderlens.domain.model.ItineraryDraft
import com.deradoesstuff.wanderlens.domain.model.TravelMode

/**
 * Trip surface state (P5.4–P5.6).
 *
 * [itinerary] is *proposed* state. It is only ever replaced after a generation succeeds, so a
 * failed regeneration leaves the previous valid plan on screen. [isStale] records that the
 * draft changed after the itinerary was generated, which is what makes the route geometry
 * and route-dependent totals untrustworthy until the user recalculates.
 */
data class TripUiState(
    val draft: ItineraryDraft = ItineraryDraft(),
    /** Natural-language trip request. May be blank when the draft already holds stops. */
    val prompt: String = "",
    val itinerary: Itinerary? = null,
    val isGenerating: Boolean = false,
    /** True while a route-only refresh runs; it never calls the model. */
    val isRecalculating: Boolean = false,
    val error: AiError? = null,
    val notice: String? = null,
    /** True when the draft changed since [itinerary] was generated. */
    val isStale: Boolean = false,
    /** Local schedule preview, recomputed without any provider call. */
    val localPreview: LocalSchedulePreview? = null,
    /** The request that failed, so Retry repeats exactly that request. */
    val retry: TripRetry? = null,
) {
    val busy: Boolean get() = isGenerating || isRecalculating

    /** A trip can be generated from stops, from a described request, or from both. */
    val canGenerate: Boolean get() = !busy && (!draft.isEmpty || prompt.isNotBlank())

    val hasItinerary: Boolean get() = itinerary != null && itinerary.isEmpty.not()

    val canViewRoute: Boolean get() = itinerary?.hasRoute == true && !isStale

    val canRecalculate: Boolean get() = hasItinerary && !busy

    val canRetry: Boolean get() = retry != null && !busy

    /** Shown when an edit invalidated the existing route. */
    val staleBanner: String?
        get() = if (isStale && hasItinerary) {
            "Your trip changed. Recalculate the route to update travel times and totals."
        } else {
            null
        }

    /**
     * Every visible number, derived from **one** snapshot.
     *
     * The reported defect was a summary that showed "Fits in 240 min (0 min planned)" next
     * to a time conflict, because the plan's totals and the locally previewed totals came
     * from different collections. This property exists so the UI has exactly one source.
     *
     * The preview is only trusted when it describes precisely the stops the plan has; a
     * preview built from a stale or empty draft would otherwise claim 0 minutes planned.
     */
    val summary: TripSummary?
        get() {
            val plan = itinerary ?: return null
            if (plan.isEmpty) return null
            val preview = localPreview?.takeIf { it.entries.size == plan.stops.size }
            val travel = preview?.travelMinutes ?: plan.totals.travelMinutes
            val visit = preview?.visitMinutes ?: plan.totals.visitMinutes
            val total = preview?.totalMinutes ?: plan.totals.totalMinutes
            val lowerBound = plan.totals.isLowerBound || preview?.isLowerBound == true
            val budget = draft.availableMinutes
            val timeConflict = plan.conflicts.any { it.kind == "time" || it.kind == "unroutable" }
            return TripSummary(
                stopCount = plan.stops.size,
                travelMinutes = travel,
                visitMinutes = visit,
                totalMinutes = total,
                distanceMeters = plan.totals.distanceMeters,
                availableMinutes = budget,
                isLowerBound = lowerBound,
                overBudgetMinutes = if (budget != null && !lowerBound) {
                    (total - budget).takeIf { it > 0 }
                } else {
                    null
                },
                hasTimeConflict = timeConflict,
                // "Fits" needs all three: a stated budget, complete routing, and the maths.
                fitsBudget = budget != null && !lowerBound && !timeConflict && total <= budget,
            )
        }
}

/**
 * The plan's numbers, already reconciled.
 *
 * [fitsBudget] is false whenever the budget is unstated, a leg is unrouted, the backend
 * reported a conflict, or the total exceeds the budget — so it can never be shown as a
 * success the plan does not support.
 */
data class TripSummary(
    val stopCount: Int = 0,
    val travelMinutes: Int = 0,
    val visitMinutes: Int = 0,
    val totalMinutes: Int = 0,
    val distanceMeters: Double = 0.0,
    val availableMinutes: Int? = null,
    val isLowerBound: Boolean = false,
    val overBudgetMinutes: Int? = null,
    val hasTimeConflict: Boolean = false,
    val fitsBudget: Boolean = false,
) {
    val travelLabel: String get() = "$travelMinutes min travel"

    val visitLabel: String get() = "$visitMinutes min visiting"

    val totalLabel: String get() = "$totalMinutes min total"

    /** Routed distance, formatted by the shared helper so every surface agrees. */
    val distanceText: String get() = distanceLabel(distanceMeters)
}

/** The last failed request, so Retry is not a guess about what the user wanted. */
data class TripRetry(val prompt: String, val recalculateOnly: Boolean)

/**
 * Deterministic schedule recomputed on the client for visit-duration and departure-time
 * edits, so those edits cost no AI or routing call.
 *
 * Travel minutes come from the last known itinerary legs. When a leg was never routed, the
 * totals are reported as a lower bound rather than padded with guesses.
 */
data class LocalSchedulePreview(
    val departureTime: String? = null,
    val entries: List<LocalScheduleEntry> = emptyList(),
    val travelMinutes: Int = 0,
    val visitMinutes: Int = 0,
    val totalMinutes: Int = 0,
    val unknownLegs: Int = 0,
    /** Time budget the preview is compared against, when the user stated one. */
    val availableMinutes: Int? = null,
) {
    val isLowerBound: Boolean get() = unknownLegs > 0

    /** True only when the maths says the plan fits; unknown legs never count as fitting. */
    val fitsBudget: Boolean
        get() = availableMinutes != null && !isLowerBound && totalMinutes <= availableMinutes

    /** Minutes over the stated budget, or null when there is no budget or it is not knowable. */
    val overBudgetMinutes: Int?
        get() = availableMinutes?.let { if (isLowerBound) null else (totalMinutes - it).takeIf { d -> d > 0 } }
}

data class LocalScheduleEntry(
    val placeId: String,
    val order: Int,
    val arrivalTime: String? = null,
    val departureTime: String? = null,
    val visitMinutes: Int = 0,
    /** Travel into this stop, when it is known. */
    val travelMinutesIn: Int? = null,
)

/** Which travel modes can actually be routed; `transit` is not a Geoapify routing mode. */
val ROUTABLE_MODES: List<TravelMode> = listOf(
    TravelMode.WALK,
    TravelMode.DRIVE,
    TravelMode.BICYCLE,
)
