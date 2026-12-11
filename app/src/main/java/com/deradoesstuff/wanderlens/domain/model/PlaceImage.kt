package com.deradoesstuff.wanderlens.domain.model

/**
 * A picture attached to a place, plus the provenance needed to display it honestly.
 *
 * One model for every screen: Explore map markers, nearby cards, place details, quest cards and
 * the collection feed all consume this. Separate per-screen image models would let one of them
 * forget [attribution] or claim a representative image is a photo of the place.
 */
data class PlaceImage(
    val url: String,
    val thumbnailUrl: String = url,
    val source: ImageSource = ImageSource.UNKNOWN,
    /** Credit line, e.g. "Photo: Bahnfrend / Wikimedia Commons (CC BY-SA 4.0)". */
    val attribution: String = "",
    /** Canonical licence URL or short name. Empty when unknown. */
    val license: String = "",
    /** The place this image was resolved for. Empty for generic representative art. */
    val placeId: String = "",
    val kind: ImageKind = ImageKind.UNKNOWN,
) {
    val isUsable: Boolean get() = url.isNotBlank() && kind != ImageKind.UNKNOWN
}

/** Where the bytes came from. Never a search engine, never a scrape. */
enum class ImageSource(val label: String) {
    /** A photo field the place provider itself returned. */
    PROVIDER("Provider"),

    /** Wikimedia Commons, resolved through the public API. */
    WIKIMEDIA_COMMONS("Wikimedia Commons"),

    /** Wikipedia article thumbnail for the resolved article. */
    WIKIPEDIA("Wikipedia"),

    /** Bundled illustration, used only when nothing real was found. */
    BUNDLED("Illustration"),

    UNKNOWN("");
}

/**
 * Whether this image actually depicts the place.
 *
 * [PLACE_PHOTO] is a photograph of the destination; [REPRESENTATIVE] is category artwork standing
 * in for it. The distinction is rendered, never collapsed: a representative image must not read
 * as evidence that the user is somewhere or that a destination looks like this.
 */
enum class ImageKind(val label: String) {
    PLACE_PHOTO("photo"),
    REPRESENTATIVE("illustration"),
    UNKNOWN("");
}
