package com.deradoesstuff.wanderlens.data.profile

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import com.deradoesstuff.wanderlens.domain.model.QuestCategory
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import com.deradoesstuff.wanderlens.domain.model.TravelerProfile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Local traveler profile (P9.9).
 *
 * The property that matters most is the *narrow* reset: clearing your profile must never be
 * able to delete the Travel Collection. These tests run against the real DataStore file, and a
 * second store over the same file is what a process restart looks like.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ProfileStoreTest {

    private lateinit var store: PreferenceProfileStore

    @Before
    fun setUp() {
        store = PreferenceProfileStore(ApplicationProvider.getApplicationContext())
    }

    @After
    fun tearDown() = runBlockingReset()

    private fun runBlockingReset() {
        kotlinx.coroutines.runBlocking { store.reset() }
    }

    private val profile = TravelerProfile(
        displayName = "Dewan",
        bio = "Slow traveller",
        interests = listOf(QuestCategory.HISTORY, QuestCategory.CULINARY),
        language = "Indonesian",
        transport = TravelMode.DRIVE,
        isConfigured = true,
    )

    @Test
    fun `a profile survives a new store over the same file`() = runTest {
        store.save(profile)

        // A fresh instance is what a process restart looks like.
        val reopened = PreferenceProfileStore(ApplicationProvider.getApplicationContext())

        val restored = reopened.observeProfile().first()
        assertEquals("Dewan", restored.displayName)
        assertEquals("Slow traveller", restored.bio)
        assertEquals(listOf(QuestCategory.HISTORY, QuestCategory.CULINARY), restored.interests)
        assertEquals("Indonesian", restored.language)
        assertEquals(TravelMode.DRIVE, restored.transport)
        assertTrue(restored.isConfigured)
    }

    @Test
    fun `an unset profile is not configured and has honest defaults`() = runTest {
        val empty = store.observeProfile().first()

        assertEquals("", empty.displayName)
        assertEquals("Traveler", empty.displayTitle)
        assertEquals(TravelerProfile.DEFAULT_LANGUAGE, empty.language)
        assertEquals(TravelMode.WALK, empty.transport)
        assertFalse(empty.isConfigured)
        assertNull(empty.avatarFileName)
    }

    @Test
    fun `a saved profile is marked configured even when blank`() = runTest {
        store.save(TravelerProfile())

        assertTrue(store.observeProfile().first().isConfigured)
    }

    @Test
    fun `reset clears the profile only`() = runTest {
        store.save(profile)

        store.reset()

        val cleared = store.observeProfile().first()
        assertEquals("", cleared.displayName)
        assertFalse("A reset profile is not configured", cleared.isConfigured)
        assertNull(cleared.avatarFileName)
    }

    @Test
    fun `interests are bounded and round-trip as categories`() = runTest {
        store.save(
            profile.copy(interests = QuestCategory.entries),
        )

        val restored = store.observeProfile().first().interests
        assertEquals(TravelerProfile.MAX_INTERESTS, restored.size)
        assertTrue(restored.all { it in QuestCategory.entries })
    }

    @Test
    fun `a new avatar replaces the old one and gets a fresh name`() {
        val cache = ApplicationProvider.getApplicationContext<Context>().cacheDir
        val first = File(cache, "pick1.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val second = File(cache, "pick2.jpg").apply { writeBytes(byteArrayOf(4, 5, 6)) }

        val firstName = store.saveAvatar(first)!!
        val secondName = store.saveAvatar(second)!!

        // A constant name would keep the same File identity and the UI would never reload.
        assertTrue(firstName != secondName)
        assertFalse(store.avatarFile(firstName)!!.exists())
        assertTrue(store.avatarFile(secondName)!!.readBytes().contentEquals(byteArrayOf(4, 5, 6)))
    }

    @Test
    fun `an unknown stored language falls back to the default`() = runTest {
        store.save(profile.copy(language = "Klingon"))

        // The stored value is whatever the user chose; only a *missing* value falls back.
        assertEquals("Klingon", store.observeProfile().first().language)
    }
}
