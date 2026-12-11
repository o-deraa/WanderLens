package com.deradoesstuff.wanderlens.domain.repository

import com.deradoesstuff.wanderlens.domain.model.PlaceImage

/**
 * Resolves a picture for a place.
 *
 * Returns `null` when no image could be established reliably — that is a success case, not an
 * error: callers then draw their own placeholder. It never invents a URL, never searches an
 * image engine, and never sends the user's coordinates or account id to the provider.
 */
interface PlaceImageRepository {
    suspend fun imageFor(placeId: String, name: String, city: String? = null): PlaceImage?
}
