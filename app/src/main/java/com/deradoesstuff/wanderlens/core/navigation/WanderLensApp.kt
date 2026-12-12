package com.deradoesstuff.wanderlens.core.navigation

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Person
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import com.deradoesstuff.wanderlens.core.designsystem.InitialsAvatar
import com.deradoesstuff.wanderlens.core.designsystem.ScreenHeader
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.activity.compose.LocalActivity
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.deradoesstuff.wanderlens.BuildConfig
import com.deradoesstuff.wanderlens.feature.onboarding.LocationGateState
import com.deradoesstuff.wanderlens.feature.onboarding.LocationPermissionGate
import com.deradoesstuff.wanderlens.core.designsystem.BootLoadingScreen
import com.deradoesstuff.wanderlens.core.designsystem.FeatureScreen
import com.deradoesstuff.wanderlens.core.designsystem.AppThemeMode
import com.deradoesstuff.wanderlens.core.designsystem.ScoutEmptyState
import com.deradoesstuff.wanderlens.core.designsystem.ScoutMood
import com.deradoesstuff.wanderlens.core.designsystem.TactileMotion
import com.deradoesstuff.wanderlens.core.designsystem.WanderLensIcons
import com.deradoesstuff.wanderlens.core.designsystem.rememberTactileFeedback
import com.deradoesstuff.wanderlens.core.location.LocationUpdate
import com.deradoesstuff.wanderlens.core.prefs.HomeCity
import com.deradoesstuff.wanderlens.core.prefs.UserPrefs
import com.deradoesstuff.wanderlens.data.api.AuthClientFactory
import com.deradoesstuff.wanderlens.data.api.GeoapifyClientFactory
import com.deradoesstuff.wanderlens.data.api.AiBackendEndpoints
import com.deradoesstuff.wanderlens.data.local.Workspace
import com.deradoesstuff.wanderlens.data.repository.BackendAuthRepository
import com.deradoesstuff.wanderlens.data.repository.DeferredAuthRepository
import com.deradoesstuff.wanderlens.domain.model.Account
import com.deradoesstuff.wanderlens.domain.model.AuthState
import com.deradoesstuff.wanderlens.feature.auth.AuthScreen
import com.deradoesstuff.wanderlens.feature.auth.AuthViewModel
import com.deradoesstuff.wanderlens.data.local.WanderLensDatabase
import com.deradoesstuff.wanderlens.data.location.FusedLocationProviderImpl
import com.deradoesstuff.wanderlens.data.profile.PreferenceProfileStore
import com.deradoesstuff.wanderlens.data.repository.BackendAiRepository
import com.deradoesstuff.wanderlens.data.repository.RoomDiscoveryRepository
import com.deradoesstuff.wanderlens.data.repository.RoomJournalRepository
import com.deradoesstuff.wanderlens.data.repository.RoomLocalDataReset
import com.deradoesstuff.wanderlens.data.repository.RoomQuestRepository
import com.deradoesstuff.wanderlens.data.repository.RoomSavedPlaceRepository
import com.deradoesstuff.wanderlens.data.repository.RoomSavedTripRepository
import com.deradoesstuff.wanderlens.domain.model.GeocodingResult
import com.deradoesstuff.wanderlens.domain.model.GuideDestination
import com.deradoesstuff.wanderlens.domain.model.GuidePlaceOrigin
import com.deradoesstuff.wanderlens.domain.model.Place
import com.deradoesstuff.wanderlens.domain.model.PlaceRecommendation
import com.deradoesstuff.wanderlens.domain.model.QuestCategory
import com.deradoesstuff.wanderlens.domain.model.SavedPlace
import com.deradoesstuff.wanderlens.domain.model.TravelerProfile
import com.deradoesstuff.wanderlens.feature.explore.ExploreScreen
import com.deradoesstuff.wanderlens.feature.guide.GuideSpeaker
import com.deradoesstuff.wanderlens.feature.guide.TourGuideScreen
import com.deradoesstuff.wanderlens.feature.guide.TourGuideViewModel
import com.deradoesstuff.wanderlens.feature.lens.LensScreen
import com.deradoesstuff.wanderlens.feature.onboarding.OnboardingScreen
import com.deradoesstuff.wanderlens.feature.planner.PlannerMode
import com.deradoesstuff.wanderlens.feature.planner.PlannerScreen
import com.deradoesstuff.wanderlens.feature.planner.PlannerViewModel
import com.deradoesstuff.wanderlens.feature.planner.addToTrip
import com.deradoesstuff.wanderlens.feature.planner.resumeTrip
import com.deradoesstuff.wanderlens.feature.planner.setMode
import com.deradoesstuff.wanderlens.feature.profile.TravelerProfileScreen
import com.deradoesstuff.wanderlens.feature.profile.TravelerProfileViewModel
import com.deradoesstuff.wanderlens.feature.quest.LocatedFix
import com.deradoesstuff.wanderlens.feature.quest.QuestScreen
import com.deradoesstuff.wanderlens.feature.quest.QuestViewModel
import com.deradoesstuff.wanderlens.feature.trips.TripsScreen
import com.deradoesstuff.wanderlens.feature.trips.TripsViewModel
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WanderLensApp(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    onThemeModeChange: (AppThemeMode) -> Unit = {},
) {
    val appContext = LocalContext.current.applicationContext
    val session = remember { AppSession.get(appContext) }
    // Recreated per workspace, so no screen can read another account's records.
    val workspaceOwner = remember { WorkspaceOwner() }
    var guestMode by remember { mutableStateOf(false) }
    var epoch by remember { mutableLongStateOf(0L) }

    val authViewModel: AuthViewModel = viewModel(
        factory = AuthViewModel.factory(
            // The repository is only bound once a backend answers; until then the ViewModel
            // reports the current state and never fakes an authenticated session.
            repository = remember { DeferredAuthRepository(session) },
        ),
    )
    LaunchedEffect(Unit) {
        // One connect attempt at startup; a failure is an offline state, not a sign-out.
        session.connect()
        authViewModel.initialize()
    }
    val authState by authViewModel.state.collectAsStateWithLifecycle()

    // The signed-in owner releases everything account-owned before another workspace opens.
    fun releaseWorkspace() {
        workspaceOwner.clear()
        WanderLensDatabase.close()
        epoch++
    }

    when (val settled = authState.state) {
        AuthState.Initializing ->
            BootLoadingScreen()

        is AuthState.Unauthenticated, is AuthState.SessionExpired ->
            if (!guestMode) {
                AuthScreen(
                    viewModel = authViewModel,
                    onContinueAsGuest = {
                        session.useGuestWorkspace()
                        guestMode = true
                    },
                )
            } else {
                WorkspaceGate(
                    session = session,
                    owner = workspaceOwner,
                    epoch = epoch,
                    account = null,
                    offline = false,
                    onSignOut = {}, // Guest mode has no session to revoke.
                    onChangePassword = { guestMode = false },
                    themeMode = themeMode,
                    onThemeModeChange = onThemeModeChange,
                )
            }

        is AuthState.Authenticated ->
            WorkspaceGate(
                session = session,
                owner = workspaceOwner,
                epoch = epoch,
                account = settled.account,
                offline = settled.offline,
                onSignOut = {
                    authViewModel.logout()
                    guestMode = false
                    releaseWorkspace()
                },
                onChangePassword = { authViewModel.showChangePassword() },
                themeMode = themeMode,
                onThemeModeChange = onThemeModeChange,
            )
    }
}

/**
 * The signed-in (or guest) workspace.
 *
 * Wraps the whole feature tree in its own [androidx.lifecycle.ViewModelStoreOwner] so a
 * sign-out can clear every account-owned ViewModel — cancelling their scopes — *before*
 * the account's database is closed. Without that, a collector could outlive its database.
 */
@Composable
private fun WorkspaceGate(
    session: AppSession,
    owner: WorkspaceOwner,
    epoch: Long,
    account: Account?,
    offline: Boolean,
    onSignOut: () -> Unit,
    onChangePassword: () -> Unit,
    themeMode: AppThemeMode,
    onThemeModeChange: (AppThemeMode) -> Unit,
) {
    val workspace = if (account != null) {
        Workspace.of(account.workspaceId)
    } else {
        Workspace.GUEST
    }
    session.bindWorkspace(
        if (account != null) AuthState.Authenticated(account, offline) else AuthState.Unauthenticated,
    )
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner provides owner,
    ) {
        androidx.compose.runtime.key(epoch) {
            WanderLensWorkspace(
                workspace = workspace,
                account = account,
                offline = offline,
                onSignOut = onSignOut,
                onChangePassword = onChangePassword,
                themeMode = themeMode,
                onThemeModeChange = onThemeModeChange,
            )
        }
    }
}

/** A disposable ViewModel store, so one workspace can release every ViewModel it created. */
private class WorkspaceOwner : androidx.lifecycle.ViewModelStoreOwner {
    override val viewModelStore = androidx.lifecycle.ViewModelStore()

    fun clear() {
        viewModelStore.clear()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WanderLensWorkspace(
    workspace: Workspace,
    account: Account?,
    offline: Boolean,
    onSignOut: () -> Unit,
    onChangePassword: () -> Unit,
    themeMode: AppThemeMode,
    onThemeModeChange: (AppThemeMode) -> Unit,
) {
    val nav = rememberNavController()
    val scope = rememberCoroutineScope()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route ?: Destination.EXPLORE.route
    val selected = Destination.entries.firstOrNull { it.route == route } ?: Destination.EXPLORE

    // One-shot "focus this place on the map" request, raised by Planner and consumed by
    // Explore. Held here so the Planner's own state survives the tab switch.
    var exploreRequest by remember { mutableStateOf<ExploreRequest?>(null) }
    // One-shot "show this itinerary route" request, same contract.
    var itineraryRequest by remember { mutableStateOf<ItineraryMapRequest?>(null) }
    var requestSeq by remember { mutableLongStateOf(0L) }

    // One-shot "open the tour guide for this destination" request. Held here so the
    // originating Explore/Lens/Planner state survives the navigation.
    var guideRequest by remember { mutableStateOf<GuideRequest?>(null) }

    // Hoisted so the Lens tab can append to the same authoritative trip collection the
    // Planner edits. Sharing one instance is what keeps "Add to trip" additive rather
    // than starting a second itinerary.
    val appContext = LocalContext.current.applicationContext
    // P9: one database instance behind one set of repositories, so every screen reads and
    // writes the same records. P10.1: scoped to this workspace, so account A never reads
    // account B's rows and the legacy guest data keeps its original file.
    val database = remember(workspace) { WanderLensDatabase.get(appContext, workspace) }
    val savedPlaces = remember { RoomSavedPlaceRepository(database.savedPlaceDao()) }
    val savedTrips = remember { RoomSavedTripRepository(database.savedTripDao()) }
    val discoveries = remember { RoomDiscoveryRepository(database.discoveryDao()) }
    val journal = remember { RoomJournalRepository(database.journalDao()) }
    val localReset = remember { RoomLocalDataReset(database) }
    // P9.9: the traveler profile is device-local DataStore state, scoped per workspace.
    val profileStore = remember(workspace) { PreferenceProfileStore(appContext, workspace) }
    val travelerProfile by profileStore.observeProfile().collectAsStateWithLifecycle(
        initialValue = TravelerProfile(),
    )
    val aiRepository = remember {
        BackendAiRepository(configuredBaseUrl = BuildConfig.AI_BACKEND_BASE_URL)
    }

    // The ids of saved places, observed reactively so every screen's Save button reflects
    // the real saved state without a manual refresh. The mapped flow is remembered so the
    // operator is not created on every recomposition.
    val savedPlaceIdFlow = remember(savedPlaces) {
        savedPlaces.observeSaved().map { rows -> rows.map { it.placeId }.toSet() }
    }
    val savedPlaceIds: Set<String> by savedPlaceIdFlow.collectAsStateWithLifecycle(emptySet())

    val planner: PlannerViewModel = viewModel(
        factory = PlannerViewModel.factory(
            repository = BackendAiRepository(
                configuredBaseUrl = BuildConfig.AI_BACKEND_BASE_URL,
                defaultLanguage = { travelerProfile.language },
            ),
            locationSource = {
                val provider = FusedLocationProviderImpl(appContext)
                withTimeoutOrNull(5.seconds) {
                    provider.locationUpdates()
                        .first { it is LocationUpdate.Fix }
                        .let { (it as LocationUpdate.Fix).location.point }
                }
            },
            tripRepository = savedTrips,
            // Default only: anything set in a trip request still wins.
            profileTransport = { travelerProfile.transport },
        ),
    )
    // Hoisted to app scope so generated guide state (sections, audio, Q&A, nearby) survives
    // tab switches and map viewing without wasting AI credits on re-fetches.
    val guideViewModel: TourGuideViewModel = viewModel(
        factory = TourGuideViewModel.factory(
            repository = BackendAiRepository(
                configuredBaseUrl = BuildConfig.AI_BACKEND_BASE_URL,
            ),
            locationSource = {
                val provider = FusedLocationProviderImpl(appContext)
                withTimeoutOrNull(5.seconds) {
                    provider.locationUpdates()
                        .first { it is LocationUpdate.Fix }
                        .let { (it as LocationUpdate.Fix).location.point }
                }
            },
            narratorFactory = { GuideSpeaker(appContext) },
        ),
    )
    // First-run onboarding and local preferences. Nothing here leaves the device.
    val prefs = remember { UserPrefs(appContext) }
    var onboarded by remember { mutableStateOf(prefs.onboarded) }

    //
    // Location gate. An onboarded user who has no location permission is asked again on every
    // open, because the map is the app and "you are here" is its whole point.
    //
    // Two rails make this safe: a *permanent* denial is never asked again through the system
    // dialog (the OS blocks it, and re-asking is what makes apps feel hostile), and "Not now"
    // is remembered for this session only, so dismissing it does not silently disable location
    // for good. The gate is UI only -- it never requests the permission itself.
    var locationGateDismissed by remember { mutableStateOf(false) }
    val activity = LocalActivity.current

    val locationManager = remember {
        appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    }
    val hasLocationPermission = ContextCompat.checkSelfPermission(
        appContext,
        Manifest.permission.ACCESS_FINE_LOCATION,
    ) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
        appContext,
        Manifest.permission.ACCESS_COARSE_LOCATION,
    ) == PackageManager.PERMISSION_GRANTED
    val isLocationServicesEnabled = locationManager?.let {
        try {
            LocationManagerCompat.isLocationEnabled(it)
        } catch (_: Exception) {
            it.isProviderEnabled(LocationManager.GPS_PROVIDER) || it.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }
    } ?: true

    val locationActive = hasLocationPermission && isLocationServicesEnabled
    val locationBlocked = !hasLocationPermission && prefs.locationRequested &&
        activity?.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION) == false
    val locationGate = if (onboarded && !locationActive) {
        LocationGateState(
            blocked = locationBlocked,
            locationServicesOff = hasLocationPermission,
        )
    } else {
        null
    }

    // P9.3: quests, XP and achievements now live in Room, so they survive a process restart.
    val questRepository = remember { RoomQuestRepository(database, database.questDao()) }
    val questViewModel: QuestViewModel = viewModel(
        factory = QuestViewModel.factory(
            repository = questRepository,
            aiRepository = BackendAiRepository(
                configuredBaseUrl = BuildConfig.AI_BACKEND_BASE_URL,
            ),
            locationFix = {
                val provider = FusedLocationProviderImpl(appContext)
                var latest: LocatedFix? = null
                withTimeoutOrNull(5.seconds) {
                    provider.locationUpdates()
                        .filterIsInstance<LocationUpdate.Fix>()
                        .map {
                            LocatedFix(
                                it.location.point,
                                it.location.accuracyMeters,
                                it.location.timestampMillis,
                            )
                        }
                        .onEach { latest = it }
                        .first { fix ->
                            (System.currentTimeMillis() - fix.timestampMillis) <= 60_000L &&
                                fix.accuracyMeters <= 50f
                        }
                } ?: latest
            },
            itineraryStops = { planner.trip.value.draft.places.map { it.displayTitle } },
            initialInterests = prefs.interests,
            // Preferences seed unticked chips; an explicit selection still wins.
            preferredLanguage = { travelerProfile.language },
            preferredInterests = { travelerProfile.interests },
        ),
    )

    var lastProfileInterests by remember { mutableStateOf<List<QuestCategory>?>(null) }
    LaunchedEffect(travelerProfile.isConfigured, travelerProfile.interests) {
        if (!travelerProfile.isConfigured) {
            lastProfileInterests = null
            return@LaunchedEffect
        }
        val prev = lastProfileInterests
        lastProfileInterests = travelerProfile.interests
        val changedInProfile = prev != null && prev != travelerProfile.interests
        if (travelerProfile.interests.isNotEmpty() &&
            (changedInProfile || questViewModel.state.value.interests.isEmpty())
        ) {
            questViewModel.setInterests(travelerProfile.interests)
            prefs.interests = travelerProfile.interests.toSet()
        }
    }

    // P9.6: the collection dashboard. It observes the same repositories the other tabs write
    // to, so a save in Explore appears here without a manual refresh.
    val tripsViewModel: TripsViewModel = viewModel(
        factory = TripsViewModel.factory(
            places = savedPlaces,
            trips = savedTrips,
            discoveries = discoveries,
            journal = journal,
            quests = questRepository,
            reset = localReset,
            summarizer = aiRepository,
            language = { travelerProfile.language },
        ),
    )

    // P9.9: profile statistics are read straight from the repositories.
    val profileViewModel: TravelerProfileViewModel = viewModel(
        factory = TravelerProfileViewModel.factory(
            profiles = profileStore,
            places = savedPlaces,
            trips = savedTrips,
            discoveries = discoveries,
            journal = journal,
            quests = questRepository,
            reset = localReset,
            onProfileReset = { prefs.clearProfile() },
        ),
    )

    fun open(d: Destination) {
        nav.navigate(d.route) { launchSingleTop = true }
    }

    /** Switch tabs while keeping each destination's saved state (draft, transcript). */
    fun openTab(d: Destination) {
        nav.navigate(d.route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    // Explore is map-first: the top app bar would only duplicate space the map can use, so it is
    // dropped there and its Profile action moves into the Explore overlay row.
    val showTopBar = selected != Destination.EXPLORE

    locationGate?.takeUnless { locationGateDismissed }?.let { gate ->
        LocationPermissionGate(
            blocked = gate.blocked,
            locationServicesOff = gate.locationServicesOff,
            onAllow = {
                prefs.locationRequested = true
                locationGateDismissed = true
            },
            onNotNow = { locationGateDismissed = true },
            onCityChosen = { city ->
                prefs.homeCity = city
                locationGateDismissed = true
            },
            searchCity = { name ->
                val repo = GeoapifyClientFactory.createPlaceRepository(
                    context = appContext,
                    apiKey = BuildConfig.GEOAPIFY_API_KEY,
                )
                val result = repo?.searchPlaces("$name, city")
                if (result is GeocodingResult.Success<List<Place>>) {
                    result.data.firstOrNull()?.let { place ->
                        HomeCity(
                            label = place.displayTitle.ifBlank { name },
                            latitude = place.point.latitude,
                            longitude = place.point.longitude,
                        )
                    }
                } else {
                    null
                }
            },
        )
        return
    }

    if (!onboarded) {
        OnboardingScreen(
            // Guests can jump to sign-in; a signed-in account has nothing to switch to.
            onSignIn = if (account == null) onChangePassword else null,
            onFinish = { picked ->
                val bounded = picked.take(QuestViewModel.MAX_INTERESTS).toSet()
                prefs.interests = bounded
                prefs.onboarded = true
                questViewModel.setInterests(bounded)
                if (bounded.isNotEmpty()) {
                    scope.launch {
                        val currentProfile = profileStore.observeProfile().first()
                        profileStore.save(currentProfile.copy(interests = bounded.toList()))
                    }
                }
                onboarded = true
            },
            // A city picked by hand only sets the map's opening viewport; it is never treated
            // as a location fix and never triggers a permission request.
            onFinishWithCity = { picked, city ->
                val bounded = picked.take(QuestViewModel.MAX_INTERESTS).toSet()
                prefs.interests = bounded
                prefs.homeCity = city
                prefs.onboarded = true
                questViewModel.setInterests(bounded)
                if (bounded.isNotEmpty()) {
                    scope.launch {
                        profileStore.save(travelerProfile.copy(interests = bounded.toList()))
                    }
                }
                onboarded = true
            },
            searchCity = { name ->
                // Free geocoding through the app's existing Geoapify key; no AI call.
                val repo = GeoapifyClientFactory.createPlaceRepository(
                    context = appContext,
                    apiKey = BuildConfig.GEOAPIFY_API_KEY,
                )
                val result = repo?.searchPlaces("$name, city")
                if (result is GeocodingResult.Success<List<Place>>) {
                    result.data.firstOrNull()?.let { place ->
                        HomeCity(
                            label = place.displayTitle.ifBlank { name },
                            latitude = place.point.latitude,
                            longitude = place.point.longitude,
                        )
                    }
                } else {
                    null
                }
            },
        )
        return
    }

    Scaffold(
        topBar = {
            if (showTopBar) {
                if (selected in Destination.tabs) {
                    // Figma: large left title, avatar on the right opens Profile. No divider.
                    ScreenHeader(
                        title = selected.label,
                        modifier = Modifier.statusBarsPadding(),
                    ) {
                        InitialsAvatar(
                            name = travelerProfile.displayName.ifBlank { account?.email ?: "Traveler" },
                            size = 40.dp,
                            onClick = { open(Destination.PROFILE) },
                            modifier = Modifier.padding(end = 12.dp),
                        )
                    }
                } else {
                    // Figma Profile: back arrow, centred title.
                    CenterAlignedTopAppBar(
                        title = { Text(selected.label, style = MaterialTheme.typography.titleLarge) },
                        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            scrolledContainerColor = MaterialTheme.colorScheme.surface,
                        ),
                        navigationIcon = {
                            IconButton(onClick = { nav.popBackStack() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                            }
                        },
                    )
                }
            }
        },
        bottomBar = {
            if (selected in Destination.tabs) {
                val haptics = rememberTactileFeedback()
                Column {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                    ) {
                        // Figma nav bar: no indicator pill; selected is ink, the rest grey.
                        val itemColors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Destination.tabs.forEach { d ->
                            val isSelected = selected == d
                            val iconScale by animateFloatAsState(
                                targetValue = if (isSelected) 1.15f else 1f,
                                animationSpec = TactileMotion.popSpring(),
                                label = "nav-icon-scale-${d.route}",
                            )
                            val iconLift by animateFloatAsState(
                                targetValue = if (isSelected) -3f else 0f,
                                animationSpec = TactileMotion.snappySpring(),
                                label = "nav-icon-lift-${d.route}",
                            )
                            NavigationBarItem(
                                selected = isSelected,
                                onClick = {
                                    haptics.tick()
                                    nav.navigate(d.route) {
                                        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                colors = itemColors,
                                icon = {
                                    Icon(
                                        imageVector = when (d) {
                                            Destination.EXPLORE -> WanderLensIcons.Explore
                                            Destination.PLANNER -> WanderLensIcons.Plan
                                            Destination.LENS -> WanderLensIcons.Lens
                                            Destination.QUEST -> WanderLensIcons.Quests
                                            else -> WanderLensIcons.Journal
                                        },
                                        contentDescription = null,
                                        modifier = Modifier.graphicsLayer {
                                            scaleX = iconScale
                                            scaleY = iconScale
                                            translationY = iconLift
                                        },
                                    )
                                },
                                label = {
                                    Text(
                                        d.label,
                                        style = if (isSelected) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Normal),
                                    )
                                },
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = Destination.EXPLORE.route,
            modifier = Modifier.padding(padding),
            // Fade-through with a small rise: screens settle in rather than snap.
            enterTransition = { fadeIn(tween(260, delayMillis = 60)) + slideInVertically(tween(260)) { it / 28 } },
            exitTransition = { fadeOut(tween(120)) },
            popEnterTransition = { fadeIn(tween(260, delayMillis = 60)) + slideInVertically(tween(260)) { it / 28 } },
            popExitTransition = { fadeOut(tween(120)) },
        ) {
            composable(Destination.EXPLORE.route) {
                ExploreScreen(
                    onPlanner = { open(Destination.PLANNER) },
                    onGuide = { place ->
                        // A selected Explore place is a provider-backed destination.
                        if (place != null) {
                            guideRequest = GuideRequest(
                                destination = GuideDestination(
                                    placeId = place.id,
                                    name = place.displayTitle,
                                    formattedAddress = place.formattedAddress,
                                    point = place.point,
                                    origin = GuidePlaceOrigin.PROVIDER,
                                ),
                                id = ++requestSeq,
                            )
                        }
                        open(Destination.GUIDE)
                    },
                    onProfile = { open(Destination.PROFILE) },
                    onSavePlace = { place ->
                        // A searched place is provider-backed, so provenance is provider.
                        scope.launch {
                            savedPlaces.save(
                                SavedPlace(
                                    placeId = place.id,
                                    name = place.name,
                                    point = place.point,
                                    category = place.category,
                                    address = place.formattedAddress,
                                    city = place.city,
                                    district = place.district,
                                    country = place.country,
                                    provenance = "provider",
                                    savedAtMillis = System.currentTimeMillis(),
                                ),
                            )
                        }
                    },
                    savedPlaceIds = savedPlaceIds,
                    focusRequest = exploreRequest,
                    onFocusConsumed = { exploreRequest = null },
                    itineraryRequest = itineraryRequest,
                    onItineraryConsumed = { itineraryRequest = null },
                    onReturnToTrip = { openTab(Destination.PLANNER) },
                )
            }
            composable(Destination.PLANNER.route) {
                // P5.2–P5.6: grounded assistant, Smart Explore and the Trip surface.
                PlannerScreen(
                    viewModel = planner,
                    onOpenGuide = { place ->
                        // The trip's own ordered stops travel with the request, so
                        // Previous/Next move between the user's real itinerary. No stop is
                        // ever marked visited by proximity.
                        guideRequest = GuideRequest(
                            destination = GuideDestination(
                                placeId = place.placeId,
                                name = place.displayTitle,
                                formattedAddress = place.verified.formattedAddress,
                                point = place.point,
                                categories = place.verified.categories,
                                openingHours = place.verified.openingHours,
                                origin = GuidePlaceOrigin.PROVIDER,
                                attribution = place.attribution,
                            ),
                            itineraryStops = planner.trip.value.draft.places.map { stop ->
                                GuideDestination(
                                    placeId = stop.placeId,
                                    name = stop.displayTitle,
                                    formattedAddress = stop.verified.formattedAddress,
                                    point = stop.point,
                                    categories = stop.verified.categories,
                                    openingHours = stop.verified.openingHours,
                                    origin = GuidePlaceOrigin.PROVIDER,
                                    attribution = stop.attribution,
                                )
                            },
                            visitMinutes = planner.trip.value.draft
                                .visitMinutesFor(place.placeId),
                            id = ++requestSeq,
                        )
                        open(Destination.GUIDE)
                    },
                    onViewPlaceOnMap = { place ->
                        exploreRequest = ExploreRequest(
                            place = Place(
                                id = place.placeId,
                                name = place.name,
                                formattedAddress = place.formattedAddress,
                                point = place.point,
                                city = place.city,
                                district = place.district,
                                country = place.country,
                            ),
                            id = ++requestSeq,
                        )
                        // Switch tabs without popping, so Planner state is preserved.
                        openTab(Destination.EXPLORE)
                    },
                    onViewRoute = { overlay ->
                        itineraryRequest = ItineraryMapRequest(overlay, ++requestSeq)
                        openTab(Destination.EXPLORE)
                    },
                )
            }
            composable(Destination.LENS.route) {
                // P6.1-P6.7: camera, gallery, contextual analysis and travel actions.
                LensScreen(
                    onViewOnMap = { point, label ->
                        // Reuse the Explore map contract the Planner already uses.
                        exploreRequest = ExploreRequest(
                            place = Place(
                                id = "lens:$requestSeq",
                                name = label.ifBlank { "From Travel Lens" },
                                formattedAddress = "",
                                point = point,
                                city = null,
                                district = null,
                                country = null,
                            ),
                            id = ++requestSeq,
                        )
                        // Switch tabs without popping, so Planner state is preserved.
                        openTab(Destination.EXPLORE)
                    },
                    onAddToTrip = { candidate ->
                        // Appends through the draft action, which owns duplicate prevention
                        // and the 10-waypoint ceiling.
                        planner.addToTrip(
                            PlaceRecommendation(
                                placeId = candidate.placeId,
                                name = candidate.name,
                                point = candidate.point,
                            ),
                        )
                        planner.setMode(PlannerMode.TRIP)
                        // Show the trip so the append is visible rather than silent.
                        openTab(Destination.PLANNER)
                    },
                    onOpenGuide = { candidate ->
                        // A user-confirmed, provider-backed landmark is a valid destination.
                        guideRequest = GuideRequest(
                            destination = GuideDestination(
                                placeId = candidate.placeId,
                                name = candidate.name,
                                formattedAddress = candidate.formattedAddress,
                                point = candidate.point,
                                categories = candidate.categories,
                                openingHours = candidate.openingHours,
                                origin = GuidePlaceOrigin.PROVIDER,
                            ),
                            id = ++requestSeq,
                        )
                        open(Destination.GUIDE)
                    },
                )
            }
            composable(Destination.QUEST.route) {
                // P8.6–P8.7: Adventure Mode. Destinations are only ever provider-backed, so a
                // quest with no provider place simply has no Map/Trip/Guide action.
                QuestScreen(
                    viewModel = questViewModel,
                    onViewOnMap = { place ->
                        exploreRequest = ExploreRequest(place = place, id = ++requestSeq)
                        openTab(Destination.EXPLORE)
                    },
                    onAddToTrip = { place ->
                        planner.addToTrip(
                            PlaceRecommendation(
                                placeId = place.placeId,
                                name = place.name,
                                point = place.point,
                            ),
                        )
                        planner.setMode(PlannerMode.TRIP)
                        openTab(Destination.PLANNER)
                    },
                    onOpenGuide = { place ->
                        guideRequest = GuideRequest(
                            destination = GuideDestination(
                                placeId = place.id,
                                name = place.displayTitle,
                                formattedAddress = place.formattedAddress,
                                point = place.point,
                                origin = GuidePlaceOrigin.PROVIDER,
                            ),
                            id = ++requestSeq,
                        )
                        // A guide is not proof of a visit; quest progress is untouched.
                        open(Destination.GUIDE)
                    },
                )
            }
            composable(Destination.TRIPS.route) {
                // P9.6: saved trips, places, discoveries, journal and adventure history.
                TripsScreen(
                    viewModel = tripsViewModel,
                    onOpenTrip = { trip ->
                        // Resuming restores the stored plan and snapshot; nothing is fetched.
                        planner.resumeTrip(trip)
                        planner.setMode(PlannerMode.TRIP)
                        openTab(Destination.PLANNER)
                    },
                    onViewPlace = { place ->
                        exploreRequest = ExploreRequest(
                            place = Place(
                                id = place.placeId,
                                name = place.name,
                                formattedAddress = place.address,
                                point = place.point,
                                city = place.city,
                                district = place.district,
                                country = place.country,
                            ),
                            id = ++requestSeq,
                        )
                        openTab(Destination.EXPLORE)
                    },
                    onOpenDiscovery = { discovery ->
                        // A saved landmark with a provider record is a guide destination.
                        val placeId = discovery.placeId
                        val point = discovery.placePoint
                        if (placeId != null && point != null) {
                            guideRequest = GuideRequest(
                                destination = GuideDestination(
                                    placeId = placeId,
                                    name = discovery.placeName ?: discovery.title,
                                    formattedAddress = "",
                                    point = point,
                                    origin = GuidePlaceOrigin.PROVIDER,
                                ),
                                id = ++requestSeq,
                            )
                            open(Destination.GUIDE)
                        }
                    },
                    onOpenQuest = { openTab(Destination.QUEST) },
                )
            }
            composable(Destination.PROFILE.route) {
                // P9.9: local traveler profile with statistics derived from real records.
                TravelerProfileScreen(
                    viewModel = profileViewModel,
                    themeMode = themeMode,
                    onThemeModeChange = onThemeModeChange,
                    onOpenAchievements = {
                        // Achievements live on the Quest tab; jump there rather than duplicate it.
                        openTab(Destination.QUEST)
                    },
                    onOpenCollection = { openTab(Destination.TRIPS) },
                    onOpenAbout = {
                        // The About dialog is part of the profile screen itself.
                        open(Destination.PROFILE)
                    },
                    // P10.1 account settings, shown only for a real account.
                    account = account,
                    workspace = workspace,
                    onChangePassword = onChangePassword,
                    onSignOut = onSignOut,
                )
            }
            composable(Destination.GUIDE.route) {
                // P7: the tour guide for one destination. Opened from Explore, Lens or the
                // active trip; without a destination it stays an explanatory empty state.
                val request = guideRequest
                if (request == null) {
                    ScoutEmptyState(
                        title = "Your local guide",
                        body = "Choose a place in Explore, Lens or your trip to start a guided tour.",
                        mood = ScoutMood.Idle,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    TourGuideScreen(
                        destination = request.destination,
                        itineraryStops = request.itineraryStops,
                        visitMinutes = request.visitMinutes,
                        onBack = {
                            // Returning keeps the originating surface; its state was never
                            // discarded, so Back is a plain pop.
                            nav.popBackStack()
                        },
                        onViewOnMap = { place ->
                            // Same contract Lens and the Planner use for a provider place.
                            exploreRequest = ExploreRequest(
                                place = Place(
                                    id = place.placeId,
                                    name = place.name,
                                    formattedAddress = place.verified.formattedAddress,
                                    point = place.point,
                                    city = place.verified.city,
                                    district = place.verified.district,
                                    country = place.verified.country,
                                ),
                                id = ++requestSeq,
                            )
                            // Return directly to the Explore map so the place is focused immediately.
                            nav.popBackStack(Destination.EXPLORE.route, inclusive = false)
                        },
                        onAddToTrip = { place ->
                            // The draft action owns duplicate prevention and the waypoint
                            // ceiling, so a guide-discovered place is added exactly like any other.
                            planner.addToTrip(place)
                            planner.setMode(PlannerMode.TRIP)
                            openTab(Destination.PLANNER)
                        },
                        viewModel = guideViewModel,
                    )
                }
            }
        }
    }
}
