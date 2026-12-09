package com.deradoesstuff.wanderlens.domain.model

/**
 * Local Traveler Profile (P9.9).
 *
 * This is a device-local identity, not an account: there is no login, no password, no cloud
 * record and nothing is uploaded to any AI provider. It exists so the planner can default to
 * the user's language and transport mode, and so the profile screen has something to show.
 *
 * Every preference here is a *default*. An explicit setting on a request always wins.
 */
data class TravelerProfile(
    val displayName: String = "",
    val bio: String = "",
    /** File name under the app-private avatar directory; null means "no avatar". */
    val avatarFileName: String? = null,
    val interests: List<QuestCategory> = emptyList(),
    /** BCP-47-ish language name, matching what the backend templates expect. */
    val language: String = DEFAULT_LANGUAGE,
    val transport: TravelMode = TravelMode.WALK,
    /** True once the user has saved anything, so an empty profile is not mistaken for one. */
    val isConfigured: Boolean = false,
) {
    val hasAvatar: Boolean get() = avatarFileName != null

    /** Display name, or an honest neutral label when the user has not set one. */
    val displayTitle: String get() = displayName.ifBlank { "Traveler" }

    companion object {
        const val DEFAULT_LANGUAGE = "English"
        const val MAX_NAME_CHARS = 60
        const val MAX_BIO_CHARS = 500
        const val MAX_INTERESTS = 5

        /** Languages the backend prompts and the on-device guide voices can actually serve. */
        val LANGUAGES = listOf("English", "Indonesian", "Javanese", "Dutch")
    }
}

/**
 * Counts derived from persisted records (P9.9).
 *
 * Nothing here is stored or hardcoded: it is read from the Room tables on every observation,
 * so clearing data empties it for real.
 */
data class TravelerStats(
    val savedTrips: Int = 0,
    val savedPlaces: Int = 0,
    val discoveries: Int = 0,
    val journalEntries: Int = 0,
    val activeQuests: Int = 0,
    val completedQuests: Int = 0,
    val totalXp: Int = 0,
    val level: Int = 1,
    val unlockedAchievements: Int = 0,
) {
    val isEmpty: Boolean
        get() = savedTrips == 0 && savedPlaces == 0 && discoveries == 0 &&
            journalEntries == 0 && activeQuests == 0 && completedQuests == 0
}
