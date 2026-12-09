package com.deradoesstuff.wanderlens.core.navigation

enum class Destination(val route: String, val label: String) {
    // Tab labels follow the Figma nav bar: Explore · Plan · Lens · Quests · Journal.
    EXPLORE("explore", "Explore"), PLANNER("planner", "Plan"), LENS("lens", "Lens"),
    QUEST("quest", "Quests"), TRIPS("trips", "Journal"), PROFILE("profile", "Profile"), GUIDE("guide", "Guide");
    companion object { val tabs = listOf(EXPLORE, PLANNER, LENS, QUEST, TRIPS) }
}
