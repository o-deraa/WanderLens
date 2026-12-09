package com.deradoesstuff.wanderlens.data.profile

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.deradoesstuff.wanderlens.domain.model.QuestCategory
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import com.deradoesstuff.wanderlens.domain.model.TravelerProfile
import com.deradoesstuff.wanderlens.domain.repository.TravelerProfileRepository
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Local Traveler Profile store (P9.9).
 *
 * DataStore holds the small fields; the avatar is a file in app-private storage and only its
 * file name is stored here. Both are covered by "clear app data" and gone on uninstall, which
 * is the documented local-data behaviour.
 *
 * Nothing in this class touches a network: the profile is never uploaded anywhere.
 */
private val Context.profileDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "wanderlens_profile",
)

class PreferenceProfileStore(context: Context) : TravelerProfileRepository {

    private val appContext = context.applicationContext
    private val dataStore = appContext.profileDataStore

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
     * untouched, because "reset my name" must never be able to delete someone's trips.
     */
    override suspend fun reset() {
        dataStore.edit { prefs ->
            prefs.clear()
        }
        // The avatar file goes with the profile it belonged to.
        avatarDirectory().listFiles()?.forEach { it.delete() }
    }

    // ------------------------------------------------------------------------- avatar
    /** App-private avatar directory; the file is never shared or exported. */
    fun avatarDirectory(): File = File(appContext.filesDir, AVATAR_DIR).apply { mkdirs() }

    /** Copy [source] into private storage under a stable name, returning the file name. */
    fun saveAvatar(source: File): String? = runCatching {
        val target = File(avatarDirectory(), "avatar.jpg")
        source.copyTo(target, overwrite = true)
        target.name
    }.getOrNull()

    fun avatarFile(fileName: String?): File? =
        fileName?.let { name -> File(avatarDirectory(), name).takeIf { it.exists() } }

    companion object {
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
