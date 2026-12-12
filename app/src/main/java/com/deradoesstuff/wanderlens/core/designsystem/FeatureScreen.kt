package com.deradoesstuff.wanderlens.core.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Composable
fun FeatureScreen(title: String, phase: String, description: String) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color(0xFFF7F6F2),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(phase, style = MaterialTheme.typography.labelLarge, color = Color(0xFF222222))
            Text(title, style = MaterialTheme.typography.headlineMedium, color = Color(0xFF222222))
            Text(description, style = MaterialTheme.typography.bodyMedium, color = Color(0xFF3A3A3C))
        }
    }
}
