package com.deradoesstuff.wanderlens.feature.onboarding

import android.Manifest
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.deradoesstuff.wanderlens.R
import com.deradoesstuff.wanderlens.core.designsystem.PrimaryButton
import com.deradoesstuff.wanderlens.core.designsystem.SecondaryButton
import com.deradoesstuff.wanderlens.core.designsystem.WanderLensIcons
import com.deradoesstuff.wanderlens.core.prefs.HomeCity
import com.deradoesstuff.wanderlens.feature.explore.openAppSettings
import com.deradoesstuff.wanderlens.feature.explore.openLocationSettings
import kotlinx.coroutines.launch

/** Warm off-white page tint matching the reference design. */
private val WarmPage = Color(0xFFF8F7F4)

/** The signature user location blue (#1A73E8). */
private val UserBlue = Color(0xFF1A73E8)

/**
 * State for the location gate shown when opening the app without location active.
 */
data class LocationGateState(
    /** True when location permission was permanently denied and app settings must be opened. */
    val blocked: Boolean = false,
    /** True when permission is granted but device location services (GPS) are turned off. */
    val locationServicesOff: Boolean = false,
)

/**
 * Full-screen Location Priming Gate matching the reference visual layout.
 */
@Composable
fun LocationPermissionGate(
    onAllow: () -> Unit,
    onNotNow: () -> Unit,
    modifier: Modifier = Modifier,
    blocked: Boolean = false,
    locationServicesOff: Boolean = false,
    onCityChosen: ((HomeCity) -> Unit)? = null,
    searchCity: (suspend (String) -> HomeCity?)? = null,
    onBack: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    var denied by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var notFound by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        if (result.values.any { it }) {
            onAllow()
        } else {
            denied = true
            if (searchCity != null && onCityChosen != null) picking = true
        }
    }

    val isBlocked = blocked || (denied && activity?.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION) == false)

    Box(modifier.fillMaxSize().background(WarmPage)) {
        MapIllustration(Modifier.fillMaxWidth().fillMaxHeight(0.52f))
        Box(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.52f)
                .background(
                    Brush.verticalGradient(
                        0.55f to Color.Transparent,
                        1f to WarmPage,
                    ),
                ),
        )

        if (onBack != null) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(start = 12.dp, top = 8.dp)
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.85f)),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = Color(0xFF222222),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 28.dp, vertical = 20.dp),
        ) {
            Text("See what’s around you", style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(20.dp))
            PrimingRow(WanderLensIcons.Gem, "Find hidden gems within walking distance")
            PrimingRow(WanderLensIcons.Quests, "Unlock side quests the moment you arrive")
            PrimingRow(
                WanderLensIcons.Lock,
                "Only while the app is open. Never sold, never in the background.",
            )

            if (locationServicesOff) {
                Spacer(Modifier.height(12.dp))
                Text(
                    "Device location is turned off. Turn on location services to see where you are.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (isBlocked) {
                Spacer(Modifier.height(12.dp))
                Text(
                    "Location permission is turned off for WanderLens. Enable it in settings, or pick a city instead.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(20.dp))
            PrimaryButton(
                text = when {
                    locationServicesOff -> "Turn on location"
                    isBlocked -> "Open location settings"
                    else -> "Allow location"
                },
                icon = WanderLensIcons.Navigate,
                onClick = {
                    when {
                        locationServicesOff -> {
                            context.openLocationSettings()
                            onAllow()
                        }
                        isBlocked -> {
                            context.openAppSettings()
                            onAllow()
                        }
                        else -> {
                            launcher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                ),
                            )
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))

            if (!picking) {
                LinkText(
                    text = if (searchCity != null && onCityChosen != null) "Not now — pick a city instead" else "Not now",
                    onClick = {
                        if (searchCity != null && onCityChosen != null) {
                            picking = true
                        } else {
                            onNotNow()
                        }
                    },
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
            } else {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it.take(60); notFound = false },
                    label = { Text("City name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (notFound) {
                    Text(
                        "No city matched that name.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton(
                        text = "Cancel",
                        onClick = { picking = false; query = "" },
                        modifier = Modifier.weight(1f),
                    )
                    PrimaryButton(
                        text = if (searching) "Searching…" else "Use city",
                        onClick = {
                            if (searching || query.isBlank() || searchCity == null || onCityChosen == null) return@PrimaryButton
                            searching = true
                            scope.launch {
                                val city = runCatching { searchCity(query) }.getOrNull()
                                searching = false
                                if (city == null) {
                                    notFound = true
                                } else {
                                    onCityChosen(city)
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                if (picking) "A picked city only changes where the map opens — it is never treated as your position." else "Photos: christian r, consigliere ivan (CC BY-SA 2.0), Bahnfrend (CC BY-SA 4.0), via Wikimedia Commons",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun PrimingRow(icon: ImageVector, text: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun MapIllustration(modifier: Modifier) {
    val pulse = rememberInfiniteTransition(label = "you-pulse")
    val ring by pulse.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "ring",
    )
    val land = Color(0xFFF3F2EE)
    val block = Color(0xFFEBEAE6)
    Box(modifier.background(land)) {
        Canvas(Modifier.fillMaxSize()) {
            val cell = 74.dp.toPx()
            val gap = 10.dp.toPx()
            var y = -cell / 2
            var row = 0
            while (y < size.height) {
                var x = if (row % 2 == 0) -20f else -60f
                while (x < size.width) {
                    drawRoundRect(block, Offset(x, y), Size(cell, cell * 0.8f), CornerRadius(6f))
                    x += cell + gap
                }
                y += cell * 0.8f + gap
                row++
            }
            drawRoundRect(
                Color(0xFFDCE7D5),
                Offset(size.width * 0.72f, size.height * 0.62f),
                Size(cell * 1.4f, cell),
                CornerRadius(8f),
            )
            val river = Path().apply {
                moveTo(size.width * 0.42f, -10f)
                cubicTo(size.width * 0.25f, size.height * 0.25f, size.width * 0.75f, size.height * 0.45f, size.width * 0.5f, size.height * 0.7f)
                cubicTo(size.width * 0.35f, size.height * 0.85f, size.width * 0.6f, size.height, size.width * 0.55f, size.height + 10f)
            }
            drawPath(river, Color(0xFFB8D4E8), style = Stroke(width = 34.dp.toPx(), cap = StrokeCap.Round))
        }
        Box(
            Modifier
                .align(Alignment.Center)
                .offset(y = (-20).dp)
                .size(220.dp)
                .graphicsLayer {
                    scaleX = ring
                    scaleY = ring
                }
                .clip(CircleShape)
                .background(UserBlue.copy(alpha = 0.12f)),
        )
        Canvas(Modifier.align(Alignment.Center).offset(y = (-20).dp).size(72.dp)) {
            val cone = Path().apply {
                moveTo(size.width / 2, size.height / 2)
                lineTo(size.width / 2 - 18.dp.toPx(), 0f)
                lineTo(size.width / 2 + 18.dp.toPx(), 0f)
                close()
            }
            drawPath(cone, UserBlue.copy(alpha = 0.20f))
        }
        Box(
            Modifier
                .align(Alignment.Center)
                .offset(y = (-20).dp)
                .size(28.dp)
                .shadow(4.dp, CircleShape)
                .clip(CircleShape)
                .background(Color.White)
                .padding(4.dp)
                .clip(CircleShape)
                .background(UserBlue),
        )
        PhotoPin(R.drawable.photo_rawon, 56.dp, Modifier.align(Alignment.Center).offset((-96).dp, (-92).dp), 0)
        PhotoPin(R.drawable.welcome_kampung, 56.dp, Modifier.align(Alignment.Center).offset(92.dp, (-40).dp), 1)
        PhotoPin(R.drawable.photo_sampoerna, 56.dp, Modifier.align(Alignment.Center).offset((-60).dp, 88.dp), 2)
    }
}

@Composable
private fun PhotoPin(res: Int, size: Dp, modifier: Modifier, order: Int) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(250L + order * 160L)
        shown = true
    }
    androidx.compose.animation.AnimatedVisibility(
        visible = shown,
        enter = androidx.compose.animation.scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow)) + androidx.compose.animation.fadeIn(),
        modifier = modifier,
    ) {
        Image(
            painter = painterResource(res),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(size)
                .shadow(6.dp, CircleShape)
                .clip(CircleShape)
                .border(3.dp, Color.White, CircleShape),
        )
    }
}

@Composable
private fun LinkText(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge.copy(textDecoration = TextDecoration.Underline),
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 12.dp),
    )
}

@Preview(showBackground = true, heightDp = 880, widthDp = 412)
@Composable
private fun LocationPermissionGatePreview() {
    com.deradoesstuff.wanderlens.core.designsystem.WanderLensTheme(dark = false) {
        LocationPermissionGate(onAllow = {}, onNotNow = {})
    }
}
