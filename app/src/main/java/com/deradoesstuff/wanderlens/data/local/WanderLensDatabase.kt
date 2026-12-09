package com.deradoesstuff.wanderlens.data.local

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * Local-first persistence for the Travel Collection (P9.0).
 *
 * Design rules:
 *
 * * **One database, one file, app-private.** No cloud sync, no account, no exported content.
 * * **Snapshots are JSON, queries are columns.** Anything the dashboard filters or orders by is a
 *   real column; a generated route's geometry and legs are a snapshot string, because they are
 *   only ever read back whole.
 * * **Uniqueness is the constraint, not the code.** A duplicate reward and a duplicate saved
 *   place are refused by the schema itself, so a concurrent writer cannot double-insert.
 * * **Evidence summaries only.** No raw photos, no audio, no precise check-in coordinates.
 */

// --------------------------------------------------------------------------- saved places

@Entity(
    tableName = "saved_places",
    indices = [Index("saved_at")],
)
data class SavedPlaceEntity(
    @PrimaryKey val place_id: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val category: String,
    val address: String,
    val city: String? = null,
    val district: String? = null,
    val country: String? = null,
    /** `provider` when the record came from the map provider; `client` otherwise. */
    val provenance: String = "provider",
    val attribution: String? = null,
    val saved_at: Long,
    val notes: String? = null,
)

@Dao
interface SavedPlaceDao {
    @Query("SELECT * FROM saved_places ORDER BY saved_at DESC")
    fun observeAll(): Flow<List<SavedPlaceEntity>>

    @Query(
        "SELECT * FROM saved_places WHERE name LIKE '%' || :query || '%' " +
            "OR address LIKE '%' || :query || '%' OR notes LIKE '%' || :query || '%' " +
            "ORDER BY saved_at DESC",
    )
    fun search(query: String): Flow<List<SavedPlaceEntity>>

    @Query("SELECT * FROM saved_places WHERE place_id = :placeId")
    suspend fun byId(placeId: String): SavedPlaceEntity?

    /** `IGNORE` makes a second save of the same place a no-op rather than a duplicate. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: SavedPlaceEntity): Long

    @Query("DELETE FROM saved_places WHERE place_id = :placeId")
    suspend fun delete(placeId: String): Int

    @Query("UPDATE saved_places SET notes = :notes WHERE place_id = :placeId")
    suspend fun updateNotes(placeId: String, notes: String?): Int

    @Query("DELETE FROM saved_places")
    suspend fun clear(): Int
}

// ---------------------------------------------------------------------------- saved trips

@Entity(tableName = "saved_trips", indices = [Index("updated_at")])
data class SavedTripEntity(
    @PrimaryKey val trip_id: String,
    val title: String,
    val summary: String = "",
    val origin_latitude: Double? = null,
    val origin_longitude: Double? = null,
    val origin_label: String? = null,
    val transport: String = "walk",
    val departure_time: String? = null,
    val available_minutes: Int? = null,
    /** Route snapshot: geometry, legs, totals, grounding, warnings. Never re-derived on open. */
    val itinerary_json: String? = null,
    /** True when the draft changed after the snapshot was taken. */
    val is_stale: Boolean = false,
    val created_at: Long,
    val updated_at: Long,
)

/** One ordered destination of a saved trip. Position is the order, not a surrogate key. */
@Entity(
    tableName = "saved_trip_stops",
    primaryKeys = ["trip_id", "position"],
    foreignKeys = [
        ForeignKey(
            entity = SavedTripEntity::class,
            parentColumns = ["trip_id"],
            childColumns = ["trip_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("trip_id")],
)
data class SavedTripStopEntity(
    @ColumnInfo(name = "trip_id") val trip_id: String,
    val position: Int,
    val place_id: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val address: String = "",
    val categories: String = "",
    val opening_hours: String? = null,
    val attribution: String? = null,
    val visit_minutes: Int? = null,
    val activity: String = "",
)

/** A trip with its ordered stops. */
data class SavedTripWithStops(
    @Embedded val trip: SavedTripEntity,
    @Relation(parentColumn = "trip_id", entityColumn = "trip_id")
    val stops: List<SavedTripStopEntity>,
)

@Dao
interface SavedTripDao {
    @Transaction
    @Query("SELECT * FROM saved_trips ORDER BY updated_at DESC")
    fun observeAll(): Flow<List<SavedTripWithStops>>

    @Transaction
    @Query("SELECT * FROM saved_trips WHERE trip_id = :tripId")
    suspend fun byId(tripId: String): SavedTripWithStops?

    /** The most recently touched trip: what the app reopens on launch. */
    @Transaction
    @Query("SELECT * FROM saved_trips ORDER BY updated_at DESC LIMIT 1")
    suspend fun mostRecent(): SavedTripWithStops?

    @Query("SELECT trip_id FROM saved_trips WHERE trip_id = :tripId")
    suspend fun exists(tripId: String): String?

    /** Replace the trip and its stops in one transaction; a partial write is impossible. */
    @Transaction
    suspend fun replace(trip: SavedTripEntity, stops: List<SavedTripStopEntity>) {
        upsertTrip(trip)
        deleteStops(trip.trip_id)
        insertStops(stops)
    }

    @Upsert
    suspend fun upsertTrip(trip: SavedTripEntity)

    @Query("DELETE FROM saved_trip_stops WHERE trip_id = :tripId")
    suspend fun deleteStops(tripId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStops(stops: List<SavedTripStopEntity>)

    @Query("UPDATE saved_trips SET title = :title, updated_at = :now WHERE trip_id = :tripId")
    suspend fun rename(tripId: String, title: String, now: Long): Int

    @Query("UPDATE saved_trips SET is_stale = :stale WHERE trip_id = :tripId")
    suspend fun setStale(tripId: String, stale: Boolean): Int

    @Query("DELETE FROM saved_trips WHERE trip_id = :tripId")
    suspend fun delete(tripId: String): Int

    @Query("DELETE FROM saved_trips")
    suspend fun clear(): Int
}

// ----------------------------------------------------------------------------- quest state

@Entity(tableName = "quests")
data class QuestEntity(
    @PrimaryKey val quest_id: String,
    val title: String,
    val description: String,
    val category: String,
    val difficulty: String,
    val status: String,
    val estimated_minutes: Int,
    val destination_place_id: String? = null,
    val destination_name: String? = null,
    val destination_address: String? = null,
    val destination_latitude: Double? = null,
    val destination_longitude: Double? = null,
    val destination_category: String? = null,
    val warnings: String = "",
    val limitations: String = "",
    val assumptions: String = "",
    val updated_at: Long,
)

@Entity(
    tableName = "quest_objectives",
    primaryKeys = ["quest_id", "objective_id"],
    foreignKeys = [
        ForeignKey(
            entity = QuestEntity::class,
            parentColumns = ["quest_id"],
            childColumns = ["quest_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("quest_id")],
)
data class QuestObjectiveEntity(
    val quest_id: String,
    val objective_id: String,
    val position: Int,
    val description: String,
    val validation_type: String,
    val target_place_name: String? = null,
    val target_latitude: Double? = null,
    val target_longitude: Double? = null,
    val is_completed: Boolean = false,
    val completed_at: Long? = null,
    /** Evidence summary only: never the photo itself, never a full coordinate trace. */
    val evidence_type: String? = null,
    val evidence_explanation: String? = null,
    val evidence_distance_meters: Double? = null,
    val evidence_accuracy_meters: Float? = null,
)

/**
 * One completed quest. The primary key is what prevents a duplicate XP award, including across
 * concurrent completions and process restarts — the insert simply fails the second time.
 */
@Entity(tableName = "quest_completions")
data class QuestCompletionEntity(
    @PrimaryKey val quest_id: String,
    val category: String,
    val difficulty: String,
    val xp: Int,
    val completed_at: Long,
)

@Entity(tableName = "quest_achievements")
data class AchievementEntity(
    @PrimaryKey val achievement_id: String,
    val unlocked_at: Long,
)

data class QuestWithObjectives(
    @Embedded val quest: QuestEntity,
    @Relation(parentColumn = "quest_id", entityColumn = "quest_id")
    val objectives: List<QuestObjectiveEntity>,
)

@Dao
interface QuestDao {
    @Transaction
    @Query("SELECT * FROM quests ORDER BY updated_at DESC")
    fun observeQuests(): Flow<List<QuestWithObjectives>>

    @Transaction
    @Query("SELECT * FROM quests WHERE quest_id = :questId")
    suspend fun questById(questId: String): QuestWithObjectives?

    @Query("SELECT COUNT(*) FROM quests WHERE status = 'ACTIVE'")
    suspend fun activeCount(): Int

    @Query("SELECT * FROM quest_completions ORDER BY completed_at ASC")
    fun observeCompletions(): Flow<List<QuestCompletionEntity>>

    /** One-shot read, used inside a transaction to derive achievements. */
    @Query("SELECT * FROM quest_completions")
    suspend fun completionsSnapshot(): List<QuestCompletionEntity>

    @Query("SELECT * FROM quest_achievements")
    fun observeAchievements(): Flow<List<AchievementEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertQuests(quests: List<QuestEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertObjectives(objectives: List<QuestObjectiveEntity>)

    @Query("UPDATE quests SET status = :status, updated_at = :now WHERE quest_id = :questId")
    suspend fun setStatus(questId: String, status: String, now: Long): Int

    @Query(
        "UPDATE quest_objectives SET is_completed = 1, completed_at = :now, " +
            "evidence_type = :evidenceType, evidence_explanation = :explanation, " +
            "evidence_distance_meters = :distance, evidence_accuracy_meters = :accuracy " +
            "WHERE quest_id = :questId AND objective_id = :objectiveId AND is_completed = 0",
    )
    suspend fun completeObjective(
        questId: String,
        objectiveId: String,
        now: Long,
        evidenceType: String,
        explanation: String?,
        distance: Double?,
        accuracy: Float?,
    ): Int

    @Query("SELECT COUNT(*) FROM quest_objectives WHERE quest_id = :questId AND is_completed = 0")
    suspend fun remainingObjectives(questId: String): Int

    @Query("SELECT COUNT(*) FROM quest_objectives WHERE quest_id = :questId")
    suspend fun objectiveCount(questId: String): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCompletion(completion: QuestCompletionEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAchievement(achievement: AchievementEntity): Long

    @Query("DELETE FROM quests")
    suspend fun clearQuests(): Int

    @Query("DELETE FROM quest_completions")
    suspend fun clearCompletions(): Int

    @Query("DELETE FROM quest_achievements")
    suspend fun clearAchievements(): Int
}

// ----------------------------------------------------------------------------- discoveries

@Entity(tableName = "discoveries", indices = [Index("created_at")])
data class DiscoveryEntity(
    @PrimaryKey val discovery_id: String,
    /** `lens`, `landmark`, `food`, `translation` or `guide`. */
    val kind: String,
    val title: String,
    val body: String,
    val target_language: String? = null,
    /** Qualitative confidence the analysis itself reported; never a percentage invented here. */
    val uncertainty: String? = null,
    /** `ai_opinion` or `provider_match` — an identification is never presented as geography. */
    val provenance: String = "ai_opinion",
    val place_id: String? = null,
    val place_name: String? = null,
    val place_latitude: Double? = null,
    val place_longitude: Double? = null,
    val notes: String? = null,
    val created_at: Long,
)

@Dao
interface DiscoveryDao {
    @Query("SELECT * FROM discoveries ORDER BY created_at DESC")
    fun observeAll(): Flow<List<DiscoveryEntity>>

    @Query(
        "SELECT * FROM discoveries WHERE title LIKE '%' || :query || '%' " +
            "OR body LIKE '%' || :query || '%' OR notes LIKE '%' || :query || '%' " +
            "ORDER BY created_at DESC",
    )
    fun search(query: String): Flow<List<DiscoveryEntity>>

    @Query("SELECT * FROM discoveries WHERE discovery_id = :id")
    suspend fun byId(id: String): DiscoveryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: DiscoveryEntity)

    @Query("UPDATE discoveries SET notes = :notes WHERE discovery_id = :id")
    suspend fun updateNotes(id: String, notes: String?): Int

    @Query("DELETE FROM discoveries WHERE discovery_id = :id")
    suspend fun delete(id: String): Int

    @Query("DELETE FROM discoveries")
    suspend fun clear(): Int
}

// --------------------------------------------------------------------------------- journal

@Entity(tableName = "journal_entries", indices = [Index("created_at")])
data class JournalEntryEntity(
    @PrimaryKey val entry_id: String,
    val title: String,
    val body: String,
    val created_at: Long,
    val updated_at: Long,
    val trip_id: String? = null,
    /** Comma-separated stable ids; read back whole, so a column is enough. */
    val place_ids: String = "",
    val discovery_ids: String = "",
    val quest_ids: String = "",
    /** AI-written text, kept separate so it can never overwrite what the user wrote. */
    val ai_summary: String? = null,
)

@Dao
interface JournalDao {
    @Query("SELECT * FROM journal_entries ORDER BY created_at DESC")
    fun observeAll(): Flow<List<JournalEntryEntity>>

    @Query(
        "SELECT * FROM journal_entries WHERE title LIKE '%' || :query || '%' " +
            "OR body LIKE '%' || :query || '%' ORDER BY created_at DESC",
    )
    fun search(query: String): Flow<List<JournalEntryEntity>>

    @Query("SELECT * FROM journal_entries WHERE entry_id = :id")
    suspend fun byId(id: String): JournalEntryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: JournalEntryEntity)

    @Query("UPDATE journal_entries SET ai_summary = :summary, updated_at = :now WHERE entry_id = :id")
    suspend fun setAiSummary(id: String, summary: String, now: Long): Int

    @Query("DELETE FROM journal_entries WHERE entry_id = :id")
    suspend fun delete(id: String): Int

    @Query("DELETE FROM journal_entries")
    suspend fun clear(): Int
}

// ------------------------------------------------------------------------------- database

@Database(
    entities = [
        SavedPlaceEntity::class,
        SavedTripEntity::class,
        SavedTripStopEntity::class,
        QuestEntity::class,
        QuestObjectiveEntity::class,
        QuestCompletionEntity::class,
        AchievementEntity::class,
        DiscoveryEntity::class,
        JournalEntryEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class WanderLensDatabase : RoomDatabase() {
    abstract fun savedPlaceDao(): SavedPlaceDao
    abstract fun savedTripDao(): SavedTripDao
    abstract fun questDao(): QuestDao
    abstract fun discoveryDao(): DiscoveryDao
    abstract fun journalDao(): JournalDao

    companion object {
        /** The pre-authentication file name. Kept so a P9 collection is not orphaned. */
        const val NAME = "wanderlens.db"

        @Volatile
        private var instance: WanderLensDatabase? = null

        @Volatile
        private var instanceWorkspace: Workspace? = null

        private val lock = Any()

        /**
         * The one instance for [workspace].
         *
         * Still one open database at a time — a second Room open would double the locks and
         * the memory — but now that instance belongs to a workspace, so account A can never
         * read account B's rows. Switching workspaces closes the previous file (see [close]).
         *
         * This is application-level separation, not encryption against a rooted device.
         */
        fun get(context: Context, workspace: Workspace = Workspace.GUEST): WanderLensDatabase =
            synchronized(lock) {
                val current = instance
                if (current != null && instanceWorkspace == workspace && current.isOpen) {
                    return current
                }
                // A different workspace: close the previous file before opening another.
                if (current != null && current.isOpen) current.close()
                return build(context.applicationContext, workspace).also {
                    instance = it
                    instanceWorkspace = workspace
                }
            }

        /** Close the open database, e.g. on logout before the workspace changes. */
        fun close() {
            synchronized(lock) {
                instance?.takeIf { it.isOpen }?.close()
                instance = null
                instanceWorkspace = null
            }
        }

        private fun build(context: Context, workspace: Workspace): WanderLensDatabase =
            Room.databaseBuilder(context, WanderLensDatabase::class.java, workspace.databaseName)
                .build()
    }
}
