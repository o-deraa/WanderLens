package com.deradoesstuff.wanderlens.domain.repository

import com.deradoesstuff.wanderlens.domain.model.JournalEntry
import com.deradoesstuff.wanderlens.domain.model.SavedDiscovery
import com.deradoesstuff.wanderlens.domain.model.SavedPlace
import com.deradoesstuff.wanderlens.domain.model.SavedTrip
import com.deradoesstuff.wanderlens.domain.model.TravelerProfile
import kotlinx.coroutines.flow.Flow

/**
 * Persistent Travel Collection (P9.1–P9.5).
 *
 * Every write is a user action; nothing here is called by a passive screen event. Reads are
 * `Flow`s, so a save in Explore updates the Trips dashboard without a manual refresh.
 */
interface SavedPlaceRepository {
    fun observeSaved(): Flow<List<SavedPlace>>

    fun search(query: String): Flow<List<SavedPlace>>

    suspend fun isSaved(placeId: String): Boolean

    /** Save a place. Returns false when it was already saved — a save is never duplicated. */
    suspend fun save(place: SavedPlace): Boolean

    suspend fun unsave(placeId: String)

    suspend fun setNotes(placeId: String, notes: String?)
}

interface SavedTripRepository {
    fun observeTrips(): Flow<List<SavedTrip>>

    suspend fun trip(tripId: String): SavedTrip?

    /** The trip to reopen on launch: the most recently updated one. */
    suspend fun lastActiveTrip(): SavedTrip?

    suspend fun save(trip: SavedTrip)

    suspend fun rename(tripId: String, title: String)

    suspend fun delete(tripId: String)

    /** Copy an existing trip under a new id, with a distinct title. */
    suspend fun duplicate(tripId: String): SavedTrip?

    suspend fun markStale(tripId: String, stale: Boolean)
}

interface DiscoveryRepository {
    fun observeAll(): Flow<List<SavedDiscovery>>

    fun search(query: String): Flow<List<SavedDiscovery>>

    suspend fun discovery(id: String): SavedDiscovery?

    suspend fun save(discovery: SavedDiscovery)

    suspend fun setNotes(id: String, notes: String?)

    suspend fun delete(id: String)
}

interface JournalRepository {
    fun observeAll(): Flow<List<JournalEntry>>

    fun search(query: String): Flow<List<JournalEntry>>

    suspend fun entry(entryId: String): JournalEntry?

    suspend fun save(entry: JournalEntry)

    /** Store an AI-written summary beside the user's own text; never in place of it. */
    suspend fun setAiSummary(entryId: String, summary: String)

    suspend fun delete(entryId: String)
}

/**
 * AI-assisted journal summarisation (P9.5).
 *
 * Kept separate from [JournalRepository] because it is the only part that talks to a provider:
 * the local journal must work with no backend at all.
 */
interface JournalSummarizer {
    /** Summarise the caller's own text. The result is stored beside it, never over it. */
    suspend fun summarise(title: String, body: String, language: String): SummaryOutcome
}

/** The summary, or a typed reason it could not be produced. */
sealed interface SummaryOutcome {
    data class Success(val summary: String, val limitations: List<String>) : SummaryOutcome
    data class Failure(val message: String) : SummaryOutcome
}

/**
 * The one confirmed "clear everything locally" action (P9 privacy).
 *
 * Deliberately not part of the feature repositories: deleting all user content is a single,
 * explicit operation with one call site, and it must never touch provider credentials or the
 * backend's quota database.
 */
interface LocalDataReset {
    suspend fun clearAll()
}

/**
 * Device-local traveler profile (P9.9).
 *
 * [reset] clears the profile and its avatar only. It must never delete the Travel Collection:
 * changing your name is not deleting your trips.
 */
interface TravelerProfileRepository {
    fun observeProfile(): Flow<TravelerProfile>

    suspend fun save(profile: TravelerProfile)

    suspend fun reset()
}
