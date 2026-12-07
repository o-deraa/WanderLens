package com.deradoesstuff.wanderlens.domain.model

/**
 * Starting camera position used while no device location exists (P2.1).
 *
 * This is a *map viewport default*, never a user location. No marker may ever be drawn
 * for this point, and no UI may describe it as "you are here".
 */
object FallbackRegion {
    val SURABAYA: GeoPoint = GeoPoint(-7.2575, 112.7521)
    const val LABEL: String = "Surabaya, Indonesia"
    const val DEFAULT_ZOOM: Double = 12.0
}
