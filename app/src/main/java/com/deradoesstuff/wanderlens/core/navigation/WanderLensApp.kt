package com.deradoesstuff.wanderlens.core.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.deradoesstuff.wanderlens.core.designsystem.FeatureScreen
import com.deradoesstuff.wanderlens.feature.explore.ExploreScreen
import com.deradoesstuff.wanderlens.feature.planner.PlannerScreen
import com.deradoesstuff.wanderlens.domain.model.Place

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WanderLensApp() {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route ?: Destination.EXPLORE.route
    val selected = Destination.entries.firstOrNull { it.route == route } ?: Destination.EXPLORE

    // One-shot "focus this place on the map" request, raised by Planner and consumed by
    // Explore. Held here so the Planner's own state survives the tab switch.
    var exploreRequest by remember { mutableStateOf<ExploreRequest?>(null) }
    // One-shot "show this itinerary route" request, same contract.
    var itineraryRequest by remember { mutableStateOf<ItineraryMapRequest?>(null) }
    var requestSeq by remember { mutableLongStateOf(0L) }

    fun open(d: Destination) {
        nav.navigate(d.route) { launchSingleTop = true }
    }

    /** Switch tabs while keeping each destination's saved state (draft, transcript). */
    fun openTab(d: Destination) {
        nav.navigate(d.route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    // Explore is map-first: the top app bar would only duplicate space the map can use, so it is
    // dropped there and its Profile action moves into the Explore overlay row.
    val showTopBar = selected != Destination.EXPLORE

    Scaffold(
        topBar = {
            if (showTopBar) {
                TopAppBar(
                    title = { Text(selected.label) },
                    navigationIcon = {
                        if (selected !in Destination.tabs) {
                            IconButton(onClick = { nav.popBackStack() }) {
                                Icon(Icons.Default.ArrowBack, "Back")
                            }
                        }
                    },
                    actions = {
                        if (selected in Destination.tabs) {
                            IconButton(onClick = { open(Destination.PROFILE) }) {
                                Icon(Icons.Default.Person, "Profile")
                            }
                        }
                    },
                )
            }
        },
        bottomBar = {
            if (selected in Destination.tabs) {
                NavigationBar {
                    Destination.tabs.forEach { d ->
                        NavigationBarItem(
                            selected = selected == d,
                            onClick = {
                                nav.navigate(d.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = when (d) {
                                        Destination.EXPLORE -> Icons.Default.Search
                                        Destination.PLANNER -> Icons.Default.List
                                        Destination.LENS -> Icons.Default.AddCircle
                                        Destination.QUEST -> Icons.Default.Star
                                        else -> Icons.Default.Favorite
                                    },
                                    contentDescription = null,
                                )
                            },
                            label = { Text(d.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = Destination.EXPLORE.route,
            modifier = Modifier.padding(padding),
        ) {
            composable(Destination.EXPLORE.route) {
                ExploreScreen(
                    onPlanner = { open(Destination.PLANNER) },
                    onGuide = { open(Destination.GUIDE) },
                    onProfile = { open(Destination.PROFILE) },
                    focusRequest = exploreRequest,
                    onFocusConsumed = { exploreRequest = null },
                    itineraryRequest = itineraryRequest,
                    onItineraryConsumed = { itineraryRequest = null },
                    onReturnToTrip = { openTab(Destination.PLANNER) },
                )
            }
            composable(Destination.PLANNER.route) {
                // P5.2–P5.6: grounded assistant, Smart Explore and the Trip surface.
                PlannerScreen(
                    onViewPlaceOnMap = { place ->
                        exploreRequest = ExploreRequest(
                            place = Place(
                                id = place.placeId,
                                name = place.name,
                                formattedAddress = place.formattedAddress,
                                point = place.point,
                                city = place.city,
                                district = place.district,
                                country = place.country,
                            ),
                            id = ++requestSeq,
                        )
                        // Switch tabs without popping, so Planner state is preserved.
                        openTab(Destination.EXPLORE)
                    },
                    onViewRoute = { overlay ->
                        itineraryRequest = ItineraryMapRequest(overlay, ++requestSeq)
                        openTab(Destination.EXPLORE)
                    },
                )
            }
            composable(Destination.LENS.route) {
                FeatureScreen("Discover with your camera", "P6 · Travel Lens", "Camera and image analysis are not connected yet.")
            }
            composable(Destination.QUEST.route) {
                FeatureScreen("Adventure mode", "P8 · Side Quest", "Location-based missions will appear here.")
            }
            composable(Destination.TRIPS.route) {
                FeatureScreen("Your journeys", "P9 · Travel Collection", "Saved trips and discoveries will appear here.")
            }
            composable(Destination.PROFILE.route) {
                FeatureScreen("Travel profile", "P9 · Preferences", "Travel preferences will be stored locally in a later phase.")
            }
            composable(Destination.GUIDE.route) {
                FeatureScreen("Your local guide", "P7 · Tour Guide", "Destination stories will appear here.")
            }
        }
    }
}
