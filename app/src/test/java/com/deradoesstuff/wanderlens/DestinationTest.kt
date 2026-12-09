package com.deradoesstuff.wanderlens
import com.deradoesstuff.wanderlens.core.navigation.Destination
import org.junit.Assert.*
import org.junit.Test
class DestinationTest {
    @Test fun routesAreUnique() { assertEquals(Destination.entries.size, Destination.entries.map { it.route }.distinct().size) }
    @Test fun tabsStartWithExplore() { assertEquals(Destination.EXPLORE, Destination.tabs.first()); assertEquals(5, Destination.tabs.size) }
    @Test fun tabLabelsMatchFigma() {
        assertEquals(listOf("Explore", "Plan", "Lens", "Quests", "Journal"), Destination.tabs.map { it.label })
    }
}
