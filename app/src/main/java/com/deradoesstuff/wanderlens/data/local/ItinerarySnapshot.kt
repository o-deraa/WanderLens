package com.deradoesstuff.wanderlens.data.local

import com.deradoesstuff.wanderlens.domain.model.AiGrounding
import com.deradoesstuff.wanderlens.domain.model.AiProvider
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.Itinerary
import com.deradoesstuff.wanderlens.domain.model.ItineraryLeg
import com.deradoesstuff.wanderlens.domain.model.ItineraryStatus
import com.deradoesstuff.wanderlens.domain.model.ItineraryStop
import com.deradoesstuff.wanderlens.domain.model.ItineraryTotals
import com.deradoesstuff.wanderlens.domain.model.ScheduleConflict
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Route snapshot for a saved trip (P9.2).
 *
 * A generated route is stored exactly as it was produced: geometry segments stay separate,
 * unrouted legs stay null, and nothing is recomputed on read. Opening a saved trip must not
 * spend an AI or routing request, and a stored plan is a record of what was planned — not a
 * claim about current road or opening conditions.
 */
internal object ItinerarySnapshot {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(itinerary: Itinerary?): String? =
        itinerary?.let { json.encodeToString(snapshotOf(it)) }

    fun decode(raw: String?): Itinerary? {
        if (raw.isNullOrBlank()) return null
        return runCatching { json.decodeFromString<Snapshot>(raw).toDomain() }.getOrNull()
    }

    // ---------------------------------------------------------------- wire shapes
    @Serializable
    private data class Snapshot(
        val title: String = "",
        val summary: String = "",
        val stops: List<StopSnapshot> = emptyList(),
        val legs: List<LegSnapshot> = emptyList(),
        val originLeg: LegSnapshot? = null,
        val totals: TotalsSnapshot = TotalsSnapshot(),
        val status: String = "unknown",
        val geometry: List<List<PointSnapshot>> = emptyList(),
        val grounding: String = "",
        val assumptions: List<String> = emptyList(),
        val warnings: List<String> = emptyList(),
        val conflicts: List<ConflictSnapshot> = emptyList(),
        val limitations: List<String> = emptyList(),
        val provider: String = "",
        val model: String = "",
        val fallbackUsed: Boolean = false,
    )

    @Serializable
    private data class PointSnapshot(val latitude: Double = 0.0, val longitude: Double = 0.0)

    @Serializable
    private data class StopSnapshot(
        val order: Int = 0,
        val placeId: String = "",
        val name: String = "",
        val point: PointSnapshot = PointSnapshot(),
        val activity: String = "",
        val visitMinutes: Int = 0,
        val visitSource: String = "ai",
        val arrivalTime: String? = null,
        val departureTime: String? = null,
        val openingHours: String? = null,
        val formattedAddress: String = "",
    )

    @Serializable
    private data class LegSnapshot(
        val order: Int = 0,
        val fromPlaceId: String = "",
        val toPlaceId: String = "",
        val mode: String = "walk",
        val distanceMeters: Double? = null,
        val durationSeconds: Double? = null,
        val isRouted: Boolean = true,
    )

    @Serializable
    private data class TotalsSnapshot(
        val travelMinutes: Int = 0,
        val visitMinutes: Int = 0,
        val totalMinutes: Int = 0,
        val distanceMeters: Double = 0.0,
        val stopCount: Int = 0,
        val legCount: Int = 0,
        val unroutableLegs: Int = 0,
    )

    @Serializable
    private data class ConflictSnapshot(val kind: String = "", val message: String = "")

    // --------------------------------------------------------------- conversions
    private fun snapshotOf(it: Itinerary) = Snapshot(
        title = it.title,
        summary = it.summary,
        stops = it.stops.map { stop ->
            StopSnapshot(
                order = stop.order,
                placeId = stop.placeId,
                name = stop.name,
                point = PointSnapshot(stop.point.latitude, stop.point.longitude),
                activity = stop.activity,
                visitMinutes = stop.visitMinutes,
                visitSource = stop.visitSource,
                arrivalTime = stop.arrivalTime,
                departureTime = stop.departureTime,
                openingHours = stop.openingHours,
                formattedAddress = stop.formattedAddress,
            )
        },
        legs = it.legs.map { leg -> legSnapshotOf(leg) },
        originLeg = it.originLeg?.let { leg -> legSnapshotOf(leg) },
        totals = TotalsSnapshot(
            travelMinutes = it.totals.travelMinutes,
            visitMinutes = it.totals.visitMinutes,
            totalMinutes = it.totals.totalMinutes,
            distanceMeters = it.totals.distanceMeters,
            stopCount = it.totals.stopCount,
            legCount = it.totals.legCount,
            unroutableLegs = it.totals.unroutableLegs,
        ),
        status = it.status.name,
        geometry = it.geometry.map { segment ->
            segment.map { point -> PointSnapshot(point.latitude, point.longitude) }
        },
        grounding = it.grounding.wireName,
        assumptions = it.assumptions,
        warnings = it.warnings,
        conflicts = it.conflicts.map { ConflictSnapshot(it.kind, it.message) },
        limitations = it.limitations,
        provider = it.provider.wireName,
        model = it.model,
        fallbackUsed = it.fallbackUsed,
    )

    private fun legSnapshotOf(leg: ItineraryLeg) = LegSnapshot(
        order = leg.order,
        fromPlaceId = leg.fromPlaceId,
        toPlaceId = leg.toPlaceId,
        mode = leg.mode.apiValue,
        distanceMeters = leg.distanceMeters,
        durationSeconds = leg.durationSeconds,
        isRouted = leg.isRouted,
    )

    private fun Snapshot.toDomain() = Itinerary(
        title = title,
        summary = summary,
        stops = stops.map { stop ->
            ItineraryStop(
                order = stop.order,
                placeId = stop.placeId,
                name = stop.name,
                point = GeoPoint(stop.point.latitude, stop.point.longitude),
                activity = stop.activity,
                visitMinutes = stop.visitMinutes,
                visitSource = stop.visitSource,
                arrivalTime = stop.arrivalTime,
                departureTime = stop.departureTime,
                openingHours = stop.openingHours,
                formattedAddress = stop.formattedAddress,
            )
        },
        legs = legs.map { it.toDomain() },
        originLeg = originLeg?.toDomain(),
        totals = ItineraryTotals(
            travelMinutes = totals.travelMinutes,
            visitMinutes = totals.visitMinutes,
            totalMinutes = totals.totalMinutes,
            distanceMeters = totals.distanceMeters,
            stopCount = totals.stopCount,
            legCount = totals.legCount,
            unroutableLegs = totals.unroutableLegs,
        ),
        status = ItineraryStatus.entries.firstOrNull { it.name == status } ?: ItineraryStatus.UNKNOWN,
        geometry = geometry.map { segment ->
            segment.map { GeoPoint(it.latitude, it.longitude) }
        },
        grounding = AiGrounding.fromWire(grounding),
        assumptions = assumptions,
        warnings = warnings,
        conflicts = conflicts.map { ScheduleConflict(it.kind, it.message) },
        limitations = limitations,
        provider = AiProvider.fromWire(provider),
        model = model,
        fallbackUsed = fallbackUsed,
    )

    private fun LegSnapshot.toDomain() = ItineraryLeg(
        order = order,
        fromPlaceId = fromPlaceId,
        toPlaceId = toPlaceId,
        mode = TravelMode.entries.firstOrNull { it.apiValue == mode } ?: TravelMode.WALK,
        distanceMeters = distanceMeters,
        durationSeconds = durationSeconds,
        isRouted = isRouted,
    )
}
