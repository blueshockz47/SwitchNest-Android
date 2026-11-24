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
    private var ui by mutableStateOf(HotspotUi())
    private var reservation: WifiManager.LocalOnlyHotspotReservation? = null
    @Volatile private var generation = 0
    private var detectedIp by mutableStateOf("")
    private var hotspotIp by mutableStateOf("")
    private fun discoverSwitch() {
        if (checking || ui.state != HotspotState.ACTIVE) return
        checking = true
        val token = generation
        diagnostics = "Searching hotspot for FTP servers..."
        Thread {
            val result = runCatching { HotspotDiscovery.find { token == generation } }
            runOnUiThread {
                if (token == generation && !isDestroyed) {
                    val found = result.getOrDefault(emptyList())
                    detectedIp = found.singleOrNull().orEmpty()
                    diagnostics = result.fold({ if (it.isEmpty()) "No FTP server found" else "FTP candidates: ${it.joinToString()} (identity unverified)" }, { it.message ?: "Discovery failed" })
                    checking = false
                }
            }
        }.start()
    }
    private fun detectHotspotIp() {
        hotspotIp = runCatching { HotspotDiscovery.candidates().singleOrNull()?.address?.hostAddress.orEmpty() }.getOrDefault("")
        if (hotspotIp.isEmpty()) diagnostics = "Unique hotspot IPv4 not identified; automatic discovery unavailable"
    }
    private var diagnostics by mutableStateOf("Not checked")
    private var checking by mutableStateOf(false)
    private var dns: DnsService? = null
    private var dnsStatus by mutableStateOf("DNS stopped")
    private val ticker = Handler(Looper.getMainLooper())
    private val refreshDns = object : Runnable {
        override fun run() {
            val service = dns ?: return
            dnsStatus = if (service.isRunning()) "DNS listening; replies: ${service.requests.get()} (routing unverified)" else "DNS listener stopped unexpectedly"
            if (service.isRunning()) ticker.postDelayed(this, 1000)
        }
    }
    private fun stopDns() {
        ticker.removeCallbacks(refreshDns)
        dns?.close()
        dns = null
        dnsStatus = "DNS stopped"
    }
    private fun startDns(ip: String) {
        if (ui.state != HotspotState.ACTIVE) return
        stopDns()
        try {
            val parts = ip.split('.')
            require(parts.size == 4 && parts.all { (it.toIntOrNull() ?: -1) in 0..255 })
            val address = InetAddress.getByAddress(parts.map { it.toInt().toByte() }.toByteArray()) as Inet4Address
            val iface = NetworkInterface.getByInetAddress(address)
            require(iface != null && iface.isUp && !iface.isLoopback && address.isSiteLocalAddress)
            // Do not expose the resolver on an ordinary upstream interface.
            require(iface.name.startsWith("ap") || iface.name.startsWith("swlan") || iface.name.startsWith("softap")) { "Hotspot interface cannot be confirmed" }
            val service = DnsService(address)
            service.start()
            dns = service
            refreshDns.run()
        } catch (e: Exception) { dnsStatus = "DNS unavailable: ${e.message ?: e.javaClass.simpleName}" }
    }
    private fun checkNetwork() {
        if (checking || ui.state != HotspotState.ACTIVE) return
        checking = true
        val token = generation
        Thread {
            val result = runCatching {
                val addresses = NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }.flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>().filter { it.isSiteLocalAddress }.map { it.hostAddress.orEmpty() }
                val port = runCatching { DatagramSocket(null).use { it.bind(InetSocketAddress(InetAddress.getLoopbackAddress(), 53)) } }.isSuccess
                "Local IPv4 candidates: ${addresses.joinToString().ifEmpty { "none" }}\nUDP 53 loopback bind: ${if (port) "available" else "unavailable"}. Hotspot DNS routing not verified."
            }.getOrElse { "Diagnostics unavailable: ${it.javaClass.simpleName}" }
            runOnUiThread { if (token == generation && !isDestroyed) { diagnostics = result; checking = false } }
        }.start()
    }
    private fun checkFtp(ip: String) {
        if (checking || ui.state != HotspotState.ACTIVE) return
        val parts = ip.split('.')
        if (parts.size != 4 || parts.any { it.isEmpty() || it.any { ch -> ch !in '0'..'9' } || (it.toIntOrNull() ?: -1) !in 0..255 }) { diagnostics = "Enter a valid IPv4 address"; return }
        val address = InetAddress.getByAddress(parts.map { it.toInt().toByte() }.toByteArray())
        if (!address.isSiteLocalAddress) { diagnostics = "Only private IPv4 addresses are supported"; return }
        checking = true
        val token = generation
        Thread {
            val result = runCatching { Socket().use { it.connect(InetSocketAddress(address, 5000), 1500); it.soTimeout = 1500; val banner = it.getInputStream().bufferedReader().readLine().orEmpty(); if (banner.startsWith("220")) "FTP service found at $ip:5000; device identity not verified" else "Port reachable, FTP banner not confirmed" } }.getOrElse { "FTP not confirmed at $ip:5000" }
            runOnUiThread { if (token == generation && !isDestroyed) { diagnostics = result; checking = false } }
        }.start()
    }
    private val permission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val required = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.NEARBY_WIFI_DEVICES else Manifest.permission.ACCESS_FINE_LOCATION
        val granted = grants[required] == true
        if (granted && !isDestroyed) startHotspot()
        else if (!isDestroyed) ui = HotspotUi(HotspotState.ERROR, message = "Wi-Fi permission denied")
    }
    private fun requestHotspot() {
        val required = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.NEARBY_WIFI_DEVICES else Manifest.permission.ACCESS_FINE_LOCATION
        if (checkSelfPermission(required) == PackageManager.PERMISSION_GRANTED) startHotspot()
        else permission.launch(if (Build.VERSION.SDK_INT >= 33) arrayOf(required) else arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, required))
    }
    private fun startHotspot() {
        if (ui.state == HotspotState.STARTING || ui.state == HotspotState.ACTIVE) return
        val token = ++generation
        ui = HotspotUi(HotspotState.STARTING, message = "Starting local-only hotspot")
        try {
            val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            wifi.startLocalOnlyHotspot(object : WifiManager.LocalOnlyHotspotCallback() {
                override fun onStarted(value: WifiManager.LocalOnlyHotspotReservation) {
                    if (token != generation || isDestroyed) { value.close(); return }
                    reservation = value
                    val credentials = if (Build.VERSION.SDK_INT >= 30) {
                        val config = value.softApConfiguration
                        Pair(config.ssid.orEmpty(), config.passphrase.orEmpty())
                    } else {
                        @Suppress("DEPRECATION")
                        val config = value.wifiConfiguration
                        Pair(config?.SSID.orEmpty(), config?.preSharedKey.orEmpty())
                    }
                    ui = HotspotUi(HotspotState.ACTIVE, credentials.first, credentials.second, "Local-only hotspot active; Switch 2 connection not verified")
                }
                override fun onStopped() {
                    if (token != generation) return
                    stopDns()
                    reservation = null
                    ui = HotspotUi()
                }
                override fun onFailed(reason: Int) {
                    if (token != generation) return
                    reservation = null
                    ui = HotspotUi(HotspotState.ERROR, message = "Hotspot unavailable (Android error $reason)")
                }
            }, Handler(Looper.getMainLooper()))
        } catch (e: SecurityException) {
            ui = HotspotUi(HotspotState.ERROR, message = "Required Wi-Fi permission unavailable")
        } catch (e: RuntimeException) {
            ui = HotspotUi(HotspotState.ERROR, message = "Unable to start hotspot: ${e.javaClass.simpleName}")
        }
    }
    private fun stopHotspot() {
        generation++
        stopDns()
        detectedIp = ""
        hotspotIp = ""
        checking = false
        diagnostics = "Not checked"
        reservation?.close()
        reservation = null
        ui = HotspotUi()
    }
    override fun onDestroy() {
        stopHotspot()
        super.onDestroy()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF65E5AE), background = Color(0xFF10151E), surface = Color(0xFF1A2430))) { Dashboard(ui, ::requestHotspot, ::stopHotspot, diagnostics, checking, ::checkNetwork, ::checkFtp, dnsStatus, ::startDns, ::stopDns, detectedIp, hotspotIp, ::discoverSwitch, ::detectHotspotIp) } }
    }
}
@Composable
fun Dashboard(hotspot: HotspotUi, start: () -> Unit, stop: () -> Unit, diagnostics: String, checking: Boolean, checkNetwork: () -> Unit, checkFtp: (String) -> Unit, dnsStatus: String, startDns: (String) -> Unit, stopDns: () -> Unit, detectedIp: String, hotspotIp: String, discover: () -> Unit, detectHotspot: () -> Unit) {
    var ip by remember { mutableStateOf("") }
    var dnsIp by remember { mutableStateOf("") }
    LaunchedEffect(detectedIp) { if (detectedIp.isNotEmpty()) ip = detectedIp }
    LaunchedEffect(hotspotIp) { if (hotspotIp.isNotEmpty()) dnsIp = hotspotIp }
    LaunchedEffect(hotspot.state) { if (hotspot.state == HotspotState.ACTIVE) detectHotspot() else { ip = ""; dnsIp = "" } }
    Scaffold { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("SwitchNest", style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.primary)
            Text("Android Edition • 0.2.0-alpha")
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) { Text("Connection status"); Text(hotspot.message) } }
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Offline Hotspot", style = MaterialTheme.typography.titleMedium)
                    if (hotspot.state == HotspotState.ACTIVE) {
                        Text("SSID: ${hotspot.ssid}")
                        Text("Password: ${hotspot.password}")
                        Text("Internet isolation: local-only API; device verification pending")
                    }
                    Button(onClick = start, enabled = hotspot.state == HotspotState.OFF || hotspot.state == HotspotState.ERROR) { Text("Start hotspot") }
                    OutlinedButton(onClick = stop, enabled = hotspot.state == HotspotState.ACTIVE || hotspot.state == HotspotState.STARTING) { Text("Stop hotspot") }
                    Text("Keep SwitchNest open.")
                    if (hotspot.state == HotspotState.ACTIVE) {
                        OutlinedButton(onClick = checkNetwork, enabled = !checking) { Text("DNS / network diagnostics") }
                        OutlinedButton(onClick = discover, enabled = !checking) { Text("Find My Switch IP") }
                        Text("Start the FTP server on your Switch 2 first.")
                        OutlinedTextField(value = ip, onValueChange = { ip = it }, label = { Text("Switch 2 IPv4 address") }, singleLine = true)
                        OutlinedButton(onClick = { checkFtp(ip) }, enabled = !checking) { Text("Check Switch FTP") }
                        Text(diagnostics)
                        OutlinedButton(onClick = detectHotspot) { Text("Detect hotspot IPv4") }
                        OutlinedTextField(value = dnsIp, onValueChange = { dnsIp = it }, label = { Text("Phone hotspot IPv4") }, singleLine = true)
                        OutlinedButton(onClick = { startDns(dnsIp) }) { Text("Start local DNS") }
                        OutlinedButton(onClick = stopDns) { Text("Stop local DNS") }
                        Text(dnsStatus)
                    }
                    Text("Start the FTP server on your Switch 2 before connecting.")
                }
            }
            Foundation.modules.drop(1).forEach { module ->
                OutlinedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) { Text(module, style = MaterialTheme.typography.titleMedium); Text("Planned — not available yet") } }
            }
        }
    }
}
