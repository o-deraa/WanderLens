package com.deradoesstuff.wanderlens.data.repository

import androidx.room.withTransaction
import com.deradoesstuff.wanderlens.data.local.WanderLensDatabase
import com.deradoesstuff.wanderlens.domain.repository.LocalDataReset

/**
 * The one confirmed "clear all local travel data" action (P9 privacy).
 *
 * Scope is exactly the app's own content, deleted in one transaction. It cannot touch provider
 * credentials: those live in `backend/.env` and `local.properties`, neither of which is in the
 * database. It cannot touch the backend's quota either — that counter lives in the backend's own
 * SQLite file, so deleting user content never refunds a spent provider request.
 *
 * Clearing app data or uninstalling the app also removes this database, which is the documented
 * local-data-loss behaviour.
 */
class RoomLocalDataReset(private val db: WanderLensDatabase) : LocalDataReset {

    override suspend fun clearAll() {
        db.withTransaction {
            val places = db.savedPlaceDao()
            val trips = db.savedTripDao()
            val quests = db.questDao()
            val discoveries = db.discoveryDao()
            val journal = db.journalDao()

            places.clear()
            // Cascades to saved_trip_stops.
            trips.clear()
            // Cascades to quest_objectives.
            quests.clearQuests()
            quests.clearCompletions()
            quests.clearAchievements()
            discoveries.clear()
            journal.clear()
        }
    }
}
