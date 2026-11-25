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
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF65E5AE), background = Color(0xFF10151E), surface = Color(0xFF1A2430))) {
                Dashboard(service?.ui ?: if (error.isEmpty()) HotspotUi() else HotspotUi(HotspotState.ERROR, message = error), ::requestHotspot, ::stopHotspot, service?.diagnostics ?: "Not checked", service?.checking ?: false, { service?.checkNetwork() }, { service?.checkFtp(it) }, service?.dnsStatus ?: "DNS stopped", { service?.startDns(it) }, { service?.stopDns() }, service?.detectedIp.orEmpty(), service?.hotspotIp.orEmpty(), { service?.discoverSwitch() }, { service?.detectHotspotIp() }, service?.httpStatus ?: "Local HTTP test stopped", { service?.startHttp() }, { service?.stopHttp() })
            }
        }
    }
}
@Composable
fun Dashboard(hotspot: HotspotUi, start: () -> Unit, stop: () -> Unit, diagnostics: String, checking: Boolean, checkNetwork: () -> Unit, checkFtp: (String) -> Unit, dnsStatus: String, startDns: (String) -> Unit, stopDns: () -> Unit, detectedIp: String, hotspotIp: String, discover: () -> Unit, detectHotspot: () -> Unit, httpStatus: String, startHttp: () -> Unit, stopHttp: () -> Unit) {
    var ip by remember { mutableStateOf("") }
    var dnsIp by remember { mutableStateOf("") }
    LaunchedEffect(detectedIp) { if (detectedIp.isNotEmpty()) ip = detectedIp }
    LaunchedEffect(hotspotIp) { if (hotspotIp.isNotEmpty()) dnsIp = hotspotIp }
    LaunchedEffect(hotspot.state) { if (hotspot.state == HotspotState.ACTIVE) detectHotspot() else { ip = ""; dnsIp = "" } }
    Scaffold { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("SwitchNest", style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.primary)
            Text("Android Edition • ${BuildConfig.VERSION_NAME}")
            Text("Phase 2B.17 • ${BuildConfig.GIT_COMMIT}")
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) { Text("Connection status"); Text(hotspot.message) } }
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Offline Hotspot", style = MaterialTheme.typography.titleMedium)
                    if (hotspot.state == HotspotState.ACTIVE) {
                        WifiCredentials(hotspot.ssid, hotspot.password)
                        Text("Internet isolation: local-only API; device verification pending")
                    }
                    Button(onClick = start, enabled = hotspot.state == HotspotState.OFF || hotspot.state == HotspotState.ERROR) { Text("Start hotspot") }
                    OutlinedButton(onClick = stop, enabled = hotspot.state == HotspotState.ACTIVE || hotspot.state == HotspotState.STARTING) { Text("Stop hotspot") }
                    Text("Hotspot runs in a foreground service while active.")
                    if (hotspot.state == HotspotState.ACTIVE) {
                        OutlinedButton(onClick = checkNetwork, enabled = !checking) { Text("DNS / network diagnostics") }
                        OutlinedButton(onClick = discover, enabled = !checking) { Text("Find My Switch IP") }
                        Text("Start the FTP server on your Switch 2 first.")
                        Text("Direct-IP test: connect the console to this hotspot, note any internet-check error, then check whether FTP remains reachable. No DNS override or internet forwarding is required for local FTP itself.")
                        OutlinedTextField(value = ip, onValueChange = { ip = it }, label = { Text("Switch 2 IPv4 address") }, singleLine = true)
                        OutlinedButton(onClick = { checkFtp(ip) }, enabled = !checking) { Text("Check Switch FTP") }
                        Text(diagnostics)
                        OutlinedButton(onClick = detectHotspot) { Text("Detect hotspot IPv4") }
                        OutlinedTextField(value = dnsIp, onValueChange = { dnsIp = it }, label = { Text("Phone hotspot IPv4") }, singleLine = true)
                        OutlinedButton(onClick = { startDns(dnsIp) }) { Text("Start local DNS") }
                        OutlinedButton(onClick = stopDns) { Text("Stop local DNS") }
                        Text(dnsStatus)
                        Text("Experimental DNS: Android controls hotspot DHCP and system DNS. Port 53 was denied on the tested Xperia; leave custom DNS stopped for direct-IP testing.")
                        OutlinedButton(onClick = startHttp) { Text("Start compatibility HTTP") }
                        OutlinedButton(onClick = stopHttp) { Text("Stop local HTTP test") }
                        Text(httpStatus)
                    }

                }
            }
            Foundation.modules.drop(1).forEach { module ->
                OutlinedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) { Text(module, style = MaterialTheme.typography.titleMedium); Text("Planned — not available yet") } }
            }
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
