package com.deradoesstuff.wanderlens.feature.explore

import com.deradoesstuff.wanderlens.core.location.LocationAvailability
import com.deradoesstuff.wanderlens.core.location.LocationProvider
import com.deradoesstuff.wanderlens.core.location.LocationUpdate
import com.deradoesstuff.wanderlens.domain.model.GeocodingResult
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.Place
import com.deradoesstuff.wanderlens.domain.model.PlaceCategory
import com.deradoesstuff.wanderlens.domain.model.Route
import com.deradoesstuff.wanderlens.domain.model.RouteWaypoint
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import com.deradoesstuff.wanderlens.domain.repository.PlaceRepository
import com.deradoesstuff.wanderlens.domain.repository.RoutingRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ExploreViewModelGeospatialTest {

    private val testDispatcher = StandardTestDispatcher()

    private class FakeLocationProvider : LocationProvider {
        override fun availability(): LocationAvailability = LocationAvailability.Available
        override fun locationUpdates(): Flow<LocationUpdate> = flowOf()
    }

    private class FakePlaceRepository : PlaceRepository {
        var searchedQuery: String? = null
        var nearbyCategory: List<String>? = null

        override suspend fun searchPlaces(query: String, biasPoint: GeoPoint?, limit: Int): GeocodingResult<List<Place>> {
            searchedQuery = query
            return GeocodingResult.Success(
                listOf(
                    Place(
                        id = "p1",
                        name = "Surabaya Submarine",
                        formattedAddress = "Jl. Pemuda 39, Surabaya",
                        point = GeoPoint(-7.2655, 112.7508),
                        category = PlaceCategory.TOURISM,
                    ),
                ),
            )
        }

        override suspend fun fullSearch(query: String, biasPoint: GeoPoint?, limit: Int): GeocodingResult<List<Place>> {
            searchedQuery = query
            return GeocodingResult.Success(emptyList())
        }

        override suspend fun reverseGeocode(point: GeoPoint): GeocodingResult<Place> {
            return GeocodingResult.Success(
                Place(
                    id = "rev1",
                    name = "Selected Point",
                    formattedAddress = point.toDisplayString(),
                    point = point,
                ),
            )
        }

        override suspend fun searchNearby(categories: List<String>, center: GeoPoint, radiusMeters: Double, limit: Int): GeocodingResult<List<Place>> {
            nearbyCategory = categories
            return GeocodingResult.Success(
                listOf(
                    Place(
                        id = "nb1",
                        name = "Nearby Food",
                        formattedAddress = "Food Street",
                        point = center,
                        category = PlaceCategory.CATERING,
                    ),
                ),
            )
        }

        override suspend fun getPlaceDetails(placeId: String): GeocodingResult<Place> {
            return GeocodingResult.Success(
                Place(id = placeId, name = "Detailed Place", formattedAddress = "Address", point = GeoPoint(0.0, 0.0)),
            )
        }
    }

    private class FakeRoutingRepository : RoutingRepository {
        override suspend fun calculateRoute(waypoints: List<RouteWaypoint>, mode: TravelMode): GeocodingResult<Route> {
            return GeocodingResult.Success(
                Route(
                    geometry = waypoints.map { it.point },
                    distanceMeters = 1000.0,
                    durationSeconds = 200.0,
                    legs = emptyList(),
                    waypoints = waypoints,
                    travelMode = mode,
                ),
            )
        }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun selectingAPlaceEntersPlaceDetailsSoTheGuideButtonIsReachable() = runTest {
        // The Tour Guide entry point lives in the place-details sheet. A searched place goes
        // straight to PLACE_DETAILS, so the guide button must be reachable from there too —
        // it was missing, which made the button invisible on the normal search flow.
        val vm = ExploreViewModel(locationProvider = FakeLocationProvider())

        vm.selectPlace(
            Place(
                id = "p1",
                name = "Surabaya Submarine",
                formattedAddress = "Jl. Pemuda 39, Surabaya",
                point = GeoPoint(-7.2655, 112.7508),
            ),
        )

        assertEquals(ExploreUiMode.PLACE_DETAILS, vm.uiMode.value)
        assertEquals("Surabaya Submarine", vm.selectedPlace.value?.name)
    }

    @Test
    fun selectCategoryTriggersNearbySearch() = runTest {
        val placeRepo = FakePlaceRepository()
        val vm = ExploreViewModel(
            locationProvider = FakeLocationProvider(),
            placeRepository = placeRepo,
        )

        vm.selectCategory(PlaceCategory.CATERING)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(PlaceCategory.CATERING, vm.selectedCategory.value)
        assertEquals(listOf("catering"), placeRepo.nearbyCategory)
        assertEquals(1, vm.nearbyPlaces.value.size)
    }

    @Test
    fun waypointEditsInvalidatePreviousRoute() = runTest {
        val routingRepo = FakeRoutingRepository()
        val vm = ExploreViewModel(
            locationProvider = FakeLocationProvider(),
            routingRepository = routingRepo,
        )

        vm.setDestination(GeoPoint(-7.2, 112.7), "Dest")
        vm.calculateRoute()
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue(vm.route.value != null)

        // Add stop or change travel mode must clear previous route preview
        vm.setTravelMode(TravelMode.WALK)
        assertNull(vm.route.value)
    }

    @Test
    fun setOriginAndDestinationUpdatesWaypoints() = runTest {
        val vm = ExploreViewModel(locationProvider = FakeLocationProvider())

        vm.setOrigin(GeoPoint(-7.1, 112.6), "Custom Origin")
        vm.setDestination(GeoPoint(-7.3, 112.8), "Custom Dest")

        val wps = vm.waypoints.value
        assertEquals(2, wps.size)
        assertEquals("Custom Origin", wps[0].label)
        assertEquals("Custom Dest", wps[1].label)
    }

    @Test
    fun selectingPlaceOpensPlaceDetailsWithDirectionsReachable() = runTest {
        val vm = ExploreViewModel(locationProvider = FakeLocationProvider())
        val place = Place(
            id = "p1",
            name = "Tunjungan Plaza",
            formattedAddress = "Jl. Basuki Rahmat, Surabaya",
            point = GeoPoint(-7.2616, 112.7398),
        )

        vm.selectPlace(place)
        assertEquals(ExploreUiMode.PLACE_DETAILS, vm.uiMode.value)

        vm.openRoutePlanning()
        assertEquals(ExploreUiMode.ROUTE_PLANNING, vm.uiMode.value)
    }

    @Test
    fun manualMapCoordinateCanOpenRoutePlanning() = runTest {
        val vm = ExploreViewModel(locationProvider = FakeLocationProvider())

        vm.onMapTap(GeoPoint(-7.30, 112.80))
        testDispatcher.scheduler.advanceUntilIdle()

        // A dropped pin must remain a valid destination even with no provider place id.
        vm.openRoutePlanning()
        assertEquals(ExploreUiMode.ROUTE_PLANNING, vm.uiMode.value)
        assertTrue(vm.waypoints.value.size >= 2)
        assertEquals(GeoPoint(-7.30, 112.80), vm.waypoints.value.last().point)
    }

    @Test
    fun swapOriginAndDestinationReversesOrderAndInvalidatesRoute() = runTest {
        val vm = ExploreViewModel(
            locationProvider = FakeLocationProvider(),
            routingRepository = FakeRoutingRepository(),
        )

        vm.setOrigin(GeoPoint(-7.1, 112.6), "Origin A")
        vm.setDestination(GeoPoint(-7.3, 112.8), "Dest B")
        vm.calculateRoute()
        testDispatcher.scheduler.advanceUntilIdle()
        assertTrue(vm.route.value != null)

        vm.swapOriginAndDestination()
        val wps = vm.waypoints.value
        assertEquals("Dest B", wps.first().label)
        assertEquals("Origin A", wps.last().label)
        assertNull(vm.route.value)
    }

    @Test
    fun calculateRouteTransitionsToPreviewAndClearReturnsToExplore() = runTest {
        val vm = ExploreViewModel(
            locationProvider = FakeLocationProvider(),
            routingRepository = FakeRoutingRepository(),
        )

        vm.setOrigin(GeoPoint(-7.1, 112.6), "Origin")
        vm.setDestination(GeoPoint(-7.3, 112.8), "Dest")
        vm.calculateRoute()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(ExploreUiMode.ROUTE_PREVIEW, vm.uiMode.value)

        vm.editRoute()
        assertEquals(ExploreUiMode.ROUTE_PLANNING, vm.uiMode.value)

        vm.clearRoute()
        assertNull(vm.route.value)
    }

    @Test
    fun focusExternalPlaceStaysInExploreModeInsteadOfOpeningRouteFlow() = runTest {
        val vm = ExploreViewModel(locationProvider = FakeLocationProvider())
        vm.openRoutePlanning()
        assertEquals(ExploreUiMode.ROUTE_PLANNING, vm.uiMode.value)

        val place = Place(
            id = "p-ext",
            name = "House of Sampoerna",
            formattedAddress = "Surabaya",
            point = GeoPoint(-7.2306, 112.7342),
        )
        vm.focusExternalPlace(place)

        assertEquals(ExploreUiMode.EXPLORE, vm.uiMode.value)
        assertEquals(place, vm.selectedPlace.value)
    }
}
