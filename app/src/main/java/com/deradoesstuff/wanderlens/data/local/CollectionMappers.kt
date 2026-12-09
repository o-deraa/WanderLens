package com.deradoesstuff.wanderlens.data.local

import com.deradoesstuff.wanderlens.domain.model.DiscoveryKind
import com.deradoesstuff.wanderlens.domain.model.DiscoveryProvenance
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.JournalEntry
import com.deradoesstuff.wanderlens.domain.model.PlaceCategory
import com.deradoesstuff.wanderlens.domain.model.SavedDiscovery
import com.deradoesstuff.wanderlens.domain.model.SavedPlace
import java.util.Locale

/**
 * Entity ⇄ domain mapping for the Travel Collection.
 *
 * Deliberately dumb: no business rules live here, so a mapping change can never silently
 * alter a state-machine decision.
 */

/** Stable, formatted join for the small id lists the journal keeps. */
internal fun List<String>.toIdColumn(): String =
    filter { it.isNotBlank() }.joinToString(",")

internal fun String.toIdList(): List<String> =
    if (isBlank()) emptyList() else split(",").map { it.trim() }.filter { it.isNotEmpty() }

internal fun SavedPlace.toEntity(): SavedPlaceEntity = SavedPlaceEntity(
    place_id = placeId,
    name = name,
    latitude = point.latitude,
    longitude = point.longitude,
    category = category.name,
    address = address,
    city = city,
    district = district,
    country = country,
    provenance = provenance,
    attribution = attribution,
    saved_at = savedAtMillis,
    notes = notes,
)

internal fun SavedPlaceEntity.toDomain(): SavedPlace = SavedPlace(
    placeId = place_id,
    name = name,
    point = GeoPoint(latitude, longitude),
    category = PlaceCategory.entries.firstOrNull { it.name == category } ?: PlaceCategory.OTHER,
    address = address,
    city = city,
    district = district,
    country = country,
    provenance = provenance,
    attribution = attribution,
    savedAtMillis = saved_at,
    notes = notes,
)

internal fun DiscoveryEntity.toDomain(): SavedDiscovery = SavedDiscovery(
    discoveryId = discovery_id,
    kind = DiscoveryKind.fromWire(kind),
    title = title,
    body = body,
    targetLanguage = target_language,
    uncertainty = uncertainty,
    provenance = DiscoveryProvenance.fromWire(provenance),
    placeId = place_id,
    placeName = place_name,
    // A half-populated coordinate pair is not a location; both or neither.
    placePoint = if (place_latitude != null && place_longitude != null) {
        GeoPoint(place_latitude, place_longitude)
    } else {
        null
    },
    notes = notes,
    createdAtMillis = created_at,
)

internal fun SavedDiscovery.toEntity(): DiscoveryEntity =
    DiscoveryEntity(
        discovery_id = discoveryId,
        kind = kind.name,
        title = title,
        body = body,
        target_language = targetLanguage,
        uncertainty = uncertainty,
        provenance = provenance.name,
        place_id = placeId,
        place_name = placeName,
        place_latitude = placePoint?.latitude,
        place_longitude = placePoint?.longitude,
        notes = notes,
        created_at = createdAtMillis,
    )

internal fun JournalEntryEntity.toDomain(): JournalEntry = JournalEntry(
    entryId = entry_id,
    title = title,
    body = body,
    createdAtMillis = created_at,
    updatedAtMillis = updated_at,
    tripId = trip_id,
    placeIds = place_ids.toIdList(),
    discoveryIds = discovery_ids.toIdList(),
    questIds = quest_ids.toIdList(),
    aiSummary = ai_summary,
)

internal fun JournalEntry.toEntity(): JournalEntryEntity = JournalEntryEntity(
    entry_id = entryId,
    title = title,
    body = body,
    created_at = createdAtMillis,
    updated_at = updatedAtMillis,
    trip_id = tripId,
    place_ids = placeIds.toIdColumn(),
    discovery_ids = discoveryIds.toIdColumn(),
    quest_ids = questIds.toIdColumn(),
    ai_summary = aiSummary,
)

/** Categories are stored as a comma-separated list; they are only ever read back whole. */
internal fun List<String>.toCategoryColumn(): String = joinToString(",")

internal fun String.toCategoryList(): List<String> =
    if (isBlank()) emptyList() else split(",").map { it.trim() }.filter { it.isNotEmpty() }

/** Human-readable coordinate for a stored record, without importing the map SDK. */
internal fun GeoPoint.toStoredLabel(): String = String.format(
    Locale.US,
    "%.5f, %.5f",
    latitude,
    longitude,
)
