package com.deradoesstuff.wanderlens

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.deradoesstuff.wanderlens.core.designsystem.AppThemeMode
import com.deradoesstuff.wanderlens.core.designsystem.WanderLensTheme
import com.deradoesstuff.wanderlens.core.navigation.WanderLensApp
import com.deradoesstuff.wanderlens.core.prefs.UserPrefs
import com.deradoesstuff.wanderlens.data.image.WanderImageLoader

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Before any composable: Wikimedia refuses requests without a descriptive User-Agent.
        WanderImageLoader.install(this)
        enableEdgeToEdge()
        setContent {
            val prefs = remember { UserPrefs(applicationContext) }
            var themeMode by remember { mutableStateOf(prefs.themeMode) }
            val systemDark = isSystemInDarkTheme()
            val isDark = when (themeMode) {
                AppThemeMode.SYSTEM -> systemDark
                AppThemeMode.LIGHT -> false
                AppThemeMode.DARK -> true
            }

            val view = LocalView.current
            SideEffect {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !isDark
                controller.isAppearanceLightNavigationBars = !isDark
            }

            WanderLensTheme(dark = isDark) {
                WanderLensApp(
                    themeMode = themeMode,
                    onThemeModeChange = { next ->
                        themeMode = next
                        prefs.themeMode = next
                    },
                )
            }
        }
    }
}
