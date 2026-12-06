package com.deradoesstuff.wanderlens.core.navigation

enum class Destination(val route: String, val label: String) {
    EXPLORE("explore", "Explore"), PLANNER("planner", "Planner"), LENS("lens", "Lens"),
    QUEST("quest", "Quest"), TRIPS("trips", "Trips"), PROFILE("profile", "Profile"), GUIDE("guide", "Guide");
    companion object { val tabs = listOf(EXPLORE, PLANNER, LENS, QUEST, TRIPS) }
}
