package com.deradoesstuff.wanderlens.core.navigation

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.*
import com.deradoesstuff.wanderlens.feature.explore.ExploreScreen
import com.deradoesstuff.wanderlens.core.designsystem.FeatureScreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WanderLensApp() {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route ?: Destination.EXPLORE.route
    val selected = Destination.entries.firstOrNull { it.route == route } ?: Destination.EXPLORE
    fun open(d: Destination) { nav.navigate(d.route) { launchSingleTop = true } }
    Scaffold(topBar = { TopAppBar(title = { Text(if (selected == Destination.EXPLORE) "WanderLens" else selected.label) },
        navigationIcon = { if (selected !in Destination.tabs) IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.Default.ArrowBack, "Back") } },
        actions = { if (selected in Destination.tabs) IconButton(onClick = { open(Destination.PROFILE) }) { Icon(Icons.Default.Person, "Profile") } }) },
        bottomBar = { if (selected in Destination.tabs) NavigationBar {
            Destination.tabs.forEach { d -> NavigationBarItem(selected = selected == d, onClick = {
                nav.navigate(d.route) { popUpTo(nav.graph.findStartDestination().id) { saveState = true }; launchSingleTop = true; restoreState = true }
            }, icon = { Icon(when(d) { Destination.EXPLORE -> Icons.Default.Search; Destination.PLANNER -> Icons.Default.List; Destination.LENS -> Icons.Default.AddCircle; Destination.QUEST -> Icons.Default.Star; else -> Icons.Default.Favorite }, null) }, label = { Text(d.label) }) }
        } }) { padding ->
        NavHost(navController = nav, startDestination = Destination.EXPLORE.route, modifier = Modifier.padding(padding)) {
            composable(Destination.EXPLORE.route) { ExploreScreen(onPlanner = { open(Destination.PLANNER) }, onGuide = { open(Destination.GUIDE) }) }
            composable(Destination.PLANNER.route) { FeatureScreen("Plan your adventure", "P5 · AI Adventure Planner", "Personalized itineraries will appear here.") }
            composable(Destination.LENS.route) { FeatureScreen("Discover with your camera", "P6 · Travel Lens", "Camera and image analysis are not connected yet.") }
            composable(Destination.QUEST.route) { FeatureScreen("Adventure mode", "P8 · Side Quest", "Location-based missions will appear here.") }
            composable(Destination.TRIPS.route) { FeatureScreen("Your journeys", "P9 · Travel Collection", "Saved trips and discoveries will appear here.") }
            composable(Destination.PROFILE.route) { FeatureScreen("Travel profile", "P9 · Preferences", "Travel preferences will be stored locally in a later phase.") }
            composable(Destination.GUIDE.route) { FeatureScreen("Your local guide", "P7 · Tour Guide", "Destination stories will appear here.") }
        }
    }
}
