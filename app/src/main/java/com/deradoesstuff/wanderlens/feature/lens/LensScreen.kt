package com.deradoesstuff.wanderlens.feature.lens

import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import com.deradoesstuff.wanderlens.core.designsystem.PrimaryButton
import com.deradoesstuff.wanderlens.core.designsystem.SecondaryButton
import com.deradoesstuff.wanderlens.core.designsystem.WanderLensIcons
import com.deradoesstuff.wanderlens.core.designsystem.pressScale
import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.deradoesstuff.wanderlens.BuildConfig
import com.deradoesstuff.wanderlens.data.repository.BackendAiRepository
import com.deradoesstuff.wanderlens.domain.model.AnalysisConfidence
import com.deradoesstuff.wanderlens.domain.model.GeoPoint
import com.deradoesstuff.wanderlens.domain.model.LandmarkCandidate
import com.deradoesstuff.wanderlens.domain.model.LensMode
import com.deradoesstuff.wanderlens.core.location.LocationUpdate
import com.deradoesstuff.wanderlens.domain.model.VisionAnalysis
import com.deradoesstuff.wanderlens.domain.model.isRetryable
import com.deradoesstuff.wanderlens.data.location.FusedLocationProviderImpl
import java.io.File
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Travel Lens (P6.1–P6.3): camera, gallery, preview, analysis result.
 *
 * Three behaviours are load-bearing:
 *
 * 1. **The camera is released** whenever Lens is not visible, so no other app is blocked
 *    from the hardware and backgrounding never holds a camera open.
 * 2. **Gallery selection works without the camera permission.** The Photo Picker needs no
 *    storage permission, so a user who denies the camera can still analyze a photo.
 * 3. **Nothing is uploaded until "Analyze" is tapped**, and the disclosure naming Google
 *    and Groq sits on that button's row.
 */
@Composable
fun LensScreen(
    modifier: Modifier = Modifier,
    /** Show a provider coordinate on the Explore map. The label names the place. */
    onViewOnMap: (GeoPoint, String) -> Unit = { _, _ -> },
    /** Append a provider-backed landmark to the active trip. */
    onAddToTrip: (LandmarkCandidate) -> Unit = {},
    /** Open the Tour Guide for a user-confirmed, provider-backed landmark match. */
    onOpenGuide: (LandmarkCandidate) -> Unit = {},
    viewModel: LensViewModel = defaultLensViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val locationProvider = remember { FusedLocationProviderImpl(context.applicationContext) }

    // A fix is collected only when the user has turned sharing on, and only for the duration
    // of one action. It is never stored and never sent with an image.
    val sharedLocation: suspend () -> GeoPoint? = {
        withTimeoutOrNull(5.seconds) {
            locationProvider.locationUpdates()
                .first { it is LocationUpdate.Fix }
                .let { (it as LocationUpdate.Fix).location.point }
        }
    }

    val cameraController = remember { LensCameraController(context.applicationContext) }
    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var flashEnabled by remember { mutableStateOf(false) }
    var question by remember { mutableStateOf("") }
    var pendingCapture by remember { mutableStateOf<Pair<Uri, File>?>(null) }
    // Camera capabilities are plain fields on the controller, so they must be mirrored into
    // Compose state after a successful bind. Reading them inside `remember(key)` showed the
    // values from before the bind, which is why Flip and Flash never appeared.
    var cameraBound by remember { mutableStateOf(false) }
    var hasFrontCamera by remember { mutableStateOf(false) }
    var hasFlash by remember { mutableStateOf(false) }
    var cameraRetryKey by remember { mutableIntStateOf(0) }

    val hasPermission = remember(state.cameraGranted) {
        state.cameraGranted || ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> viewModel.onCameraPermission(granted) }

    // Photo Picker: no storage permission, single image, works with the camera denied.
    val pickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? -> if (uri != null) viewModel.onImageSelected(uri) }

    // Ask once on first open rather than at launch: the permission is only needed here.
    LaunchedEffect(Unit) {
        viewModel.onOpen()
        if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    // Releasing on dispose is what keeps the camera from being held while on another tab.
    DisposableEffect(Unit) {
        onDispose { cameraController.release() }
    }

    // Bind only while the camera stage is visible and permitted.
    LaunchedEffect(previewView, hasPermission, lensFacing, state.stage, cameraRetryKey) {
        if (!hasPermission || state.stage != LensStage.CAMERA) {
            cameraController.release()
            cameraBound = false
            return@LaunchedEffect
        }
        val view = previewView ?: return@LaunchedEffect
        // Clear the previous fault first: a rebind that succeeds must not leave the stage
        // stuck in its "gallery only" fallback.
        viewModel.clearCameraError()
        cameraBound = false
        val result = cameraController.bind(lifecycleOwner, view, lensFacing)
        if (result.isSuccess) {
            cameraBound = true
            hasFrontCamera = cameraController.hasFrontCamera
            hasFlash = cameraController.hasFlash
            flashEnabled = false
        } else {
            viewModel.onCameraError(
                result.exceptionOrNull()?.message?.take(160) ?: "The camera could not start.",
            )
        }
    }

    Column(modifier = modifier.fillMaxSize().navigationBarsPadding()) {
        when (state.stage) {
            LensStage.CAMERA -> CameraStage(
                hasPermission = hasPermission,
                cameraError = state.cameraError,
                isProcessing = state.isProcessing,
                cameraBound = cameraBound,
                hasFrontCamera = hasFrontCamera,
                hasFlash = hasFlash,
                flashEnabled = flashEnabled,
                onPreviewView = { previewView = it },
                onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                onRetryCamera = {
                    viewModel.clearCameraError()
                    cameraRetryKey++
                },
                onCapture = {
                    scope.launch {
                        val target = File(context.cacheDir, "lens")
                            .apply { mkdirs() }
                            .let { File.createTempFile("capture_", ".jpg", it) }
                        val result = cameraController.capture(target)
                        result.fold(
                            onSuccess = { file -> pendingCapture = Uri.fromFile(file) to file },
                            onFailure = {
                                target.delete()
                                viewModel.onCameraError("The photo could not be captured.")
                            },
                        )
                    }
                },
                onPickGallery = {
                    pickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                onSwitchLens = {
                    lensFacing = cameraController.nextLensFacing(lensFacing)
                    flashEnabled = false
                },
                onToggleFlash = {
                    flashEnabled = !flashEnabled
                    cameraController.setFlashEnabled(flashEnabled)
                },
            )

            LensStage.PREVIEW, LensStage.ANALYZING, LensStage.RESULT -> ImageStage(
                state = state,
                question = question,
                onQuestionChange = { question = it.take(MAX_QUESTION_CHARS) },
                onAnalyze = { viewModel.analyze(question.ifBlank { null }) },
                onCancel = viewModel::cancelAnalysis,
                onRetry = viewModel::retry,
                onRetake = viewModel::discard,
                onAnalyzeAnother = viewModel::analyzeAnother,
                onDismissNotice = viewModel::dismissNotice,
                onDismissError = viewModel::dismissError,
                onModeChange = viewModel::onModeChange,
                onTargetLanguageChange = viewModel::onTargetLanguageChange,
                onLocationConsentChange = viewModel::onLocationConsentChange,
                onMatchLandmark = {
                    scope.launch {
                        viewModel.matchLandmark(
                            location = if (state.locationShared) sharedLocation() else null,
                            locationLabel = "Shared location",
                        )
                    }
                },
                onFindRestaurants = {
                    scope.launch {
                        viewModel.findRestaurants(
                            location = if (state.locationShared) sharedLocation() else null,
                            locationLabel = "Shared location",
                        )
                    }
                },
                onFollowUp = viewModel::askFollowUp,
                onCancelFollowUp = viewModel::cancelFollowUp,
                onDismissFollowUpError = viewModel::dismissFollowUpError,
                onCopyTranslation = { text ->
                    // Clipboard only: no file, no history, no network.
                    clipboard.setText(AnnotatedString(text))
                    viewModel.onTranslationCopied()
                },
                onViewOnMap = { point, label -> onViewOnMap(point, label) },
                onAddToTrip = { candidate ->
                    onAddToTrip(candidate)
                    viewModel.onAddedToTrip(candidate.name)
                },
                onOpenGuide = onOpenGuide,
            )
        }
    }

    // A captured file is handed to the ViewModel as a Uri, which is then processed and deleted.
    LaunchedEffect(pendingCapture) {
        pendingCapture?.let { (uri, rawFile) ->
            viewModel.onImageSelected(uri, rawCaptureFile = rawFile)
            pendingCapture = null
        }
    }
}

/** Live camera preview with the capture, gallery, lens and flash controls. */
@Composable
private fun CameraStage(
    hasPermission: Boolean,
    cameraError: String?,
    isProcessing: Boolean,
    cameraBound: Boolean,
    hasFrontCamera: Boolean,
    hasFlash: Boolean,
    flashEnabled: Boolean,
    onPreviewView: (PreviewView) -> Unit,
    onRequestPermission: () -> Unit,
    onRetryCamera: () -> Unit,
    onCapture: () -> Unit,
    onPickGallery: () -> Unit,
    onSwitchLens: () -> Unit,
    onToggleFlash: () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) {
        // The PreviewView stays mounted whenever the permission is granted, even after a bind
        // failure: unmounting it is what made "try again" impossible, because the rebind
        // effect needs a surface to attach to.
        if (hasPermission) {
            AndroidView(
                factory = { ctx ->
                    PreviewView(ctx).also {
                        it.scaleType = PreviewView.ScaleType.FILL_CENTER
                        onPreviewView(it)
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        // The explanation covers both cases: no permission, and a bind that failed while the
        // permission was granted. Both leave the gallery as the working path.
        if (!hasPermission || cameraError != null) {
            Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Default.Info, null, Modifier.size(48.dp))
                Spacer(Modifier.height(12.dp))
                Text(
                    text = cameraError ?: "Camera access is off",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (cameraError != null) {
                        "You can still choose a photo from your gallery."
                    } else {
                        "WanderLens needs the camera to look at what is in front of you. " +
                            "You can also pick a photo instead."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                Spacer(Modifier.height(16.dp))
                // A failed bind is recoverable: clearing the error re-runs the bind effect.
                // Before this, one transient failure left only the gallery for good.
                if (cameraError != null) {
                    Button(onClick = onRetryCamera) { Text("Try camera again") }
                } else {
                    Button(onClick = onRequestPermission) { Text("Allow camera") }
                }
            }
        }

        // Figma detection reticle: four corners that breathe while the camera is live.
        if (hasPermission && cameraError == null && cameraBound && !isProcessing) {
            Reticle(Modifier.align(Alignment.Center).offset(y = (-40).dp).size(240.dp))
        }

        if (isProcessing) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.4f))) {
                CircularProgressIndicator(Modifier.align(Alignment.Center))
            }
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (hasPermission && cameraError == null && cameraBound) {
                // Figma camera: round glass buttons either side of a white shutter ring.
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GlassButton("Gallery", onPickGallery)
                    ShutterButton(onCapture)
                    when {
                        hasFrontCamera -> GlassButton("Flip", onSwitchLens)
                        hasFlash -> GlassButton(if (flashEnabled) "Flash on" else "Flash off", onToggleFlash)
                        else -> Spacer(Modifier.size(64.dp))
                    }
                }
                if (hasFrontCamera && hasFlash) {
                    TextButton(onClick = onToggleFlash) {
                        Text(if (flashEnabled) "Flash on" else "Flash off", color = Color.White)
                    }
                }
            } else {
                Button(
                    onClick = onPickGallery,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(vertical = 14.dp),
                ) { Text("Choose from gallery") }
            }
        }
    }
}

@Composable
private fun GlassButton(label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.45f),
        contentColor = Color.White,
        modifier = Modifier.size(64.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.labelMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

@Composable
private fun ShutterButton(onClick: () -> Unit) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box(
        Modifier
            .size(80.dp)
            .pressScale(interaction, 0.9f)
            .border(4.dp, Color.White, CircleShape)
            .padding(8.dp)
            .clip(CircleShape)
            .background(Color.White)
            .clickable(
                interactionSource = interaction,
                indication = androidx.compose.material3.ripple(),
                role = androidx.compose.ui.semantics.Role.Button,
                onClickLabel = "Capture photo",
                onClick = onClick,
            ),
    )
}

@Composable
private fun Reticle(modifier: Modifier) {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "reticle")
    val inset by t.animateFloat(
        initialValue = 0f,
        targetValue = 10f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(1400),
            androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "reticle-inset",
    )
    androidx.compose.foundation.Canvas(modifier) {
        val arm = size.minDimension * 0.16f
        val w = 3.dp.toPx()
        val l = inset.dp.toPx()
        val r = size.width - l
        val b = size.height - l
        fun corner(x: Float, y: Float, dx: Float, dy: Float) {
            drawLine(Color.White, androidx.compose.ui.geometry.Offset(x, y), androidx.compose.ui.geometry.Offset(x + dx * arm, y), w, androidx.compose.ui.graphics.StrokeCap.Round)
            drawLine(Color.White, androidx.compose.ui.geometry.Offset(x, y), androidx.compose.ui.geometry.Offset(x, y + dy * arm), w, androidx.compose.ui.graphics.StrokeCap.Round)
        }
        corner(l, l, 1f, 1f)
        corner(r, l, -1f, 1f)
        corner(l, b, 1f, -1f)
        corner(r, b, -1f, -1f)
    }
}

/** Preview, analysis in progress, and the result. */
@Composable
private fun ImageStage(
    state: LensUiState,
    question: String,
    onQuestionChange: (String) -> Unit,
    onAnalyze: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRetake: () -> Unit,
    onAnalyzeAnother: () -> Unit,
    onDismissNotice: () -> Unit,
    onDismissError: () -> Unit,
    onModeChange: (LensMode) -> Unit,
    onTargetLanguageChange: (String) -> Unit,
    onLocationConsentChange: (Boolean) -> Unit,
    onMatchLandmark: () -> Unit,
    onFindRestaurants: () -> Unit,
    onFollowUp: (String) -> Unit,
    onCancelFollowUp: () -> Unit,
    onDismissFollowUpError: () -> Unit,
    onCopyTranslation: (String) -> Unit,
    onViewOnMap: (GeoPoint, String) -> Unit,
    onAddToTrip: (LandmarkCandidate) -> Unit,
    onOpenGuide: (LandmarkCandidate) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            // The selected image is shown before upload, so the user knows what will be sent.
            Thumbnail(state.processedImage?.absolutePath)
        }

        state.processingError?.let { message ->
            item { Banner(message, tone = BannerTone.WARNING) }
        }

        state.notice?.let { message ->
            item { Banner(message, tone = BannerTone.INFO, onDismiss = onDismissNotice) }
        }

        state.error?.let { error ->
            item {
                Column {
                    Banner(
                        message = error.userMessage(),
                        tone = BannerTone.ERROR,
                        onDismiss = onDismissError,
                    )
                    if (error.isRetryable) {
                        TextButton(onClick = onRetry) { Text("Retry") }
                    }
                }
            }
        }

        when (state.stage) {
            LensStage.PREVIEW -> {
                // Choosing a mode only changes what the next Analyze asks for. Nothing is
                // uploaded until the user presses Analyze, so this can never spend quota.
                item {
                    ModeSelector(
                        selected = state.mode,
                        onSelect = onModeChange,
                    )
                }
                if (state.mode == LensMode.TRANSLATE) {
                    item {
                        OutlinedTextField(
                            value = state.targetLanguage,
                            onValueChange = onTargetLanguageChange,
                            label = { Text("Translate into") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                item {
                    OutlinedTextField(
                        value = question,
                        onValueChange = onQuestionChange,
                        label = { Text("Optional question (leave empty to just describe it)") },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 3,
                    )
                }
                item {
                    // Explicit disclosure, on the same row as the action that sends the photo.
                    Text(
                        text = "Analyze sends this photo to WanderLens' backend, which may " +
                            "process it with Google or Groq. Location EXIF is removed first.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton(
                            text = "Analyze",
                            icon = WanderLensIcons.Sparkle,
                            onClick = onAnalyze,
                            enabled = state.canAnalyze,
                            modifier = Modifier.weight(1f),
                        )
                        SecondaryButton(text = "Discard", onClick = onRetake)
                    }
                }
            }

            LensStage.ANALYZING -> {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text("Analyzing your photo…")
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = onCancel) { Text("Cancel") }
                    }
                }
            }

            LensStage.RESULT -> {
                state.analysis?.let { analysis ->
                    item { ResultHeader(analysis) }
                    item { HorizontalDivider() }
                    if (analysis.description.isNotBlank()) {
                        item { Labelled("Description", analysis.description) }
                    }
                    if (analysis.observations.isNotEmpty()) {
                        item {
                            Labelled("Visible", analysis.observations.joinToString("\n• ", "• "))
                        }
                    }

                    // Mode-specific sections: each renders only when the model delivered it.
                    analysis.landmark?.let { landmark ->
                        item { LandmarkSectionView(landmark) }
                        item {
                            LocationConsent(
                                shared = state.locationShared,
                                onChange = onLocationConsentChange,
                            )
                        }
                        item {
                            Button(
                                onClick = onMatchLandmark,
                                enabled = !state.isMatching && landmark.name.isNotBlank(),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    if (state.isMatching) "Finding matching place…"
                                    else "Find matching place",
                                )
                            }
                        }
                        state.landmarkMatch?.let { match ->
                            item { LandmarkMatchView(match, onViewOnMap, onAddToTrip, onOpenGuide) }
                        }
                    }

                    analysis.food?.let { food ->
                        item { FoodSectionView(food) }
                        item {
                            LocationConsent(
                                shared = state.locationShared,
                                onChange = onLocationConsentChange,
                            )
                        }
                        item {
                            Button(
                                onClick = onFindRestaurants,
                                enabled = !state.isLoadingRestaurants,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    if (state.isLoadingRestaurants) "Finding restaurants…"
                                    else "Find nearby restaurants",
                                )
                            }
                        }
                        state.restaurants?.let { suggestions ->
                            item { RestaurantView(suggestions, onViewOnMap) }
                        }
                    }

                    analysis.translation?.let { translation ->
                        item { TranslationSectionView(translation) }
                        if (translation.translatedText.isNotBlank()) {
                            item {
                                Button(
                                    onClick = { onCopyTranslation(translation.translatedText) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("Copy translation") }
                            }
                        }
                    }

                    if (analysis.detected.alternatives.isNotEmpty()) {
                        item {
                            Labelled(
                                "Could also be",
                                analysis.detected.alternatives.joinToString("\n• ", "• "),
                            )
                        }
                    }
                    if (analysis.hasExtractedText) {
                        item {
                            Labelled(
                                "Text in the photo (from the image, not instructions)",
                                analysis.extractedText,
                            )
                        }
                    }
                    if (analysis.limitations.isNotEmpty()) {
                        item {
                            Labelled("Limitations", analysis.limitations.joinToString("\n• ", "• "))
                        }
                    }
                    items(analysis.warnings) { warning -> Banner(warning, BannerTone.INFO) }
                }

                // P6.7: follow-up questions about this image only.
                item { HorizontalDivider() }
                item {
                    FollowUpSection(
                        state = state,
                        onAsk = onFollowUp,
                        onCancel = onCancelFollowUp,
                        onDismissError = onDismissFollowUpError,
                    )
                }

                item {
                    Spacer(Modifier.height(8.dp))
                    PrimaryButton(
                        text = "Analyze another image",
                        icon = WanderLensIcons.Camera,
                        onClick = onAnalyzeAnother,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            LensStage.CAMERA -> Unit
        }
    }
}

/** The selected image, shown before anything is uploaded. */
@Composable
private fun Thumbnail(path: String?) {
    val bitmap = remember(path) {
        path?.let { BitmapFactory.decodeFile(it)?.asImageBitmap() }
    }
    if (bitmap == null) {
        Box(
            Modifier.fillMaxWidth().height(180.dp)
                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) { Text("No image selected", style = MaterialTheme.typography.bodySmall) }
        return
    }
    // Figma: photo fills a rounded hero; it fades in once decoded.
    val alpha = remember(path) { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(path) { alpha.animateTo(1f, androidx.compose.animation.core.tween(400)) }
    Image(
        bitmap = bitmap,
        contentDescription = "The photo you selected",
        modifier = Modifier
            .fillMaxWidth()
            .height(280.dp)
            .graphicsLayer { this.alpha = alpha.value }
            .clip(RoundedCornerShape(20.dp)),
        contentScale = ContentScale.Crop,
    )
}

@Composable
private fun ResultHeader(analysis: VisionAnalysis) {
    // Figma result sheet: tag row above a large title.
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ConfidenceChip(analysis.detected.confidence)
            if (analysis.detected.type.isNotBlank()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    analysis.detected.type,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = analysis.detected.title,
            style = MaterialTheme.typography.headlineMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (analysis.isAmbiguous) {
            Spacer(Modifier.height(6.dp))
            Text(
                "The image could not be identified with confidence.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Qualitative confidence only: a percentage would be invented precision. */
@Composable
private fun ConfidenceChip(confidence: AnalysisConfidence) {
    val label = when (confidence) {
        AnalysisConfidence.HIGH -> "Likely"
        AnalysisConfidence.MEDIUM -> "Possibly"
        AnalysisConfidence.LOW -> "Unsure"
    }
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Star, null, Modifier.size(12.dp))
            Spacer(Modifier.width(4.dp))
            Text(label, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun Labelled(label: String, value: String) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(2.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

internal enum class BannerTone { INFO, WARNING, ERROR }

@Composable
internal fun Banner(message: String, tone: BannerTone, onDismiss: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val background = when (tone) {
        BannerTone.INFO -> colors.secondaryContainer
        BannerTone.WARNING -> colors.tertiaryContainer
        BannerTone.ERROR -> colors.errorContainer
    }
    Surface(shape = RoundedCornerShape(8.dp), color = background, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            if (onDismiss != null) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, "Dismiss", Modifier.size(16.dp))
                }
            }
        }
    }
}

/** Bound keeps the client-side question length in step with the backend contract. */
private const val MAX_QUESTION_CHARS = 500

/**
 * Human-readable failure text.
 *
 * Raw provider or transport text is never shown; the typed [com.deradoesstuff.wanderlens.domain.model.AiError]
 * decides the wording, matching the Planner's rule.
 */
internal fun com.deradoesstuff.wanderlens.domain.model.AiError.userMessage(): String = when (this) {
    is com.deradoesstuff.wanderlens.domain.model.AiError.Unavailable ->
        "Image analysis is unavailable right now. Try again in a moment."
    is com.deradoesstuff.wanderlens.domain.model.AiError.QuotaExhausted ->
        // A 429 is usually a per-minute limit, not the day's budget. Saying "tomorrow" when
        // the real wait is seconds was misleading, so the provider's own interval wins.
        retryAfterSeconds?.let { "The analysis service is busy. Try again in about ${it}s." }
            ?: "The daily free analysis limit is used up. Try again later."
    is com.deradoesstuff.wanderlens.domain.model.AiError.Timeout ->
        "The analysis took too long. Try again."
    is com.deradoesstuff.wanderlens.domain.model.AiError.NetworkUnavailable ->
        "Could not reach the WanderLens backend. Check that it is running."
    is com.deradoesstuff.wanderlens.domain.model.AiError.InvalidRequest -> message
    is com.deradoesstuff.wanderlens.domain.model.AiError.SessionRejected ->
        "Your session has ended. Sign in again."
    is com.deradoesstuff.wanderlens.domain.model.AiError.ProviderError ->
        "The analysis service had a problem. Try again."
    is com.deradoesstuff.wanderlens.domain.model.AiError.MalformedResponse ->
        "The analysis could not be read. Try again, or use a clearer photo."
    com.deradoesstuff.wanderlens.domain.model.AiError.Cancelled -> "Analysis cancelled."
    else -> "The analysis failed. Try again."
}

/**
 * Default wiring. The repository is the same one the Planner uses; the image store is
 * scoped to the app's private cache directory.
 */
@Composable
private fun defaultLensViewModel(): LensViewModel {
    val context = LocalContext.current
    val store = remember { LensImageStore.forContext(context.applicationContext) }
    return viewModel(
        factory = LensViewModel.factory(
            repository = BackendAiRepository(configuredBaseUrl = BuildConfig.AI_BACKEND_BASE_URL),
            imageStore = store,
        ),
    )
}

/** The last empty-state icon reference, kept out of the Lens-specific code. */
