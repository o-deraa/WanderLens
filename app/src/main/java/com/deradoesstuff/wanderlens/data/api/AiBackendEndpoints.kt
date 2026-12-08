package com.deradoesstuff.wanderlens.data.api

/**
 * Candidate base URLs for the local AI backend.
 *
 * The backend binds to loopback on the developer machine, so the reachable address depends on how
 * the app runs:
 *
 * * **Standard Android Emulator** — `10.0.2.2` is the host machine's loopback.
 * * **Physical device over USB** — `adb reverse tcp:8000 tcp:8000` maps the device's own
 *   `127.0.0.1:8000` to the host, so `http://127.0.0.1:8000/` works.
 *
 * A configured value (Gradle property / `local.properties` / env var `AI_BACKEND_BASE_URL`) always
 * wins and is tried first. Cleartext HTTP is permitted only in debug builds.
 */
object AiBackendEndpoints {

    const val DEFAULT_PORT = 8000

    /** Loopback as seen from the standard emulator. */
    const val EMULATOR_HOST_URL = "http://10.0.2.2:$DEFAULT_PORT/"

    /** Loopback on the device itself, usable with `adb reverse`. */
    const val DEVICE_LOOPBACK_URL = "http://127.0.0.1:$DEFAULT_PORT/"

    /**
     * Ordered candidates. Duplicates and blanks are removed so a configured URL equal to a default
     * is only probed once.
     */
    fun candidates(configured: String): List<String> =
        listOf(configured, EMULATOR_HOST_URL, DEVICE_LOOPBACK_URL)
            .map { normalize(it) }
            .filter { it.isNotBlank() }
            .distinct()

    /**
     * Normalises a base URL to the form Retrofit requires: a scheme, no trailing slash on the host
     * portion, and exactly one trailing `/` so relative paths resolve predictably.
     */
    fun normalize(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val withScheme = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "http://$trimmed"
        }
        return withScheme.trimEnd('/') + "/"
    }

    /** True when the URL points at a loopback/emulator host, i.e. the local development backend. */
    fun isLocal(raw: String): Boolean {
        val normalized = normalize(raw)
        return normalized.startsWith("http://10.0.2.2") ||
            normalized.startsWith("http://127.0.0.1") ||
            normalized.startsWith("http://localhost") ||
            normalized.startsWith("http://[::1]")
    }
}
