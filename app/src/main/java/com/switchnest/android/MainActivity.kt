package com.switchnest.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

object Foundation {
    val modules = listOf("FTP Manager", "Homebrew Manager", "Offline Hotspot", "Payload Loader", "NS2JB", "USB Bridge")
    const val connectionStatus = "Not connected"
}
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF65E5AE), background = Color(0xFF10151E), surface = Color(0xFF1A2430))) { Dashboard() } }
    }
}
@Composable
fun Dashboard() {
    Scaffold { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("SwitchNest", style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.primary)
            Text("Android Edition • 0.1.0-alpha")
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) { Text("Connection status"); Text(Foundation.connectionStatus); Text("Phase 1 — networking not implemented") } }
            Foundation.modules.forEach { module ->
                OutlinedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) { Text(module, style = MaterialTheme.typography.titleMedium); Text("Planned — not available yet") } }
            }
        }
    }
}
