package com.deradoesstuff.wanderlens.data.profile

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.deradoesstuff.wanderlens.data.local.Workspace
import com.deradoesstuff.wanderlens.domain.model.QuestCategory
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import com.deradoesstuff.wanderlens.domain.model.TravelerProfile
import com.deradoesstuff.wanderlens.domain.repository.TravelerProfileRepository
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Local Traveler Profile store (P9.9), now scoped to a [Workspace] (P10.1).
 *
 * DataStore holds the small fields; the avatar is a file in app-private storage and only its
 * file name is stored here. The store file and the avatar directory are both derived from the
 * workspace, so two accounts on one device cannot see each other's profile — and the guest
 * workspace keeps the original names, so the pre-authentication profile stays intact.
 *
 * Nothing in this class touches a network: the profile is never uploaded anywhere.
 */

class PreferenceProfileStore(
    context: Context,
    private val workspace: Workspace = Workspace.GUEST,
) : TravelerProfileRepository {

    private val appContext = context.applicationContext

    /**
     * The DataStore delegate names a single file, so an account store is created directly.
     * One instance per workspace per process — the delegate would otherwise be the only
     * allowed instance for a name.
     */
    /**
     * Guest and account stores are built the same way: an explicit factory keyed by file name.
     * The `by preferencesDataStore` delegate is per-Context and would hand out a second instance
     * for the same file whenever a different Context was used, which is exactly what crashed.
     */
    private val dataStore: DataStore<Preferences> = stores.getOrPut(workspace.profileStoreName) {
        androidx.datastore.preferences.core.PreferenceDataStoreFactory.create(
            produceFile = {
                File(appContext.filesDir, "datastore/${workspace.profileStoreName}.preferences_pb")
            },
            scope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
        )
    }

    override fun observeProfile(): Flow<TravelerProfile> = dataStore.data.map { prefs ->
        TravelerProfile(
            displayName = prefs[KEY_NAME].orEmpty(),
            bio = prefs[KEY_BIO].orEmpty(),
            avatarFileName = prefs[KEY_AVATAR]?.takeIf { it.isNotBlank() },
            interests = prefs[KEY_INTERESTS].orEmpty()
                .split(",")
                .mapNotNull { raw -> QuestCategory.entries.firstOrNull { it.name == raw } },
            language = prefs[KEY_LANGUAGE]?.takeIf { it.isNotBlank() }
                ?: TravelerProfile.DEFAULT_LANGUAGE,
            transport = prefs[KEY_TRANSPORT]
                ?.let { raw -> TravelMode.entries.firstOrNull { it.name == raw } }
                ?: TravelMode.WALK,
            isConfigured = prefs[KEY_CONFIGURED] == "true",
        )
    }

    override suspend fun save(profile: TravelerProfile) {
        dataStore.edit { prefs ->
            prefs[KEY_NAME] = profile.displayName.take(TravelerProfile.MAX_NAME_CHARS)
            prefs[KEY_BIO] = profile.bio.take(TravelerProfile.MAX_BIO_CHARS)
            profile.avatarFileName?.let { prefs[KEY_AVATAR] = it } ?: prefs.remove(KEY_AVATAR)
            prefs[KEY_INTERESTS] = profile.interests
                .take(TravelerProfile.MAX_INTERESTS)
                .joinToString(",") { it.name }
            prefs[KEY_LANGUAGE] = profile.language
            prefs[KEY_TRANSPORT] = profile.transport.name
            // A saved profile is configured, even if every field is blank: the user chose it.
            prefs[KEY_CONFIGURED] = "true"
        }
    }

    /**
     * Reset the profile only.
     *
     * Deliberately narrow: the Travel Collection, quests and journal live in Room and are
     * untouched, because "reset my name" must never be able to delete someone's trips. Scoped
     * to this workspace, so resetting the guest profile cannot touch an account's.
     */
    override suspend fun reset() {
        dataStore.edit { prefs ->
            prefs.clear()
        }
        // The avatar file goes with the profile it belonged to.
        avatarDirectory().listFiles()?.forEach { it.delete() }
    }

    // ------------------------------------------------------------------------- avatar
    /** App-private avatar directory for this workspace; never shared or exported. */
    fun avatarDirectory(): File =
        File(appContext.filesDir, workspace.avatarDirectory).apply { mkdirs() }

    /**
     * Copy [source] into private storage, returning the file name.
     *
     * The name is unique per pick: a constant name would keep the same [File] identity, so the
     * header's image loader would never reload the new photo. The previous avatars are deleted.
     */
    fun saveAvatar(source: File): String? = runCatching {
        val target = File(avatarDirectory(), "avatar_${System.currentTimeMillis()}.jpg")
        source.copyTo(target, overwrite = true)
        avatarDirectory().listFiles()?.filter { it != target }?.forEach { it.delete() }
        target.name
    }.getOrNull()

    fun avatarFile(fileName: String?): File? =
        fileName?.let { name -> File(avatarDirectory(), name).takeIf { it.exists() } }

    companion object {
        /**
         * One DataStore per workspace file, process-wide.
         *
         * DataStore throws if two instances own the same file, and nothing stopped a second
         * caller (WanderLensApp and the profile screen) from constructing one: that crashed the
         * app at launch. Keying the cache by the file name makes the constructor idempotent
         * instead of relying on every caller to remember.
         */
        private val stores = java.util.concurrent.ConcurrentHashMap<String, DataStore<Preferences>>()

        /** Legacy guest directory name. Kept so an existing avatar is not orphaned. */
        const val AVATAR_DIR = "avatar"

        private val KEY_NAME = stringPreferencesKey("display_name")
        private val KEY_BIO = stringPreferencesKey("bio")
        private val KEY_AVATAR = stringPreferencesKey("avatar_file")
        private val KEY_INTERESTS = stringPreferencesKey("interests")
        private val KEY_LANGUAGE = stringPreferencesKey("language")
        private val KEY_TRANSPORT = stringPreferencesKey("transport")
        private val KEY_CONFIGURED = stringPreferencesKey("configured")
    }
}
