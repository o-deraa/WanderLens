package com.deradoesstuff.wanderlens.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.deradoesstuff.wanderlens.data.profile.PreferenceProfileStore
import com.deradoesstuff.wanderlens.data.repository.RoomSavedPlaceRepository
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.PlaceCategory
import com.deradoesstuff.wanderlens.domain.model.SavedPlace
import com.deradoesstuff.wanderlens.domain.model.TravelerProfile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Account isolation for local persistence (P10.1).
 *
 * Two accounts on one device must not see each other's trips or profile, and the
 * pre-authentication guest workspace must keep its own rows and its own profile. This is
 * application-level separation, not encryption against a rooted device — stated in the
 * report rather than pretended.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class WorkspaceIsolationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val open = mutableListOf<WanderLensDatabase>()

    @After
    fun tearDown() {
        open.forEach { runCatching { it.close() } }
        open.clear()
    }

    private fun db(): WanderLensDatabase =
        Room.inMemoryDatabaseBuilder(context, WanderLensDatabase::class.java)
            .build()
            .also { open += it }

    private fun place(id: String, name: String) = SavedPlace(
        placeId = id,
        name = name,
        point = GeoPoint(1.0, 2.0),
        category = PlaceCategory.CAFES,
        address = "Somewhere",
        provenance = "provider",
        savedAtMillis = 1L,
    )

    @Test
    fun `workspace names never collide and never derive from an email`() {
        val a = Workspace.of("11111111-1111-1111-1111-111111111111")
        val b = Workspace.of("22222222-2222-2222-2222-222222222222")
        val guest = Workspace.GUEST

        assertNotEquals(a.databaseName, b.databaseName)
        assertNotEquals(a.databaseName, guest.databaseName)
        assertNotEquals(a.profileStoreName, b.profileStoreName)
        assertNotEquals(a.avatarDirectory, b.avatarDirectory)
        // The guest keeps the legacy file names, so P9 data is simply "the guest workspace".
        assertEquals("wanderlens.db", guest.databaseName)
        assertEquals("wanderlens_profile", guest.profileStoreName)
        assertEquals("avatar", guest.avatarDirectory)
    }

    @Test
    fun `two accounts cannot see each other's saved places`() = runTest {
        val accountA = RoomSavedPlaceRepository(db().savedPlaceDao())
        val accountB = RoomSavedPlaceRepository(db().savedPlaceDao())

        accountA.save(place("p1", "A's cafe"))

        assertEquals(1, accountA.observeSaved().first().size)
        assertTrue(accountB.observeSaved().first().isEmpty())
    }

    @Test
    fun `legacy guest rows survive an account being created`() = runTest {
        val guest = RoomSavedPlaceRepository(db().savedPlaceDao())
        guest.save(place("legacy", "Saved before sign-in"))

        // A new account gets its own empty database; nothing is migrated or deleted.
        val account = RoomSavedPlaceRepository(db().savedPlaceDao())

        assertEquals(1, guest.observeSaved().first().size)
        assertTrue(account.observeSaved().first().isEmpty())
        assertEquals("legacy", guest.observeSaved().first().first().placeId)
    }

    @Test
    fun `profiles are isolated per workspace`() = runTest {
        val guestStore = PreferenceProfileStore(context, Workspace.GUEST)
        val accountStore = PreferenceProfileStore(context, Workspace.of("uuid-profile"))

        guestStore.save(TravelerProfile(displayName = "Guest Name"))
        accountStore.save(TravelerProfile(displayName = "Account Name"))

        assertEquals("Guest Name", guestStore.observeProfile().first().displayName)
        assertEquals("Account Name", accountStore.observeProfile().first().displayName)
    }

    @Test
    fun `resetting an account profile leaves the guest profile untouched`() = runTest {
        val guestStore = PreferenceProfileStore(context, Workspace.GUEST)
        val accountStore = PreferenceProfileStore(context, Workspace.of("uuid-reset"))
        guestStore.save(TravelerProfile(displayName = "Guest Name"))
        accountStore.save(TravelerProfile(displayName = "Account Name"))

        accountStore.reset()

        assertEquals("Guest Name", guestStore.observeProfile().first().displayName)
        assertFalse(accountStore.observeProfile().first().isConfigured)
    }

    @Test
    fun `avatar directories are separate files`() {
        val guest = PreferenceProfileStore(context, Workspace.GUEST).avatarDirectory()
        val account = PreferenceProfileStore(context, Workspace.of("uuid-avatar")).avatarDirectory()

        assertNotEquals(guest.absolutePath, account.absolutePath)
    }
}
