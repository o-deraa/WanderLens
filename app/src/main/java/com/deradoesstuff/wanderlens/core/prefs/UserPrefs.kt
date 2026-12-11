package com.deradoesstuff.wanderlens.core.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.deradoesstuff.wanderlens.core.designsystem.AppThemeMode
import com.deradoesstuff.wanderlens.domain.model.QuestCategory

/**
 * Small on-device preferences: whether onboarding is done, the name shown on the profile, the
 * interests picked during onboarding and the city the user chose. Nothing here leaves the device.
 *
 * SharedPreferences is enough for a handful of scalar values, so no new dependency is added.
 */
data class HomeCity(val label: String, val latitude: Double, val longitude: Double)

class UserPrefs internal constructor(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE),
    )

    var onboarded: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDED, false)
        set(value) = prefs.edit { putBoolean(KEY_ONBOARDED, value) }

    /**
     * True once the user has been shown the system location prompt at least once.
     *
     * Needed to tell an *early* denial (the OS may ask again) from a *permanent* one (it will
     * not), because `shouldShowRequestPermissionRationale` is false in both the never-asked and
     * the permanently-denied case.
     */
    var locationRequested: Boolean
        get() = prefs.getBoolean(KEY_LOCATION_REQUESTED, false)
        set(value) = prefs.edit { putBoolean(KEY_LOCATION_REQUESTED, value) }

    var displayName: String
        get() = prefs.getString(KEY_NAME, null)?.takeIf { it.isNotBlank() } ?: DEFAULT_NAME
        set(value) = prefs.edit { putString(KEY_NAME, value.trim().take(MAX_NAME)) }

    /**
     * The city the user chose during onboarding, or null when they never picked one.
     *
     * Null is meaningful: the map then opens on the disclosed default region, which is not a
     * claim about where the user is. It is a viewport, never a location.
     */
    var homeCity: HomeCity?
        get() {
            val label = prefs.getString(KEY_CITY_LABEL, null)?.takeIf { it.isNotBlank() }
                ?: return null
            // Stored as text: Float would quantise the coordinates, and a viewport that drifts
            // by metres is a bug nobody would ever find.
            val lat = prefs.getString(KEY_CITY_LAT, null)?.toDoubleOrNull() ?: return null
            val lon = prefs.getString(KEY_CITY_LON, null)?.toDoubleOrNull() ?: return null
            return HomeCity(label = label, latitude = lat, longitude = lon)
        }
        set(value) = prefs.edit {
            if (value == null) {
                remove(KEY_CITY_LABEL)
                remove(KEY_CITY_LAT)
                remove(KEY_CITY_LON)
            } else {
                putString(KEY_CITY_LABEL, value.label)
                putString(KEY_CITY_LAT, value.latitude.toString())
                putString(KEY_CITY_LON, value.longitude.toString())
            }
        }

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
    private const val KEY_LOCATION_REQUESTED = "location_requested"
        private const val KEY_NAME = "display_name"
        private const val KEY_INTERESTS = "interests"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_CITY_LABEL = "home_city_label"
        private const val KEY_CITY_LAT = "home_city_lat"
        private const val KEY_CITY_LON = "home_city_lon"
    }
}
