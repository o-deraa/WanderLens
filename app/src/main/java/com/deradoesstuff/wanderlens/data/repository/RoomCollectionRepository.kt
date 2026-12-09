package com.deradoesstuff.wanderlens.data.repository

import com.deradoesstuff.wanderlens.data.local.DiscoveryDao
import com.deradoesstuff.wanderlens.data.local.DiscoveryEntity
import com.deradoesstuff.wanderlens.data.local.ItinerarySnapshot
import com.deradoesstuff.wanderlens.data.local.JournalDao
import com.deradoesstuff.wanderlens.data.local.JournalEntryEntity
import com.deradoesstuff.wanderlens.data.local.SavedPlaceDao
import com.deradoesstuff.wanderlens.data.local.SavedPlaceEntity
import com.deradoesstuff.wanderlens.data.local.SavedTripDao
import com.deradoesstuff.wanderlens.data.local.SavedTripEntity
import com.deradoesstuff.wanderlens.data.local.SavedTripStopEntity
import com.deradoesstuff.wanderlens.data.local.SavedTripWithStops
import com.deradoesstuff.wanderlens.data.local.toCategoryColumn
import com.deradoesstuff.wanderlens.data.local.toCategoryList
import com.deradoesstuff.wanderlens.data.local.toDomain
import com.deradoesstuff.wanderlens.data.local.toEntity
import com.deradoesstuff.wanderlens.data.local.toIdList
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.InferredAttributes
import com.deradoesstuff.wanderlens.domain.model.JournalEntry
import com.deradoesstuff.wanderlens.domain.model.PlaceCategory
import com.deradoesstuff.wanderlens.domain.model.PlaceRecommendation
import com.deradoesstuff.wanderlens.domain.model.SavedDiscovery
import com.deradoesstuff.wanderlens.domain.model.SavedPlace
import com.deradoesstuff.wanderlens.domain.model.SavedTrip
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import com.deradoesstuff.wanderlens.domain.model.VerifiedAttributes
import com.deradoesstuff.wanderlens.domain.repository.DiscoveryRepository
import com.deradoesstuff.wanderlens.domain.repository.JournalRepository
import com.deradoesstuff.wanderlens.domain.repository.QuestRepository
import com.deradoesstuff.wanderlens.domain.repository.SavedPlaceRepository
import com.deradoesstuff.wanderlens.domain.repository.SavedTripRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * Room-backed Travel Collection (P9.1–P9.5).
 *
 * Every public method is a `suspend` call reading or writing through a DAO, so Room runs it on
 * its own executor: no database IO on the main thread. Reads return `Flow`, so saving a place in
 * Explore updates the Trips dashboard on its own.
 *
 * Trips are written with [SavedTripDao.replace], which deletes and re-inserts the stops inside a
 * single transaction — a half-written itinerary cannot exist.
 */
class RoomSavedPlaceRepository(
    private val dao: SavedPlaceDao,
    private val clock: () -> Long = System::currentTimeMillis,
) : SavedPlaceRepository {

    override fun observeSaved(): Flow<List<SavedPlace>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override fun search(query: String): Flow<List<SavedPlace>> {
        val trimmed = query.trim()
        return if (trimmed.isEmpty()) {
            observeSaved()
        } else {
            dao.search(trimmed).map { rows -> rows.map { it.toDomain() } }
        }
    }

    override suspend fun isSaved(placeId: String): Boolean = dao.byId(placeId) != null

    /**
     * Save once. A second save of the same place is refused rather than duplicated: the row key
     * is the provider place id, so `INSERT OR IGNORE` is the duplicate check.
     */
    override suspend fun save(place: SavedPlace): Boolean {
        val stamped = place.copy(savedAtMillis = place.savedAtMillis.takeIf { it > 0 } ?: clock())
        return dao.insert(stamped.toEntity()) != -1L
    }

    override suspend fun unsave(placeId: String) {
        dao.delete(placeId)
    }

    override suspend fun setNotes(placeId: String, notes: String?) {
        dao.updateNotes(placeId, notes?.takeIf { it.isNotBlank() })
    }
}

class RoomSavedTripRepository(
    private val dao: SavedTripDao,
    private val clock: () -> Long = System::currentTimeMillis,
) : SavedTripRepository {

    override fun observeTrips(): Flow<List<SavedTrip>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun trip(tripId: String): SavedTrip? = dao.byId(tripId)?.toDomain()

    override suspend fun lastActiveTrip(): SavedTrip? = dao.mostRecent()?.toDomain()

    override suspend fun save(trip: SavedTrip) {
        dao.replace(trip.toEntity(now = clock()), trip.toStopEntities())
    }

    override suspend fun rename(tripId: String, title: String) {
        dao.rename(tripId, title, clock())
    }

    override suspend fun delete(tripId: String) {
        dao.delete(tripId)
    }

    override suspend fun duplicate(tripId: String): SavedTrip? {
        val original = dao.byId(tripId) ?: return null
        val copyId = UUID.randomUUID().toString()
        val copy = original.copy(
            trip = original.trip.copy(
                trip_id = copyId,
                title = "${original.trip.title} (copy)",
                created_at = clock(),
                updated_at = clock(),
            ),
            stops = original.stops.map { it.copy(trip_id = copyId) },
        )
        dao.replace(copy.trip, copy.stops)
        return copy.toDomain()
    }

    override suspend fun markStale(tripId: String, stale: Boolean) {
        dao.setStale(tripId, stale)
    }
}

class RoomDiscoveryRepository(private val dao: DiscoveryDao) : DiscoveryRepository {

    override fun observeAll(): Flow<List<SavedDiscovery>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override fun search(query: String): Flow<List<SavedDiscovery>> {
        val trimmed = query.trim()
        return if (trimmed.isEmpty()) {
            observeAll()
        } else {
            dao.search(trimmed).map { rows -> rows.map { it.toDomain() } }
        }
    }

    override suspend fun discovery(id: String): SavedDiscovery? = dao.byId(id)?.toDomain()

    override suspend fun save(discovery: SavedDiscovery) {
        dao.insert(discovery.toEntity())
    }

    override suspend fun setNotes(id: String, notes: String?) {
        dao.updateNotes(id, notes?.takeIf { it.isNotBlank() })
    }

    override suspend fun delete(id: String) {
        dao.delete(id)
    }
}

class RoomJournalRepository(
    private val dao: JournalDao,
    private val clock: () -> Long = System::currentTimeMillis,
) : JournalRepository {

    override fun observeAll(): Flow<List<JournalEntry>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override fun search(query: String): Flow<List<JournalEntry>> {
        val trimmed = query.trim()
        return if (trimmed.isEmpty()) {
            observeAll()
        } else {
            dao.search(trimmed).map { rows -> rows.map { it.toDomain() } }
        }
    }

    override suspend fun entry(entryId: String): JournalEntry? = dao.byId(entryId)?.toDomain()

    override suspend fun save(entry: JournalEntry) {
        val now = clock()
        val stamped = entry.copy(
            createdAtMillis = entry.createdAtMillis.takeIf { it > 0 } ?: now,
            updatedAtMillis = now,
        )
        dao.insert(stamped.toEntity())
    }

    override suspend fun setAiSummary(entryId: String, summary: String) {
        dao.setAiSummary(entryId, summary, clock())
    }

    override suspend fun delete(entryId: String) {
        dao.delete(entryId)
    }
}

// ------------------------------------------------------------------------------ trip mapping

internal fun SavedTrip.toEntity(now: Long): SavedTripEntity = SavedTripEntity(
    trip_id = tripId,
    title = title,
    summary = summary,
    origin_latitude = draft.origin?.latitude,
    origin_longitude = draft.origin?.longitude,
    origin_label = draft.originLabel,
    transport = draft.transport.apiValue,
    departure_time = draft.departureTime,
    available_minutes = draft.availableMinutes,
    itinerary_json = ItinerarySnapshot.encode(itinerary),
    is_stale = isStale,
    created_at = createdAtMillis.takeIf { it > 0 } ?: now,
    updated_at = now,
)

internal fun SavedTrip.toStopEntities(): List<SavedTripStopEntity> =
    draft.places.mapIndexed { index, place ->
        SavedTripStopEntity(
            trip_id = tripId,
            // Position is the order the user arranged; it is never re-sorted on read.
            position = index,
            place_id = place.placeId,
            name = place.name,
            latitude = place.point.latitude,
            longitude = place.point.longitude,
            address = place.verified.formattedAddress,
            categories = place.verified.categories.toCategoryColumn(),
            opening_hours = place.verified.openingHours,
            attribution = place.attribution,
            visit_minutes = draft.visitMinutes[place.placeId],
            activity = place.inferred.reason,
        )
    }

internal fun SavedTripWithStops.toDomain(): SavedTrip {
    val ordered = stops.sortedBy { it.position }
    return SavedTrip(
        tripId = trip.trip_id,
        title = trip.title,
        summary = trip.summary,
        draft = com.deradoesstuff.wanderlens.domain.model.ItineraryDraft(
            places = ordered.map { stop ->
                PlaceRecommendation(
                    placeId = stop.place_id,
                    name = stop.name,
                    point = GeoPoint(stop.latitude, stop.longitude),
                    verified = VerifiedAttributes(
                        formattedAddress = stop.address,
                        categories = stop.categories.toCategoryList(),
                        openingHours = stop.opening_hours,
                    ),
                    inferred = InferredAttributes(reason = stop.activity),
                    attribution = stop.attribution,
                )
            },
            origin = if (trip.origin_latitude != null && trip.origin_longitude != null) {
                GeoPoint(trip.origin_latitude, trip.origin_longitude)
            } else {
                null
            },
            originLabel = trip.origin_label,
            visitMinutes = ordered.mapNotNull { stop ->
                stop.visit_minutes?.let { stop.place_id to it }
            }.toMap(),
            departureTime = trip.departure_time,
            availableMinutes = trip.available_minutes,
            transport = TravelMode.entries.firstOrNull { it.apiValue == trip.transport }
                ?: TravelMode.WALK,
        ),
        // A stored snapshot is read back as-is: opening a trip never calls the model or router.
        itinerary = ItinerarySnapshot.decode(trip.itinerary_json),
        isStale = trip.is_stale,
        createdAtMillis = trip.created_at,
        updatedAtMillis = trip.updated_at,
    )
}
