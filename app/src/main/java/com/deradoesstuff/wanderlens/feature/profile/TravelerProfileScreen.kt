package com.deradoesstuff.wanderlens.feature.profile

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deradoesstuff.wanderlens.core.designsystem.ScoutMascot
import com.deradoesstuff.wanderlens.core.designsystem.ScoutMood
import com.deradoesstuff.wanderlens.data.local.Workspace
import com.deradoesstuff.wanderlens.data.profile.PreferenceProfileStore
import com.deradoesstuff.wanderlens.domain.model.Account
import com.deradoesstuff.wanderlens.domain.model.AdventureProfile
import com.deradoesstuff.wanderlens.domain.model.QuestCategory
import com.deradoesstuff.wanderlens.domain.model.TravelMode
import com.deradoesstuff.wanderlens.domain.model.TravelerProfile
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
    onOpenAchievements: () -> Unit = {},
    onOpenCollection: () -> Unit = {},
    onOpenAbout: () -> Unit = {},
    /** The signed-in account, or null in guest mode (P10.1). */
    account: Account? = null,
    /** Which local workspace this profile belongs to. */
    workspace: Workspace = Workspace.GUEST,
    onChangePassword: () -> Unit = {},
    onSignOut: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // P10.1: the avatar is workspace-scoped, so one account cannot see another's image.
    val store = remember(workspace) { PreferenceProfileStore(context.applicationContext, workspace) }

    var privacyOpen by remember { mutableStateOf(false) }

    val pickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                // The picked image is copied into app-private storage; it is never uploaded.
                val copied = withContext(Dispatchers.IO) {
                    val temp = File(context.cacheDir, "avatar_pick.jpg")
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            temp.outputStream().use { input.copyTo(it) }
                        }
                        temp
                    }.getOrNull()
                }
                if (copied != null) {
                    viewModel.setAvatar(store.saveAvatar(copied))
                    copied.delete()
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

        // P10.1 account settings. Absent in guest mode: there is no account to manage.
        if (account != null) {
            item {
                AccountCard(
                    email = account.email,
                    isGuest = false,
                    onChangePassword = onChangePassword,
                    onSignOut = onSignOut,
                )
            }
        } else {
            item { AccountCard(email = null, isGuest = true, onChangePassword = {}, onSignOut = {}) }
        }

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
                if (account == null) {
                    "Guest mode: this profile and collection stay on this device and are not " +
                        "tied to an account. Signing in creates a separate workspace."
                } else {
                    "This profile is stored only on this device inside your account's " +
                        "workspace. There is no cloud sync, and your profile is never sent to " +
                        "an AI provider. Uninstalling the app or clearing its data removes it."
                },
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
private fun ProfileCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    OutlinedCard(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) { content() }
}

@Composable
private fun HeaderCard(
    profile: TravelerProfile,
    completedQuests: Int,
    avatarFile: File?,
    onPickAvatar: () -> Unit,
) {
    ProfileCard {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.size(68.dp),
            ) {
                if (avatarFile != null) {
                    Image(
                        bitmap = android.graphics.BitmapFactory.decodeFile(avatarFile.absolutePath)
                            .asImageBitmap(),
                        contentDescription = "Profile avatar",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    ScoutMascot(
                        mood = if (completedQuests > 0) ScoutMood.Happy else ScoutMood.Idle,
                        portrait = true,
                        interactive = true,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onPickAvatar) {
                Text(if (avatarFile == null) "Photo" else "Change")
            }
        }
    }
}

@Composable
private fun EditForm(state: TravelerProfileUiState, viewModel: TravelerProfileViewModel) {
    ProfileCard {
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
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuestCategory.entries.forEach { category ->
                    FilterChip(
                        selected = category in state.draft.interests,
                        onClick = { viewModel.toggleInterest(category) },
                        label = { Text(category.label) },
                    )
                }
            }
            Text("Preferred language", style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TravelerProfile.LANGUAGES.forEach { language ->
                    FilterChip(
                        selected = state.draft.language == language,
                        onClick = { viewModel.setLanguage(language) },
                        label = { Text(language) },
                    )
                }
            }
            Text("Preferred transport", style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TravelMode.entries.forEach { mode ->
                    FilterChip(
                        selected = state.draft.transport == mode,
                        onClick = { viewModel.setTransport(mode) },
                        label = { Text(mode.label) },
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
    val adventure = remember(stats.totalXp) { AdventureProfile(totalXp = stats.totalXp) }
    val xpProgress by animateFloatAsState(
        targetValue = adventure.levelProgressFraction,
        animationSpec = tween(700, easing = FastOutSlowInEasing),
        label = "profile-xp-progress",
    )
    ProfileCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Your travel record", style = MaterialTheme.typography.titleMedium)
            StatRow("Saved trips", stats.savedTrips)
            StatRow("Saved places", stats.savedPlaces)
            StatRow("Discoveries", stats.discoveries)
            StatRow("Journal entries", stats.journalEntries)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            StatRow("Active quests", stats.activeQuests)
            StatRow("Completed quests", stats.completedQuests)
            Text(
                "Level ${stats.level} · ${stats.totalXp} XP",
                style = MaterialTheme.typography.titleSmall.merge(TextStyle(fontFeatureSettings = "tnum")),
            )
            LinearProgressIndicator(
                progress = { xpProgress },
                modifier = Modifier.fillMaxWidth().height(8.dp),
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                strokeCap = StrokeCap.Round,
            )
            Text(
                "${adventure.xpInCurrentLevel} / ${adventure.xpForNextLevel} XP to level ${adventure.level + 1}",
                style = MaterialTheme.typography.labelSmall.merge(TextStyle(fontFeatureSettings = "tnum")),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "${stats.unlockedAchievements} achievements unlocked",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (stats.isEmpty) {
                Text(
                    "No activity yet. Save a place or complete a quest to start.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun AccountCard(
    email: String?,
    isGuest: Boolean,
    onChangePassword: () -> Unit,
    onSignOut: () -> Unit,
) {
    var confirmSignOut by remember { mutableStateOf(false) }
    ProfileCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Account", style = MaterialTheme.typography.titleMedium)
            if (isGuest || email == null) {
                Text(
                    "You are using WanderLens as a guest. Sign in to enable AI features; your " +
                        "guest data stays on this device.",
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                Text(email, style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = onChangePassword, modifier = Modifier.fillMaxWidth()) {
                    Text("Change password")
                }
                OutlinedButton(
                    onClick = { confirmSignOut = true },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Sign out") }
            }
            Text(
                "Your email is not verified and there is no password recovery. Travel data is " +
                    "local to this device.",
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text("Sign out?") },
            text = {
                Text(
                    "Your trips, places, journal and quest progress stay on this device and " +
                        "come back when you sign in again.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmSignOut = false
                        onSignOut()
                    },
                ) { Text("Sign out") }
            },
            dismissButton = {
                TextButton(onClick = { confirmSignOut = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun StatRow(label: String, value: Int) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(
            "$value",
            style = MaterialTheme.typography.bodyMedium.merge(TextStyle(fontFeatureSettings = "tnum")),
        )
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
    ProfileCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onOpenAchievements,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Text("Achievements", style = MaterialTheme.typography.labelLarge)
            }
            Button(
                onClick = onOpenCollection,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Text("My collection", style = MaterialTheme.typography.labelLarge)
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
