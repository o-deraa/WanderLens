package com.deradoesstuff.wanderlens.core.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.deradoesstuff.wanderlens.core.designsystem.AppThemeMode
import com.deradoesstuff.wanderlens.domain.model.QuestCategory

/**
 * Small on-device preferences: whether onboarding is done, the name shown on the profile and the
 * interests picked during onboarding. Nothing here leaves the device.
 *
 * SharedPreferences is enough for three scalar values, so no new dependency is added.
 */
class UserPrefs internal constructor(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE),
    )

    var onboarded: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDED, false)
        set(value) = prefs.edit { putBoolean(KEY_ONBOARDED, value) }

    var displayName: String
        get() = prefs.getString(KEY_NAME, null)?.takeIf { it.isNotBlank() } ?: DEFAULT_NAME
        set(value) = prefs.edit { putString(KEY_NAME, value.trim().take(MAX_NAME)) }

    var interests: Set<QuestCategory>
        get() = prefs.getStringSet(KEY_INTERESTS, emptySet())
            .orEmpty()
            .mapNotNull { name -> QuestCategory.entries.firstOrNull { it.name == name } }
            .toSet()
        set(value) = prefs.edit { putStringSet(KEY_INTERESTS, value.map { it.name }.toSet()) }

    var themeMode: AppThemeMode
        get() = AppThemeMode.fromWire(prefs.getString(KEY_THEME_MODE, null))
        set(value) = prefs.edit { putString(KEY_THEME_MODE, value.wire) }

    fun clearProfile() = prefs.edit {
        remove(KEY_NAME)
        remove(KEY_INTERESTS)
    }

    companion object {
        const val DEFAULT_NAME = "Traveler"
        const val MAX_NAME = 24
        private const val FILE = "wanderlens_prefs"
        private const val KEY_ONBOARDED = "onboarded"
        private const val KEY_NAME = "display_name"
        private const val KEY_INTERESTS = "interests"
        private const val KEY_THEME_MODE = "theme_mode"
    }
}
