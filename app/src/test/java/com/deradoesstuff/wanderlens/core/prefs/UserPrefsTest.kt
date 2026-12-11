package com.deradoesstuff.wanderlens.core.prefs

import android.content.SharedPreferences
import com.deradoesstuff.wanderlens.domain.model.QuestCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UserPrefsTest {

    @Test
    fun `defaults are safe before onboarding`() {
        val prefs = UserPrefs(InMemorySharedPreferences())

        assertFalse(prefs.onboarded)
        assertEquals(UserPrefs.DEFAULT_NAME, prefs.displayName)
        assertTrue(prefs.interests.isEmpty())
    }

    @Test
    fun `display name trims, falls back when blank, and caps length`() {
        val prefs = UserPrefs(InMemorySharedPreferences())

        prefs.displayName = "   "
        assertEquals(UserPrefs.DEFAULT_NAME, prefs.displayName)

        prefs.displayName = "  Sakti Sadhana  "
        assertEquals("Sakti Sadhana", prefs.displayName)

        prefs.displayName = "A".repeat(40)
        assertEquals(UserPrefs.MAX_NAME, prefs.displayName.length)
    }

    @Test
    fun `interests persist categories and ignore unknown entries`() {
        val storage = InMemorySharedPreferences()
        val prefs = UserPrefs(storage)

        val selected = setOf(QuestCategory.CULINARY, QuestCategory.HISTORY)
        prefs.interests = selected
        assertEquals(selected, prefs.interests)

        storage.edit().putStringSet("interests", setOf("NATURE", "UNKNOWN_CATEGORY")).apply()
        assertEquals(setOf(QuestCategory.NATURE), prefs.interests)
    }

    @Test
    fun `clearProfile resets name and interests while preserving onboarded flag`() {
        val prefs = UserPrefs(InMemorySharedPreferences())
        prefs.onboarded = true
        prefs.displayName = "Sakti"
        prefs.interests = setOf(QuestCategory.HISTORY, QuestCategory.NATURE)

        prefs.clearProfile()

        assertTrue(prefs.onboarded)
        assertEquals(UserPrefs.DEFAULT_NAME, prefs.displayName)
        assertTrue(prefs.interests.isEmpty())
    }

    @Test
    fun `themeMode defaults to SYSTEM and persists Light or Dark`() {
        val prefs = UserPrefs(InMemorySharedPreferences())
        assertEquals(com.deradoesstuff.wanderlens.core.designsystem.AppThemeMode.SYSTEM, prefs.themeMode)

        prefs.themeMode = com.deradoesstuff.wanderlens.core.designsystem.AppThemeMode.DARK
        assertEquals(com.deradoesstuff.wanderlens.core.designsystem.AppThemeMode.DARK, prefs.themeMode)

        prefs.themeMode = com.deradoesstuff.wanderlens.core.designsystem.AppThemeMode.LIGHT
        assertEquals(com.deradoesstuff.wanderlens.core.designsystem.AppThemeMode.LIGHT, prefs.themeMode)
    }

    @Test
    fun `home city round-trips and clears back to null`() {
        val prefs = UserPrefs(InMemorySharedPreferences())

        assertNull(prefs.homeCity)
        prefs.homeCity = HomeCity("Bandung", -6.9147, 107.6098)

        // A picked city is a viewport, so the label and both coordinates must survive exactly.
        assertEquals("Bandung", prefs.homeCity?.label)
        assertEquals(-6.9147, prefs.homeCity!!.latitude, 1e-6)
        assertEquals(107.6098, prefs.homeCity!!.longitude, 1e-6)

        prefs.homeCity = null
        assertNull(prefs.homeCity)
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val data = mutableMapOf<String, Any?>()

        override fun getAll(): Map<String, *> = data.toMap()
        override fun getString(key: String, defValue: String?): String? = data[key] as? String ?: defValue

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? =
            (data[key] as? Set<String>)?.toSet() ?: defValues

        override fun getInt(key: String, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun contains(key: String): Boolean = data.containsKey(key)

        override fun edit(): SharedPreferences.Editor = Editor(data)

        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit

        private class Editor(private val target: MutableMap<String, Any?>) : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private var clearAll = false

            override fun putString(key: String, value: String?): SharedPreferences.Editor = apply {
                pending[key] = value
            }

            override fun putStringSet(key: String, values: Set<String>?): SharedPreferences.Editor = apply {
                pending[key] = values?.toSet()
            }

            override fun putInt(key: String, value: Int): SharedPreferences.Editor = apply {
                pending[key] = value
            }

            override fun putLong(key: String, value: Long): SharedPreferences.Editor = apply {
                pending[key] = value
            }

            override fun putFloat(key: String, value: Float): SharedPreferences.Editor = apply {
                pending[key] = value
            }

            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = apply {
                pending[key] = value
            }

            override fun remove(key: String): SharedPreferences.Editor = apply {
                pending[key] = null
            }

            override fun clear(): SharedPreferences.Editor = apply {
                clearAll = true
            }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                if (clearAll) target.clear()
                pending.forEach { (k, v) ->
                    if (v == null) target.remove(k) else target[k] = v
                }
            }
        }
    }
}
