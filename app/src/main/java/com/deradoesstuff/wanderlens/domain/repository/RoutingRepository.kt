package com.deradoesstuff.wanderlens.domain.repository

import com.deradoesstuff.wanderlens.domain.model.GeocodingResult
import com.deradoesstuff.wanderlens.domain.model.Route
import com.deradoesstuff.wanderlens.domain.model.RouteWaypoint
import com.deradoesstuff.wanderlens.domain.model.TravelMode

/**
 * Provider-independent interface for point-to-point and multi-destination routing.
 */
interface RoutingRepository {
    suspend fun calculateRoute(
        waypoints: List<RouteWaypoint>,
        mode: TravelMode = TravelMode.DRIVE,
    ): GeocodingResult<Route>
}
