package com.deradoesstuff.wanderlens.feature.explore

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun ExploreScreen(onPlanner: () -> Unit, onGuide: () -> Unit, vm: ExploreViewModel = viewModel()) {
    val query by vm.query.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("DISCOVER YOUR WORLD", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text("Every journey starts somewhere.", style = MaterialTheme.typography.headlineMedium)
        OutlinedTextField(value = query, onValueChange = vm::updateQuery, modifier = Modifier.fillMaxWidth(), label = { Text("What do you want to explore?") }, supportingText = { Text("Draft only · search arrives in P3/P5") }, singleLine = true)
        Card(Modifier.fillMaxWidth().height(220.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
            Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
                Text("Map workspace", style = MaterialTheme.typography.titleLarge)
                Text("P2 · Interactive map and GPS")
                Spacer(Modifier.height(12.dp)); Text("No live map or location data yet.")
            }
        }
        Button(onClick = onPlanner, modifier = Modifier.fillMaxWidth()) { Text("Open AI Planner") }
        OutlinedButton(onClick = onGuide, modifier = Modifier.fillMaxWidth()) { Text("Open Tour Guide") }
        Text("P1 Foundation · Prototype shell", style = MaterialTheme.typography.labelMedium)
    }
}
