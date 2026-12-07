package com.deradoesstuff.wanderlens.domain.model

/**
 * Travel modes supported by Geoapify Routing API.
 */
enum class TravelMode(val label: String, val apiValue: String) {
    DRIVE("Driving", "drive"),
    WALK("Walking", "walk"),
    BICYCLE("Cycling", "bicycle");
}
