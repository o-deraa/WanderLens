package com.deradoesstuff.wanderlens.domain.model

/**
 * Travel modes supported by Geoapify Routing API.
 */
enum class TravelMode(val label: String, val apiValue: String, val routable: Boolean = true) {
    DRIVE("Driving", "drive"),
    WALK("Walking", "walk"),
    BICYCLE("Cycling", "bicycle"),
    TRANSIT("Transit", "transit", routable = false);

    companion object {
        val routableModes: List<TravelMode> = entries.filter { it.routable }
    }
}
