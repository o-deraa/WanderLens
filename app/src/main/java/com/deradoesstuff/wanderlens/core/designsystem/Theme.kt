package com.deradoesstuff.wanderlens.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(primary = Color(0xFF23634F), onPrimary = Color.White,
    primaryContainer = Color(0xFFD1EBDD), secondary = Color(0xFF705B34),
    background = Color(0xFFF8F9F5), surface = Color(0xFFF8F9F5), onSurface = Color(0xFF192820))
private val Dark = darkColorScheme(primary = Color(0xFF9BD4B9), primaryContainer = Color(0xFF244E3E),
    background = Color(0xFF101B16), surface = Color(0xFF101B16))
@Composable
fun WanderLensTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) Dark else Light, typography = Typography(), content = content)
}
