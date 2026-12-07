package com.deradoesstuff.wanderlens.data.quota

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuotaTrackerTest {

    @Test
    fun freshTrackerHasFullBudget() = runBlocking {
        val tracker = QuotaTracker()
        val snapshot = tracker.snapshot()

        assertEquals(0, snapshot.usedCredits)
        assertEquals(QuotaTracker.DAILY_BUDGET_CREDITS, snapshot.remainingCredits)
        assertFalse(snapshot.isExhausted)
        assertFalse(snapshot.isNearLimit)
    }

    @Test
    fun recordingUsageDeductsFromRemainingCredits() = runBlocking {
        val tracker = QuotaTracker()
        assertTrue(tracker.canRequest(1))
        tracker.recordUsage(100)

        val snapshot = tracker.snapshot()
        assertEquals(100, snapshot.usedCredits)
        assertEquals(QuotaTracker.DAILY_BUDGET_CREDITS - 100, snapshot.remainingCredits)
    }

    @Test
    fun warnsWhenReachingWarningThreshold() = runBlocking {
        val tracker = QuotaTracker()
        tracker.recordUsage(QuotaTracker.WARNING_THRESHOLD_CREDITS)

        val snapshot = tracker.snapshot()
        assertTrue(snapshot.isNearLimit)
        assertFalse(snapshot.isExhausted)
    }

    @Test
    fun blocksRequestsWhenBudgetIsExhausted() = runBlocking {
        val tracker = QuotaTracker()
        tracker.recordUsage(QuotaTracker.DAILY_BUDGET_CREDITS)

        assertFalse(tracker.canRequest(1))
        val snapshot = tracker.snapshot()
        assertTrue(snapshot.isExhausted)
    }

    @Test
    fun concurrentReservationsAreThreadSafe() = runBlocking {
        val tracker = QuotaTracker()
        val jobs = List(50) {
            async(Dispatchers.Default) {
                tracker.recordUsage(1)
            }
        }
        jobs.awaitAll()

        assertEquals(50, tracker.snapshot().usedCredits)
    }
}
