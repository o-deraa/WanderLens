package com.deradoesstuff.wanderlens.core.map

/**
 * Selectable base-map layer.
 *
 * A layer owns three things the UI and the map host must agree on: the style URL, the attribution
 * that provider requires, and whether an API key is needed. Everything here is pure, so the
 * switching rules are unit-tested instead of being discovered at runtime.
 *
 * P2.3.1 deliberately ships exactly two layers — Default and Satellite. Hybrid, terrain and any
 * other layer are out of scope.
 */
enum class MapStyle(
    val label: String,
    /** Provider-mandated attribution, shown whenever this layer is the active one. */
    val attribution: String,
    /** Official copyright & attribution link required by provider terms. */
    val copyrightUrl: String,
    /** Message shown while this layer's style is being fetched. */
    val loadingMessage: String,
    val requiresApiKey: Boolean,
) {

    /** OpenFreeMap Liberty (decision D03). No key, no registration. */
    DEFAULT(
        label = "Default",
        attribution = "Map data: OpenFreeMap © OpenMapTiles · © OpenStreetMap contributors",
        copyrightUrl = "https://openfreemap.org/",
        loadingMessage = "Fetching the OpenFreeMap Liberty style.",
        requiresApiKey = false,
    ),

    /**
     * MapTiler satellite imagery. The key is supplied as the `key` query parameter of the style
     * URL, which is how MapTiler's style endpoint is designed to be used.
     */
    SATELLITE(
        label = "Satellite",
        attribution = "Imagery: © MapTiler © Maxar · © OpenStreetMap contributors",
        copyrightUrl = "https://www.maptiler.com/copyright/",
        loadingMessage = "Fetching MapTiler satellite imagery.",
        requiresApiKey = true,
    ),
    ;

    /**
     * Style URL for this layer, or `null` when it needs an API key that was not supplied.
     *
     * `null` is the signal the UI uses to disable the layer instead of requesting a style that
     * would fail at runtime — a missing key must never break the Default map.
     */
    fun styleUri(apiKey: String?): String? = when (this) {
        DEFAULT -> LIBERTY_STYLE_URL
        SATELLITE -> apiKey?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { "$MAPTILER_SATELLITE_STYLE_URL?key=$it" }
    }

    /** [styleUri] with a guaranteed non-null result: an unusable layer degrades to Default. */
    fun urlOrDefault(apiKey: String?): String = styleUri(apiKey) ?: LIBERTY_STYLE_URL

    companion object {
        /** OpenFreeMap Liberty style. No API key is involved. */
        const val LIBERTY_STYLE_URL: String = "https://tiles.openfreemap.org/styles/liberty"

        /** MapTiler satellite style endpoint; a `key` query parameter is appended. */
        const val MAPTILER_SATELLITE_STYLE_URL: String =
            "https://api.maptiler.com/maps/satellite/style.json"

        /** Layers that can actually be loaded with the given key. Default is always included. */
        fun available(apiKey: String?): List<MapStyle> = entries.filter { it.styleUri(apiKey) != null }

        /** Maps [requested] to something loadable, falling back to [DEFAULT]. */
        fun resolve(requested: MapStyle, apiKey: String?): MapStyle =
            if (requested.styleUri(apiKey) != null) requested else DEFAULT
    }
}

/**
 * Pure snapshot of the layer switcher: which layer is current and which ones can be selected.
 *
 * Kept free of Compose and of the map SDK so the switching rules can be tested directly.
 */
data class MapLayerState(
    val selected: MapStyle = MapStyle.DEFAULT,
    val available: List<MapStyle> = listOf(MapStyle.DEFAULT),
) {

    /** True when a MapTiler key was supplied, i.e. the Satellite entry is selectable. */
    val satelliteConfigured: Boolean get() = MapStyle.SATELLITE in available

    /** Attribution of the *active* layer, so the panel never shows the wrong provider. */
    val attribution: String get() = selected.attribution

    /** Copyright details URL for the *active* layer. */
    val copyrightUrl: String get() = selected.copyrightUrl

    val loadingMessage: String get() = selected.loadingMessage

    fun isEnabled(style: MapStyle): Boolean = style in available

    /**
     * Selects [style] only when it is loadable. An unavailable layer never becomes current, so a
     * missing key cannot leave the screen pointing at a style that will not load.
     */
    fun select(style: MapStyle): MapLayerState =
        if (isEnabled(style)) copy(selected = style) else this

    companion object {
        fun forApiKey(apiKey: String?): MapLayerState = MapLayerState(
            selected = MapStyle.DEFAULT,
            available = MapStyle.available(apiKey),
        )
    }
}
