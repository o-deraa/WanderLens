package com.deradoesstuff.wanderlens

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.deradoesstuff.wanderlens.core.designsystem.WanderLensTheme
import com.deradoesstuff.wanderlens.core.navigation.WanderLensApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { WanderLensTheme { WanderLensApp() } }
    }
}
