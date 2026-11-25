package com.switchnest.android

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.NetworkInterface
import java.net.Inet4Address
import java.net.DatagramSocket
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

object Foundation {
    val modules = listOf("Offline Hotspot", "FTP Manager", "Homebrew Manager")
    const val connectionStatus = "Not connected"
}
enum class HotspotState { OFF, STARTING, ACTIVE, ERROR }
data class HotspotUi(val state: HotspotState = HotspotState.OFF, val ssid: String = "", val password: String = "", val message: String = "Hotspot stopped")

class MainActivity : ComponentActivity() {
    private val permission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val required = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.NEARBY_WIFI_DEVICES else Manifest.permission.ACCESS_FINE_LOCATION
        val granted = grants[required] == true
        if (granted && !isDestroyed) startHotspot()
        else if (!isDestroyed) error = "Wi-Fi permission denied"
    }
    private fun requestHotspot() {
        val required = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.NEARBY_WIFI_DEVICES else Manifest.permission.ACCESS_FINE_LOCATION
        if (checkSelfPermission(required) == PackageManager.PERMISSION_GRANTED) startHotspot()
        else permission.launch(if (Build.VERSION.SDK_INT >= 33) arrayOf(required) else arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, required))
    }
    private var error by mutableStateOf("")
    private fun startHotspot() {
        error = ""
        try { startForegroundService(android.content.Intent(this, HotspotService::class.java)) }
        catch (e: RuntimeException) { error = "Unable to start service: ${e.javaClass.simpleName}" }
    }
    private fun stopHotspot() {
        stopService(android.content.Intent(this, HotspotService::class.java))
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val service = HotspotService.instance
            val appearance = remember { getSharedPreferences("appearance", Context.MODE_PRIVATE) }
            var themeMode by remember { mutableStateOf(runCatching { NestThemeMode.valueOf(appearance.getString("theme", "DARK").orEmpty()) }.getOrDefault(NestThemeMode.DARK)) }
            SwitchNestTheme(themeMode) {
                Dashboard(service?.ui ?: if (error.isEmpty()) HotspotUi() else HotspotUi(HotspotState.ERROR, message = error), ::requestHotspot, ::stopHotspot, service?.diagnostics ?: "Not checked", service?.checking ?: false, { service?.checkNetwork() }, { ip, port -> service?.checkFtp(ip, port) }, service?.dnsStatus ?: "DNS stopped", { service?.startDns(it) }, { service?.stopDns() }, service?.detectedIp.orEmpty(), service?.hotspotIp.orEmpty(), { service?.discoverSwitch() }, { service?.detectHotspotIp() }, service?.httpStatus ?: "Local HTTP test stopped", { service?.resumeHttp() }, { service?.pauseHttp() }, themeMode, { mode -> themeMode = mode; appearance.edit().putString("theme",mode.name).apply() })
            }
        }
    }
}
@Composable
fun Dashboard(hotspot: HotspotUi, start: () -> Unit, stop: () -> Unit, diagnostics: String, checking: Boolean, checkNetwork: () -> Unit, checkFtp: (String, Int) -> Unit, dnsStatus: String, startDns: (String) -> Unit, stopDns: () -> Unit, detectedIp: String, hotspotIp: String, discover: () -> Unit, detectHotspot: () -> Unit, httpStatus: String, startHttp: () -> Unit, stopHttp: () -> Unit, themeMode: NestThemeMode, changeTheme: (NestThemeMode) -> Unit) {
    var ip by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("1337") }
    val context = LocalContext.current
    LaunchedEffect(hotspotIp) { ip = "" }
    LaunchedEffect(detectedIp) { if (detectedIp.isNotEmpty()) ip = detectedIp }
    LaunchedEffect(hotspot.state) { if (hotspot.state == HotspotState.ACTIVE) detectHotspot() else { ip = "" } }
    val prefs = context.getSharedPreferences("hotspot", Context.MODE_PRIVATE)
    var direct by remember { mutableStateOf(prefs.getBoolean("direct", true)) }
    var ssid by remember { mutableStateOf(prefs.getString("ssid", "DIRECT-SN-SwitchNest").orEmpty()) }
    var password by remember { mutableStateOf(prefs.getString("password", "").orEmpty()) }
    val editable = hotspot.state == HotspotState.OFF || hotspot.state == HotspotState.ERROR
    val valid = !direct || (ssid.matches(Regex("DIRECT-[A-Za-z0-9]{2}-.+")) && ssid.toByteArray().size <= 32 && password.length in 8..63 && password.all { it.code in 32..126 })
    var tab by rememberSaveable { mutableStateOf(0) }
    val tabs = listOf("Home","FTP","Homebrew","Settings")
    val symbols = listOf("⌂","⇄","▣","⚙")
    Scaffold(bottomBar = {
        NavigationBar {
            tabs.forEachIndexed { index, label ->
                NavigationBarItem(selected = tab == index,onClick = { tab = index },icon = { Text(symbols[index],style = MaterialTheme.typography.titleLarge) },label = { Text(label, maxLines = 1) })
            }
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                Text("SwitchNest", style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.primary)
                Text(if (tab == 0) "Android Edition • ${BuildConfig.VERSION_NAME}" else tabs[tab], style = MaterialTheme.typography.titleMedium)
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                RetainedPage(tab == 0) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=16.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Offline Hotspot", style = MaterialTheme.typography.titleMedium)
                    val statusColor = when(hotspot.state) {
                        HotspotState.ACTIVE -> MaterialTheme.colorScheme.primary
                        HotspotState.ERROR -> MaterialTheme.colorScheme.error
                        HotspotState.STARTING -> MaterialTheme.colorScheme.tertiary
                        HotspotState.OFF -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Text(hotspot.state.name, color = statusColor, style = MaterialTheme.typography.labelLarge)
                    Text(hotspot.message)
                    Text(hotspotIp.ifEmpty { "Gateway not detected" }, style = MaterialTheme.typography.headlineMedium)
                    Text(if (direct) "Wi-Fi Direct" else "AndroidShare", style = MaterialTheme.typography.bodyMedium)
                }
            }
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Nintendo Switch 2", style = MaterialTheme.typography.titleLarge)
                    Text("FTP endpoint", style = MaterialTheme.typography.labelLarge)
                    Text(if (ip.isBlank()) "Not discovered" else "$ip:$port", style = MaterialTheme.typography.titleMedium)
                    Button(onClick = discover, enabled = hotspot.state == HotspotState.ACTIVE && !checking, modifier = Modifier.fillMaxWidth()) { Text("Find My Switch IP") }
                    Text("Start the FTP server on your Switch 2 first.", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { tab = 1 },modifier = Modifier.weight(1f)) { Text("FTP Manager") }
                        OutlinedButton(onClick = { tab = 2 },modifier = Modifier.weight(1f)) { Text("Homebrew") }
                    }
                }
            }
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Offline Hotspot", style = MaterialTheme.typography.titleMedium)
                    if (hotspot.state == HotspotState.ACTIVE) {
                        var showCredentials by remember { mutableStateOf(false) }
                        OutlinedButton(onClick = { showCredentials = !showCredentials }) { Text(if (showCredentials) "Hide Wi-Fi credentials" else "Show Wi-Fi credentials") }
                        if (showCredentials) WifiCredentials(hotspot.ssid, hotspot.password)
                        Text("Internet isolation: client verification pending; not guaranteed by hotspot mode")
                    }
                    if (editable) {
                        Row { RadioButton(selected = !direct, onClick = { direct = false }); Text("AndroidShare (working fallback)") }
                        Row { RadioButton(selected = direct, onClick = { direct = true }); Text("Wi-Fi Direct (preferred)") }
                        if (direct) {
                            OutlinedTextField(value = ssid, onValueChange = { ssid = it }, label = { Text("Persistent SSID") }, singleLine = true)
                            OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("Password (8–63 ASCII characters)") }, singleLine = true, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
                            Text("Keep Wi-Fi enabled. Gateway persistence passed on Xperia; other devices may differ. Verify isolation before connecting the console.")
                        }
                    }
                    Button(onClick = { prefs.edit().putBoolean("direct", direct).putString("ssid", ssid).putString("password", password).apply(); start() }, enabled = editable && valid) { Text("Start hotspot") }
                    OutlinedButton(onClick = stop, enabled = hotspot.state == HotspotState.ACTIVE || hotspot.state == HotspotState.STARTING) { Text("Stop hotspot") }
                    Text("Hotspot runs in a foreground service while active.")
                    if (hotspot.state == HotspotState.ACTIVE) {
                        OutlinedButton(onClick = checkNetwork, enabled = !checking) { Text("DNS / network diagnostics") }
                        Text("FTP discovery checks ports 1337 and 5000.")
                        OutlinedTextField(value = ip, onValueChange = { ip = it }, label = { Text("Switch 2 IPv4 address") }, singleLine = true)
                        OutlinedTextField(value = port, onValueChange = { port = it }, label = { Text("FTP port") }, singleLine = true)
                        OutlinedButton(onClick = { checkFtp(ip, port.toIntOrNull() ?: 0) }, enabled = !checking) { Text("Check Switch FTP") }
                        Text(diagnostics)
                        OutlinedButton(onClick = detectHotspot) { Text("Detect hotspot IPv4") }
                        Text("Hotspot IPv4: ${hotspotIp.ifEmpty { "Not detected" }}")
                        Text("Switch 2 connection settings", style = MaterialTheme.typography.titleMedium)
                        Text("IP and DNS: Automatic\nProxy: On\nServer: $hotspotIp\nPort: 8080\nAuthentication: Off")
                        OutlinedButton(onClick = { context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Proxy IP", hotspotIp)) }, enabled = hotspotIp.isNotEmpty()) { Text("Copy proxy IP") }
                        OutlinedButton(onClick = startHttp) { Text("Restart compatibility responder") }
                        Text(httpStatus)
                    }

                }
            }

                    }
                }
                RetainedPage(tab == 1) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                        key(hotspotIp, ip, port, hotspot.state) { FtpBrowserPanel(hotspotIp, ip, port.toIntOrNull() ?: 0, hotspot.state == HotspotState.ACTIVE) }
                    }
                }
                RetainedPage(tab == 2) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                        HomebrewManagerPanel(hotspotIp, ip, port.toIntOrNull() ?: 0, hotspot.state == HotspotState.ACTIVE)
                    }
                }
                RetainedPage(tab == 3) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Appearance", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NestThemeMode.values().forEach { mode ->
                            FilterChip(selected = themeMode == mode, onClick = { changeTheme(mode) }, label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) })
                        }
                    }
                }
            }

                        Text("SwitchNest Android ${BuildConfig.VERSION_NAME}")
                        Text("Phase 5.0B • ${BuildConfig.GIT_COMMIT}",style=MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

// Keep managers composed so navigation does not dispose active transfer scopes.
// Hidden pages are not placed, so their ordinary controls cannot receive touches.
@Composable
private fun RetainedPage(visible: Boolean, content: @Composable () -> Unit) {
    Layout(content = content, modifier = if (visible) Modifier.fillMaxSize() else Modifier.size(0.dp)) { measurables, constraints ->
        if (visible) {
            val children = measurables.map { it.measure(constraints) }
            layout(constraints.maxWidth,constraints.maxHeight) { children.forEach { it.placeRelative(0,0) } }
        } else {
            layout(0,0) {}
        }
    }
}

@Composable
fun WifiCredentials(ssid: String, password: String) {
    val context = LocalContext.current
    var show by remember(ssid, password) { mutableStateOf(false) }
    var expanded by remember(ssid, password) { mutableStateOf(false) }
    val qr = remember(ssid, password) { runCatching { WifiQr.bitmap(ssid, password).asImageBitmap() }.getOrNull() }
    fun copy(label: String, value: String) {
        val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText(label, value))
    }
    Text("SSID: $ssid")
    OutlinedButton(onClick = { copy("SSID", ssid) }) { Text("Copy SSID") }
    Text("Password: " + if (show) password else "••••••••")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { show = !show }) { Text(if (show) "Hide" else "Show") }
        OutlinedButton(onClick = { copy("Wi-Fi password", password) }) { Text("Copy password") }
    }
    if (qr != null) {
        Image(qr, contentDescription = "Wi-Fi connection QR code", modifier = Modifier.size(200.dp))
        OutlinedButton(onClick = { expanded = true }) { Text("Enlarge QR code") }
        Text("Scan with your phone camera to connect.")
        if (expanded) AlertDialog(onDismissRequest = { expanded = false }, title = { Text("Scan to connect") }, text = { Image(qr, contentDescription = "Wi-Fi QR code", modifier = Modifier.fillMaxWidth().aspectRatio(1f)) }, confirmButton = { TextButton(onClick = { expanded = false }) { Text("Close") } })
    } else Text("QR code unavailable")
}
