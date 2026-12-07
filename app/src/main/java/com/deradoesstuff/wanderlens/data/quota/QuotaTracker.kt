package com.deradoesstuff.wanderlens.data.quota

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "wanderlens_quota_prefs")

/** Current quota state snapshot. */
data class QuotaSnapshot(
    val usedCredits: Int,
    val remainingCredits: Int,
    val dailyBudget: Int = QuotaTracker.DAILY_BUDGET_CREDITS,
    val dateString: String,
    val isNearLimit: Boolean,
    val isExhausted: Boolean,
)

/**
 * Centralized thread-safe credit budget and rate limiter for Rp0 API usage.
 *
 * Estimates daily usage against Geoapify's 3,000 credits/day free limit. Uses a conservative
 * local development budget of 2,500 credits to avoid touching the hard limit.
 */
class QuotaTracker(private val context: Context? = null) {

    private val mutex = Mutex()

    // In-memory fallback when Context is not supplied (e.g., unit tests).
    private var memoryUsedCredits = 0
    private var memoryDateString = currentDateString()

    private var lastRequestTimestamp = 0L

    /** Returns `true` if the local budget has remaining credits and rate limit allows. */
    suspend fun canRequest(estimatedCredits: Int = 1): Boolean = mutex.withLock {
        resetIfNewDay()
        val currentUsed = getUsedCreditsInternal()
        val remaining = (DAILY_BUDGET_CREDITS - currentUsed).coerceAtLeast(0)
        if (remaining < estimatedCredits) return@withLock false

        // Application rate limit: at least 250 ms between requests (4 req/sec max)
        val now = System.currentTimeMillis()
        val elapsed = now - lastRequestTimestamp
        if (elapsed < MIN_REQUEST_INTERVAL_MS) {
            kotlinx.coroutines.delay(MIN_REQUEST_INTERVAL_MS - elapsed)
        }
        lastRequestTimestamp = System.currentTimeMillis()

        true
    }

    /** Records dispatched credit usage. */
    suspend fun recordUsage(credits: Int = 1) = mutex.withLock {
        resetIfNewDay()
        val current = getUsedCreditsInternal()
        val updated = current + credits
        saveUsedCreditsInternal(updated)
    }

    /** Returns a current snapshot of credit consumption. */
    suspend fun snapshot(): QuotaSnapshot = mutex.withLock {
        resetIfNewDay()
        val used = getUsedCreditsInternal()
        val remaining = (DAILY_BUDGET_CREDITS - used).coerceAtLeast(0)
        QuotaSnapshot(
            usedCredits = used,
            remainingCredits = remaining,
            dailyBudget = DAILY_BUDGET_CREDITS,
            dateString = currentDateString(),
            isNearLimit = used >= WARNING_THRESHOLD_CREDITS,
            isExhausted = remaining <= 0,
        )
    }

    private suspend fun resetIfNewDay() {
        val today = currentDateString()
        val savedDate = getSavedDateInternal()
        if (savedDate != today) {
            saveDateAndResetInternal(today)
        }
    }

    private suspend fun getUsedCreditsInternal(): Int {
        val ds = context?.dataStore ?: return memoryUsedCredits
        return ds.data.map { prefs -> prefs[KEY_USED_CREDITS] ?: 0 }.first()
    }

    private suspend fun saveUsedCreditsInternal(used: Int) {
        val ds = context?.dataStore
        if (ds != null) {
            ds.edit { prefs -> prefs[KEY_USED_CREDITS] = used }
        } else {
            memoryUsedCredits = used
        }
    }

    private suspend fun getSavedDateInternal(): String {
        val ds = context?.dataStore ?: return memoryDateString
        return ds.data.map { prefs -> prefs[KEY_DATE_STRING] ?: currentDateString() }.first()
    }

    private suspend fun saveDateAndResetInternal(today: String) {
        val ds = context?.dataStore
        if (ds != null) {
            ds.edit { prefs ->
                prefs[KEY_DATE_STRING] = today
                prefs[KEY_USED_CREDITS] = 0
            }
        } else {
            memoryDateString = today
            memoryUsedCredits = 0
        }
    }

    companion object {
        /** Hard provider limit: 3,000 credits/day. */
        const val PROVIDER_LIMIT_CREDITS = 3_000

        /** Conservative local development budget: 2,500 credits/day. */
        const val DAILY_BUDGET_CREDITS = 2_500

        /** Warning threshold for UI banners: 2,000 credits used. */
        const val WARNING_THRESHOLD_CREDITS = 2_000

        /** Application rate limit: 250 ms minimum interval (4 requests/sec max). */
        const val MIN_REQUEST_INTERVAL_MS = 250L

        private val KEY_USED_CREDITS = intPreferencesKey("quota_used_credits")
        private val KEY_DATE_STRING = stringPreferencesKey("quota_date_string")

        private fun currentDateString(): String =
            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    }
}
