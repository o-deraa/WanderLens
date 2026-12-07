package com.deradoesstuff.wanderlens.core.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapStyleTest {

    private val key = "abc123"

    // --- Layer URLs -------------------------------------------------------------------------

    @Test
    fun defaultLayerLoadsWithoutAKey() {
        assertEquals(MapStyle.LIBERTY_STYLE_URL, MapStyle.DEFAULT.styleUri(null))
        assertEquals(MapStyle.LIBERTY_STYLE_URL, MapStyle.DEFAULT.styleUri(""))
        assertFalse(MapStyle.DEFAULT.requiresApiKey)
    }

    @Test
    fun satelliteLayerAppendsTheKeyToTheMapTilerEndpoint() {
        assertEquals(
            "https://api.maptiler.com/maps/satellite/style.json?key=abc123",
            MapStyle.SATELLITE.styleUri(key),
        )
        assertTrue(MapStyle.SATELLITE.requiresApiKey)
    }

    @Test
    fun satelliteLayerIsUnloadableWithoutAUsableKey() {
        assertNull(MapStyle.SATELLITE.styleUri(null))
        assertNull(MapStyle.SATELLITE.styleUri(""))
        assertNull(MapStyle.SATELLITE.styleUri("   "))
    }

    @Test
    fun satelliteKeyIsTrimmed() {
        assertEquals(
            MapStyle.SATELLITE.styleUri(key),
            MapStyle.SATELLITE.styleUri("  $key  "),
        )
    }

    @Test
    fun theTwoLayersUseDifferentUrls() {
        assertNotEquals(MapStyle.DEFAULT.styleUri(null), MapStyle.SATELLITE.styleUri(key))
    }

    @Test
    fun urlOrDefaultNeverFails() {
        assertEquals(MapStyle.LIBERTY_STYLE_URL, MapStyle.SATELLITE.urlOrDefault(null))
        assertEquals(MapStyle.SATELLITE.styleUri(key), MapStyle.SATELLITE.urlOrDefault(key))
    }

    // --- Availability and resolution ---------------------------------------------------------

    @Test
    fun satelliteIsOnlyAvailableWithAKey() {
        assertEquals(listOf(MapStyle.DEFAULT), MapStyle.available(null))
        assertEquals(listOf(MapStyle.DEFAULT, MapStyle.SATELLITE), MapStyle.available(key))
    }

    @Test
    fun resolveFallsBackToDefaultWhenTheKeyIsMissing() {
        assertEquals(MapStyle.DEFAULT, MapStyle.resolve(MapStyle.SATELLITE, null))
        assertEquals(MapStyle.SATELLITE, MapStyle.resolve(MapStyle.SATELLITE, key))
        assertEquals(MapStyle.DEFAULT, MapStyle.resolve(MapStyle.DEFAULT, key))
    }

    // --- Attribution ------------------------------------------------------------------------

    @Test
    fun eachLayerCarriesItsOwnProviderAttribution() {
        assertTrue(MapStyle.DEFAULT.attribution.contains("OpenFreeMap"))
        assertTrue(MapStyle.DEFAULT.attribution.contains("OpenStreetMap"))

        assertTrue(MapStyle.SATELLITE.attribution.contains("MapTiler"))
        assertTrue(MapStyle.SATELLITE.attribution.contains("OpenStreetMap"))
        assertFalse(
            "The OpenFreeMap attribution must not survive a switch to satellite",
            MapStyle.SATELLITE.attribution.contains("OpenFreeMap"),
        )
    }

    // --- Switcher state ---------------------------------------------------------------------

    @Test
    fun initialStateSelectsDefaultAndDisablesSatelliteWithoutAKey() {
        val state = MapLayerState.forApiKey(null)

        assertEquals(MapStyle.DEFAULT, state.selected)
        assertFalse(state.satelliteConfigured)
        assertFalse(state.isEnabled(MapStyle.SATELLITE))
        assertTrue(state.isEnabled(MapStyle.DEFAULT))
        assertEquals(MapStyle.DEFAULT.attribution, state.attribution)
    }

    @Test
    fun initialStateEnablesSatelliteWhenAKeyExists() {
        val state = MapLayerState.forApiKey(key)

        assertTrue(state.satelliteConfigured)
        assertEquals(listOf(MapStyle.DEFAULT, MapStyle.SATELLITE), state.available)
    }

    @Test
    fun selectingSatelliteSwitchesAttributionAndLoadingMessage() {
        val state = MapLayerState.forApiKey(key).select(MapStyle.SATELLITE)

        assertEquals(MapStyle.SATELLITE, state.selected)
        assertEquals(MapStyle.SATELLITE.attribution, state.attribution)
        assertEquals(MapStyle.SATELLITE.loadingMessage, state.loadingMessage)
    }

    @Test
    fun selectingAnUnavailableLayerChangesNothing() {
        val state = MapLayerState.forApiKey(null)

        assertEquals(state, state.select(MapStyle.SATELLITE))
    }

    @Test
    fun selectingTheCurrentLayerIsIdempotent() {
        val state = MapLayerState.forApiKey(key).select(MapStyle.SATELLITE)

        assertEquals(state, state.select(MapStyle.SATELLITE))
    }

    @Test
    fun switchingBackToDefaultIsAlwaysAllowed() {
        val satellite = MapLayerState.forApiKey(key).select(MapStyle.SATELLITE)

        val back = satellite.select(MapStyle.DEFAULT)

        assertEquals(MapStyle.DEFAULT, back.selected)
        assertEquals(MapStyle.DEFAULT.attribution, back.attribution)
    }
}
