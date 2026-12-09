package com.deradoesstuff.wanderlens.feature.trips

import com.deradoesstuff.wanderlens.domain.model.DiscoveryKind
import com.deradoesstuff.wanderlens.domain.model.DiscoveryProvenance
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.JournalEntry
import com.deradoesstuff.wanderlens.domain.model.Quest
import com.deradoesstuff.wanderlens.domain.model.QuestCategory
import com.deradoesstuff.wanderlens.domain.model.QuestDifficulty
import com.deradoesstuff.wanderlens.domain.model.QuestStatus
import com.deradoesstuff.wanderlens.domain.model.SavedDiscovery
import com.deradoesstuff.wanderlens.domain.model.SavedPlace
import com.deradoesstuff.wanderlens.domain.model.SavedTrip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The unified "All" feed (P9.9).
 *
 * These pin the properties that would otherwise silently break: nothing is duplicated, the
 * ordering is newest-first and stable, search spans every category, and the default tab is All.
 */
class CollectionFeedTest {

    private val place = SavedPlace(
        placeId = "p1",
        name = "Taman Sari",
        point = GeoPoint(-7.81, 110.359),
        address = "Yogyakarta",
        savedAtMillis = 500,
    )

    private val discovery = SavedDiscovery(
        discoveryId = "d1",
        kind = DiscoveryKind.GUIDE,
        title = "Kraton guide",
        body = "A palace",
        provenance = DiscoveryProvenance.AI_OPINION,
        createdAtMillis = 700,
    )

    private val journal = JournalEntry(
        entryId = "j1",
        title = "Day one",
        body = "We walked to the temple",
        createdAtMillis = 100,
        updatedAtMillis = 300,
    )

    private val trip = SavedTrip(
        tripId = "t1",
        title = "Yogyakarta day",
        updatedAtMillis = 900,
    )

    private val quest = Quest(
        id = "q1",
        title = "Temple explorer",
        description = "Walk it",
        category = QuestCategory.HISTORY,
        difficulty = QuestDifficulty.EASY,
        status = QuestStatus.COMPLETED,
    )

    private fun state(
        query: String = "",
        tripRows: List<SavedTrip> = listOf(trip),
        placeRows: List<SavedPlace> = listOf(place),
        discoveryRows: List<SavedDiscovery> = listOf(discovery),
        journalRows: List<JournalEntry> = listOf(journal),
        questRows: List<Quest> = listOf(quest),
    ) = TripsUiState(
        query = query,
        trips = tripRows,
        places = placeRows,
        discoveries = discoveryRows,
        journal = journalRows,
        quests = questRows,
    )

    @Test
    fun `All is the default tab`() {
        assertEquals(CollectionTab.ALL, TripsUiState().tab)
    }

    @Test
    fun `the feed includes every category exactly once`() {
        val feed = state().feed

        assertEquals(5, feed.size)
        assertEquals(5, feed.map { it.id }.distinct().size)
        assertEquals(
            listOf("trip", "guide", "place", "journal", "quest").sorted(),
            feed.map { it.kind.name.lowercase() }.sorted(),
        )
    }

    @Test
    fun `the feed is newest first and stable`() {
        val feed = state().feed

        // Trip (900) > guide (700) > place (500) > journal (300) > quest (0, no timestamp).
        assertEquals(listOf("t1", "d1", "p1", "j1"), feed.take(4).map { it.id.substringAfter(":") })
        assertEquals(CollectionItemKind.QUEST, feed.last().kind)
    }

    @Test
    fun `search spans every category`() {
        val feed = state(query = "temple").feed

        // The journal body mentions the temple; the quest title says "Temple explorer".
        assertTrue(feed.any { it.kind == CollectionItemKind.JOURNAL })
        assertTrue(feed.any { it.kind == CollectionItemKind.QUEST })
        assertTrue(feed.none { it.kind == CollectionItemKind.PLACE })
    }

    @Test
    fun `an empty query returns everything`() {
        assertEquals(5, state(query = "").feed.size)
    }

    @Test
    fun `each row points at the record it came from`() {
        val feed = state().feed

        assertEquals("t1", feed.first { it.kind == CollectionItemKind.TRIP }.trip?.tripId)
        assertEquals("p1", feed.first { it.kind == CollectionItemKind.PLACE }.place?.placeId)
        assertEquals("j1", feed.first { it.kind == CollectionItemKind.JOURNAL }.journal?.entryId)
    }

    @Test
    fun `a guide is labelled guide, not discovery`() {
        val guide = state().feed.first { it.discovery != null }
        assertEquals(CollectionItemKind.GUIDE, guide.kind)
    }

    @Test
    fun `an empty collection has no feed rows and says so`() {
        val empty = state(tripRows = emptyList(), placeRows = emptyList(), discoveryRows = emptyList(),
            journalRows = emptyList(), questRows = emptyList())

        assertTrue(empty.feed.isEmpty())
        assertTrue(empty.isEmpty)
        assertTrue(empty.emptyMessage.contains("Nothing saved yet"))
    }

    @Test
    fun `collection updates are reflected because the feed is derived, not stored`() {
        val before = state().feed.size
        val after = state(placeRows = listOf(place, place.copy(placeId = "p2", savedAtMillis = 950))).feed

        assertEquals(before + 1, after.size)
        assertEquals("p2", after.first().id.substringAfter(":"))
    }
}
