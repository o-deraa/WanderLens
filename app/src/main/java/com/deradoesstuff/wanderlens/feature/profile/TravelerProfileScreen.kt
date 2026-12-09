package com.deradoesstuff.wanderlens.feature.profile

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import com.deradoesstuff.wanderlens.core.designsystem.WanderLensChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deradoesstuff.wanderlens.core.designsystem.AppThemeMode
import com.deradoesstuff.wanderlens.core.designsystem.ScoutMascot
import com.deradoesstuff.wanderlens.core.designsystem.ScoutMood
import com.deradoesstuff.wanderlens.data.profile.PreferenceProfileStore
import com.deradoesstuff.wanderlens.domain.model.QuestCategory
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import com.deradoesstuff.wanderlens.domain.model.TravelerProfile
import com.deradoesstuff.wanderlens.feature.lens.ImageProcessing
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Traveler profile (P9.9).
 *
 * A local identity, not an account: no sign-in exists or is offered. Every statistic on this
 * screen is read from persisted records, so an empty collection shows zeros rather than sample
 * activity. Nothing here is sent to any AI provider.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TravelerProfileScreen(
    viewModel: TravelerProfileViewModel,
    modifier: Modifier = Modifier,
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    onThemeModeChange: (AppThemeMode) -> Unit = {},
    onOpenAchievements: () -> Unit = {},
    onOpenCollection: () -> Unit = {},
    onOpenAbout: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { PreferenceProfileStore(context.applicationContext) }

    var privacyOpen by remember { mutableStateOf(false) }

    val pickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                // Re-encode via ImageProcessing off the main thread so EXIF/GPS metadata is stripped.
                val saved = withContext(Dispatchers.IO) {
                    val temp = File.createTempFile("avatar_pick_", ".jpg", context.cacheDir)
                    val processed = File.createTempFile("avatar_clean_", ".jpg", context.cacheDir)
                    try {
                        val copied = runCatching {
                            context.contentResolver.openInputStream(uri)?.use { input ->
                                temp.outputStream().use { input.copyTo(it) }
                            }
                            temp.exists() && temp.length() > 0L
                        }.getOrDefault(false)
                        if (copied && ImageProcessing.process(temp, processed) != null) {
                            store.saveAvatar(processed)
                        } else {
                            null
                        }
                    } finally {
                        temp.delete()
                        processed.delete()
                    }
                }
                if (saved != null) {
                    viewModel.setAvatar(saved)
                }
            }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            HeaderCard(
                profile = state.profile,
                completedQuests = state.stats.completedQuests,
                avatarFile = remember(state.profile.avatarFileName) {
                    store.avatarFile(state.profile.avatarFileName)
                },
                onPickAvatar = {
                    pickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
            )
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Appearance", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Switch between light, dark, or match your device theme.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AppThemeMode.entries.forEach { mode ->
                            WanderLensChip(
                                selected = themeMode == mode,
                                onClick = { onThemeModeChange(mode) },
                                label = mode.label,
                            )
                        }
                    }
                }
            }
        }

        (state.error ?: state.notice)?.let { message ->
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(message)
                        TextButton(onClick = viewModel::dismissFeedback) { Text("Dismiss") }
                    }
                }
            }
        }

        if (state.isEditing) {
            item { EditForm(state, viewModel) }
        } else {
            item {
                OutlinedButton(
                    onClick = viewModel::startEditing,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Edit profile") }
            }
        }

        item { StatsCard(state) }

        item {
            ActionCard(
                onOpenAchievements = onOpenAchievements,
                onOpenCollection = onOpenCollection,
                onOpenAbout = onOpenAbout,
                onOpenPrivacy = { privacyOpen = true },
                onResetProfile = {
                    viewModel.requestConfirm(TravelerProfileUiState.Confirmation.ResetProfile)
                },
                onClearCollection = {
                    viewModel.requestConfirm(TravelerProfileUiState.Confirmation.ClearCollection)
                },
            )
        }

        item {
            Text(
                "This profile is stored only on this device. There is no account, no cloud sync " +
                    "and nothing is uploaded to an AI provider. Uninstalling the app or clearing " +
                    "its data removes it.",
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }

    state.confirming?.let { target ->
        val (title, body) = when (target) {
            TravelerProfileUiState.Confirmation.ResetProfile ->
                "Reset profile?" to
                    "Clears your name, bio, avatar and preferences. Your trips, places, " +
                    "discoveries, journal and quest progress are kept."
            TravelerProfileUiState.Confirmation.ClearCollection ->
                "Clear local travel data?" to
                    "Deletes every saved trip, place, discovery, journal entry and quest record. " +
                    "Your profile is kept, and provider credentials are not affected."
        }
        AlertDialog(
            onDismissRequest = viewModel::cancelConfirm,
            title = { Text(title) },
            text = { Text(body) },
            confirmButton = {
                TextButton(onClick = viewModel::confirm) { Text("Confirm") }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelConfirm) { Text("Cancel") }
            },
        )
    }

    if (privacyOpen) {
        AlertDialog(
            onDismissRequest = { privacyOpen = false },
            title = { Text("Privacy") },
            text = {
                Text(
                    "Your profile, trips, places, discoveries and journal are stored in " +
                        "app-private storage on this device. Images are never kept: a photo " +
                        "or avatar is processed locally and only the result is retained. " +
                        "Nothing is backed up automatically, and no AI provider receives your " +
                        "profile or avatar. Clearing app data or uninstalling removes it all.",
                )
            },
            confirmButton = {
                TextButton(onClick = { privacyOpen = false }) { Text("Close") }
            },
        )
    }
}

@Composable
private fun HeaderCard(
    profile: TravelerProfile,
    completedQuests: Int,
    avatarFile: File?,
    onPickAvatar: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val avatarBitmap by produceState<ImageBitmap?>(initialValue = null, avatarFile) {
                value = withContext(Dispatchers.IO) {
                    avatarFile?.let { file ->
                        android.graphics.BitmapFactory.decodeFile(file.absolutePath)
                            ?.asImageBitmap()
                    }
                }
            }
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier
                    .size(64.dp)
                    .clickable(onClickLabel = "Choose profile photo", onClick = onPickAvatar),
            ) {
                if (avatarBitmap != null) {
                    Image(
                        bitmap = checkNotNull(avatarBitmap),
                        contentDescription = "Profile avatar",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(64.dp),
                    )
                } else {
                    ScoutMascot(
                        mood = if (completedQuests > 0) ScoutMood.Happy else ScoutMood.Idle,
                        portrait = true,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                Text(profile.displayTitle, style = MaterialTheme.typography.titleLarge)
                if (profile.bio.isNotBlank()) {
                    Text(
                        profile.bio,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    "${profile.language} · ${profile.transport.label}",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

@Composable
private fun EditForm(state: TravelerProfileUiState, viewModel: TravelerProfileViewModel) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = state.draft.displayName,
                onValueChange = viewModel::setDisplayName,
                label = { Text("Display name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.draft.bio,
                onValueChange = viewModel::setBio,
                label = { Text("Bio (optional)") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("Interests (up to ${TravelerProfile.MAX_INTERESTS})", style = MaterialTheme.typography.labelMedium)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuestCategory.entries.forEach { category ->
                    WanderLensChip(
                        selected = category in state.draft.interests,
                        onClick = { viewModel.toggleInterest(category) },
                        label = category.label,
                    )
                }
            }
            Text("Preferred language", style = MaterialTheme.typography.labelMedium)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TravelerProfile.LANGUAGES.forEach { language ->
                    WanderLensChip(
                        selected = state.draft.language == language,
                        onClick = { viewModel.setLanguage(language) },
                        label = language,
                    )
                }
            }
            Text("Preferred transport", style = MaterialTheme.typography.labelMedium)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TravelMode.entries.forEach { mode ->
                    WanderLensChip(
                        selected = state.draft.transport == mode,
                        onClick = { viewModel.setTransport(mode) },
                        label = mode.label,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = viewModel::save, enabled = state.isDirty) { Text("Save") }
                TextButton(onClick = viewModel::cancelEditing) { Text("Cancel") }
            }
            Text(
                "These become defaults for Planner, Discover, Guide and Quests. Anything you " +
                    "set in a request always wins.",
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
private fun StatsCard(state: TravelerProfileUiState) {
    val stats = state.stats
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Your travel record", style = MaterialTheme.typography.titleMedium)
            StatRow("Saved trips", stats.savedTrips)
            StatRow("Saved places", stats.savedPlaces)
            StatRow("Discoveries", stats.discoveries)
            StatRow("Journal entries", stats.journalEntries)
            HorizontalDivider()
            StatRow("Active quests", stats.activeQuests)
            StatRow("Completed quests", stats.completedQuests)
            Text(
                "Level ${stats.level} · ${stats.totalXp} XP",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "${stats.unlockedAchievements} achievements unlocked",
                style = MaterialTheme.typography.labelSmall,
            )
            if (stats.isEmpty) {
                Text(
                    "No activity yet. Save a place or complete a quest to start.",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

@Composable
private fun StatRow(label: String, value: Int) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text("$value", style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ActionCard(
    onOpenAchievements: () -> Unit,
    onOpenCollection: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onResetProfile: () -> Unit,
    onClearCollection: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onOpenAchievements, modifier = Modifier.fillMaxWidth()) {
                Text("Achievements")
            }
            Button(onClick = onOpenCollection, modifier = Modifier.fillMaxWidth()) {
                Text("My collection")
            }
            OutlinedButton(onClick = onOpenPrivacy, modifier = Modifier.fillMaxWidth()) {
                Text("Privacy")
            }
            OutlinedButton(onClick = onOpenAbout, modifier = Modifier.fillMaxWidth()) {
                Text("About WanderLens")
            }
            HorizontalDivider()
            OutlinedButton(onClick = onResetProfile, modifier = Modifier.fillMaxWidth()) {
                Text("Reset profile")
            }
            OutlinedButton(onClick = onClearCollection, modifier = Modifier.fillMaxWidth()) {
                Text("Clear local travel data")
            }
        }
    }
}
