package com.deradoesstuff.wanderlens.feature.explore

import com.deradoesstuff.wanderlens.core.location.LocationAvailability
import com.deradoesstuff.wanderlens.core.location.LocationProvider
import com.deradoesstuff.wanderlens.core.location.LocationUpdate
import com.deradoesstuff.wanderlens.core.map.MapStyle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The layer switch only has to change one thing — the style URL — because camera, pin, user dot
 * and follow mode live in the ViewModel and are untouched by a style change.
 */
class ExploreViewModelStyleTest {

    private class FakeLocationProvider : LocationProvider {
        override fun availability(): LocationAvailability = LocationAvailability.Available
        override fun locationUpdates(): Flow<LocationUpdate> = emptyFlow()
    }

    private fun viewModel(apiKey: String? = null) =
        ExploreViewModel(FakeLocationProvider(), apiKey)

    @Test
    fun startsOnTheDefaultLayer() {
        val vm = viewModel()

        assertEquals(MapStyle.DEFAULT, vm.mapLayer.value.selected)
        assertEquals(MapStyle.LIBERTY_STYLE_URL, vm.styleUrl.value)
    }

    @Test
    fun satelliteCannotBeSelectedWithoutAKey() {
        val vm = viewModel(apiKey = null)

        vm.selectMapStyle(MapStyle.SATELLITE)

        assertEquals(MapStyle.DEFAULT, vm.mapLayer.value.selected)
        assertEquals(MapStyle.LIBERTY_STYLE_URL, vm.styleUrl.value)
        assertFalse(vm.mapLayer.value.satelliteConfigured)
    }

    @Test
    fun satelliteSelectionChangesTheStyleUrl() {
        val vm = viewModel(apiKey = "abc123")

        vm.selectMapStyle(MapStyle.SATELLITE)

        assertEquals(MapStyle.SATELLITE, vm.mapLayer.value.selected)
        assertEquals(MapStyle.SATELLITE.styleUri("abc123"), vm.styleUrl.value)
        assertTrue(vm.styleUrl.value.contains("api.maptiler.com"))
    }

    @Test
    fun switchingBackRestoresTheLibertyUrl() {
        val vm = viewModel(apiKey = "abc123")

        vm.selectMapStyle(MapStyle.SATELLITE)
        vm.selectMapStyle(MapStyle.DEFAULT)

        assertEquals(MapStyle.DEFAULT, vm.mapLayer.value.selected)
        assertEquals(MapStyle.LIBERTY_STYLE_URL, vm.styleUrl.value)
    }

    @Test
    fun aStyleSwitchKeepsCameraAndSelection() {
        val vm = viewModel(apiKey = "abc123")
        val point = com.deradoesstuff.wanderlens.domain.model.GeoPoint(-7.2575, 112.7521)
        vm.onMapTap(point)
        vm.zoomBy(2.0)
        val cameraBefore = vm.camera.value
        val selectionBefore = vm.selectedPoint.value

        vm.selectMapStyle(MapStyle.SATELLITE)

        assertEquals(cameraBefore, vm.camera.value)
        assertEquals(selectionBefore, vm.selectedPoint.value)
    }
}
