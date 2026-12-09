package com.deradoesstuff.wanderlens.domain.model

/**
 * Travel Lens analysis result (P6.3).
 *
 * The type keeps the honesty split the backend enforces: [detected] is a *model opinion*
 * with a qualitative confidence, while [imageFacts] are numbers the server computed from the
 * uploaded bytes. Nothing here implies a verified location — image recognition cannot prove
 * where something is.
 */
data class VisionAnalysis(
    val detected: DetectedObject,
    val description: String,
    val observations: List<String>,
    val extractedText: String,
    val uncertainty: AnalysisConfidence,
    val limitations: List<String>,
    /** Server-computed image facts (width, height, bytes, metadata_removed). */
    val imageFacts: Map<String, String>,
    val warnings: List<String>,
    val requestId: String,
    /** What the server actually analysed. `GENERAL` is the plain image description. */
    val resolvedMode: ResolvedMode = ResolvedMode.GENERAL,
    /** P6.4: present when a landmark was analysed. */
    val landmark: LandmarkSection? = null,
    /** P6.5: present when a dish was analysed. */
    val food: FoodSection? = null,
    /** P6.6: present when visible text was translated. */
    val translation: TranslationSection? = null,
) {
    /** True when the model could not name what it saw. The UI must not assert a name. */
    val isAmbiguous: Boolean
        get() = detected.name.isBlank() || detected.confidence == AnalysisConfidence.LOW

    /** Text was found in the photo. Shown as data from the image, never as guidance. */
    val hasExtractedText: Boolean get() = extractedText.isNotBlank()
}

data class DetectedObject(
    /** Coarse type, e.g. "coffee cup". Never a person identity. */
    val type: String,
    /** Most likely name, empty when ambiguous. */
    val name: String,
    val confidence: AnalysisConfidence,
    val alternatives: List<String>,
) {
    val title: String get() = name.ifBlank { type.ifBlank { "Unidentified image" } }
}

/** Qualitative only. A percentage would be precision the model does not have. */
enum class AnalysisConfidence(val label: String) {
    LOW("low"),
    MEDIUM("medium"),
    HIGH("high"),
    ;

    companion object {
        fun from(raw: String): AnalysisConfidence =
            entries.firstOrNull { it.label.equals(raw.trim(), ignoreCase = true) } ?: LOW
    }
}
