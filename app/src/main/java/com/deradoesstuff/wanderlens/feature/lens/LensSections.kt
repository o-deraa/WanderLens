package com.deradoesstuff.wanderlens.feature.lens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import com.deradoesstuff.wanderlens.core.designsystem.LocationSharePill
import com.deradoesstuff.wanderlens.core.designsystem.WanderLensChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.deradoesstuff.wanderlens.domain.model.AnalysisConfidence
import com.deradoesstuff.wanderlens.domain.model.CoordinateSource
import com.deradoesstuff.wanderlens.domain.model.FoodSection
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.LandmarkCandidate
import com.deradoesstuff.wanderlens.domain.model.LandmarkMatch
import com.deradoesstuff.wanderlens.domain.model.LandmarkSection
import com.deradoesstuff.wanderlens.domain.model.LensMode
import com.deradoesstuff.wanderlens.domain.model.RestaurantSuggestions
import com.deradoesstuff.wanderlens.domain.model.TranslationSection

/**
 * Travel Lens result sections (P6.4–P6.7).
 *
 * Two rules are enforced by the layout itself, not by prose:
 *
 * * an **observed** value and a **known** value never share a list (visible vs likely
 *   ingredients), so a guess cannot read like a fact,
 * * a **provider** value is shown with its source, while a model value is labelled as AI
 *   context — the match section is the only place coordinates appear.
 */

/** Accessible, single-choice analysis mode selector. */
@Composable
internal fun ModeSelector(
    selected: LensMode,
    onSelect: (LensMode) -> Unit,
) {
    Column {
        Text(
            "What to look at",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LensMode.entries.forEach { mode ->
                WanderLensChip(
                    selected = mode == selected,
                    onClick = { onSelect(mode) },
                    label = mode.label,
                    // The chip text alone is not enough for a screen reader.
                    modifier = Modifier.semantics {
                        contentDescription = "${mode.label} mode: ${mode.description}"
                    },
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            selected.description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Explicit, opt-in consent to share a position. Off unless the user turns it on. */
@Composable
internal fun LocationConsent(
    shared: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LocationSharePill(
            enabled = shared,
            onToggle = onChange,
            activeLabel = "Location on",
            inactiveLabel = "Location off",
            modifier = Modifier.semantics { contentDescription = "Share my location" },
        )
        Text(
            "Off by default. Used only to narrow nearby results; it never proves what " +
                "a place is.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
internal fun LandmarkSectionView(section: LandmarkSection) {
    Column {
        SectionTitle("Landmark")
        if (section.name.isNotBlank()) {
            Text(section.name, style = MaterialTheme.typography.titleMedium)
        }
        Text(
            "AI identification. An image cannot confirm a place.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (section.alternatives.isNotEmpty()) {
            Bullets("Could also be", section.alternatives)
        }
        if (section.historicalContext.isNotBlank()) {
            Bullets("Background (AI knowledge)", listOf(section.historicalContext))
        }
        if (section.architecturalCharacteristics.isNotEmpty()) {
            Bullets("Architectural features", section.architecturalCharacteristics)
        }
        if (section.whyInteresting.isNotBlank()) {
            Bullets("Why travellers care", listOf(section.whyInteresting))
        }
        if (section.visitingInformation.isNotBlank()) {
            Bullets("Visiting notes (AI, unverified)", listOf(section.visitingInformation))
        }
        ConfidenceNote(section.uncertainty, section.limitations)
    }
}

/**
 * Provider-backed candidates.
 *
 * Coordinates appear here and nowhere else, because this is the only section that shows a
 * map record rather than model output.
 */
@Composable
internal fun LandmarkMatchView(
    match: LandmarkMatch,
    onViewOnMap: (GeoPoint, String) -> Unit,
    onAddToTrip: (LandmarkCandidate) -> Unit,
    onOpenGuide: (LandmarkCandidate) -> Unit = {},
) {
    Column {
        HorizontalDivider()
        SectionTitle("Matching places on the map")
        if (match.isEmpty) {
            Text(
                "The map provider has no place with that name. No location is asserted.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Text(
            when (match.coordinateSource) {
                CoordinateSource.PROVIDER -> "Coordinates come from map provider records."
                CoordinateSource.USER_SHARED ->
                    "Only your shared position is known; no place matched it."
                CoordinateSource.NONE -> "No coordinates are available."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        match.candidates.forEach { candidate ->
            CandidateRow(candidate, onViewOnMap, onAddToTrip, onOpenGuide)
        }
        match.warnings.forEach { warning -> InfoNote(warning) }
    }
}

@Composable
private fun CandidateRow(
    candidate: LandmarkCandidate,
    onViewOnMap: (GeoPoint, String) -> Unit,
    onAddToTrip: (LandmarkCandidate) -> Unit,
    onOpenGuide: (LandmarkCandidate) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(candidate.name, style = MaterialTheme.typography.titleSmall)
        if (candidate.formattedAddress.isNotBlank()) {
            Text(
                candidate.formattedAddress,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        candidate.distanceMeters?.let { meters ->
            Text(
                "About ${(meters / 1000).coerceAtLeast(0.1)} km away",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        candidate.openingHours?.let { hours ->
            // Shown only when the provider supplied it.
            Text("Hours (provider): $hours", style = MaterialTheme.typography.bodySmall)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { onViewOnMap(candidate.point, candidate.name) }) {
                Text("View on map")
            }
            TextButton(onClick = { onAddToTrip(candidate) }) { Text("Add to trip") }
            // A user-confirmed, provider-backed match is a valid guide destination.
            TextButton(onClick = { onOpenGuide(candidate) }) { Text("Tour guide") }
        }
    }
}

@Composable
internal fun FoodSectionView(section: FoodSection) {
    Column {
        SectionTitle("Dish")
        if (section.dishName.isNotBlank()) {
            Text(section.dishName, style = MaterialTheme.typography.titleMedium)
        }
        Text(
            "AI identification. Ingredients and allergens are not verified.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (section.alternatives.isNotEmpty()) {
            Bullets("Could also be", section.alternatives)
        }
        if (section.description.isNotBlank()) {
            Bullets("Description", listOf(section.description))
        }
        if (section.origin.isNotBlank()) {
            Bullets("Likely origin (AI)", listOf(section.origin))
        }
        if (section.flavourProfile.isNotEmpty()) {
            Bullets("Typical flavour", section.flavourProfile)
        }
        // Deliberately two separate lists, so an unconfirmed ingredient is never read as seen.
        if (section.visibleIngredients.isNotEmpty()) {
            Bullets("Visible in the photo", section.visibleIngredients)
        }
        if (section.likelyIngredients.isNotEmpty()) {
            Bullets("Common but NOT confirmed visible", section.likelyIngredients)
        }
        if (section.culturalContext.isNotBlank()) {
            Bullets("Cultural context (AI)", listOf(section.culturalContext))
        }
        ConfidenceNote(section.uncertainty, section.limitations)
        InfoNote("WanderLens cannot confirm allergens, halal status or food safety from a photo.")
    }
}

@Composable
internal fun TranslationSectionView(section: TranslationSection) {
    Column {
        SectionTitle("Translation")
        if (section.sourceLanguage.isNotBlank()) {
            Text(
                "${section.sourceLanguage} → ${section.targetLanguage}",
                style = MaterialTheme.typography.labelLarge,
            )
        }
        if (section.originalText.isNotBlank()) {
            Bullets("Original text (from the photo)", listOf(section.originalText))
        }
        if (section.translatedText.isNotBlank()) {
            Bullets("Translation", listOf(section.translatedText))
        }
        if (section.explanations.isNotEmpty()) {
            Bullets("What it means", section.explanations)
        }
        if (!section.isComplete) {
            // Gaps are shown rather than filled in.
            Bullets("Could not be read", section.unreadable)
        }
        ConfidenceNote(section.uncertainty, section.limitations)
    }
}

@Composable
internal fun RestaurantView(
    suggestions: RestaurantSuggestions,
    onViewOnMap: (GeoPoint, String) -> Unit,
) {
    Column {
        HorizontalDivider()
        SectionTitle("Restaurants that may be relevant")
        if (suggestions.isEmpty) {
            Text(
                "No restaurants were found nearby.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        suggestions.items.forEach { item ->
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Text(item.name, style = MaterialTheme.typography.titleSmall)
                if (item.formattedAddress.isNotBlank()) {
                    Text(
                        item.formattedAddress,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                item.distanceMeters?.let { meters ->
                    Text(
                        "About ${(meters / 1000).coerceAtLeast(0.1)} km away",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                TextButton(onClick = { onViewOnMap(item.point, item.name) }) {
                    Text("View on map")
                }
            }
        }
        // The claim that is never made, stated on screen.
        suggestions.limitations.forEach { InfoNote(it) }
        suggestions.warnings.forEach { InfoNote(it) }
    }
}

/** Follow-up questions about the current image, with its own bounded thread. */
@Composable
internal fun FollowUpSection(
    state: LensUiState,
    onAsk: (String) -> Unit,
    onCancel: () -> Unit,
    onDismissError: () -> Unit,
) {
    var draft by remember { mutableStateOf("") }

    Column {
        SectionTitle("Ask about this photo")
        state.followUp.forEach { turn ->
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Text("You: ${turn.question}", style = MaterialTheme.typography.bodyMedium)
                turn.answer?.let { answer ->
                    Text(answer.answer, style = MaterialTheme.typography.bodyMedium)
                    if (answer.basedOn.isNotEmpty()) {
                        Text(
                            "Based on: ${answer.basedOn.joinToString()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (answer.limitations.isNotEmpty()) {
                        Text(
                            answer.limitations.joinToString("\n• ", "• "),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }

        state.followUpError?.let { error ->
            Banner(error.userMessage(), tone = BannerTone.ERROR, onDismiss = onDismissError)
        }

        if (state.isFollowingUp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text("Thinking…", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onCancel) { Text("Cancel") }
            }
        } else {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it.take(LensViewModel.MAX_FOLLOW_UP_CHARS) },
                label = { Text("Your question") },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 3,
            )
            Spacer(Modifier.height(6.dp))
            Button(
                // Explicit Send: nothing is uploaded on typing.
                onClick = {
                    onAsk(draft)
                    draft = ""
                },
                enabled = draft.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Send question") }
        }
    }
}

// ------------------------------------------------------------------ helpers

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
private fun Bullets(label: String, values: List<String>) {
    Column(Modifier.padding(top = 6.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            values.joinToString("\n• ", "• "),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun ConfidenceNote(
    confidence: AnalysisConfidence,
    limitations: List<String>,
) {
    Column(Modifier.padding(top = 6.dp)) {
        Text(
            "Confidence: ${confidence.name.lowercase()}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (limitations.isNotEmpty()) {
            Text(
                limitations.joinToString("\n• ", "• "),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun InfoNote(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(8.dp),
    )
}
