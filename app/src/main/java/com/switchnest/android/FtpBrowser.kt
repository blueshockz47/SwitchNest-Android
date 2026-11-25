package com.switchnest.android

import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import org.apache.commons.net.ftp.FTPClient
import java.net.InetAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

data class BrowserEntry(val name: String, val directory: Boolean, val size: Long, val id: String = "")

object FtpBrowser {
    fun list(source: InetAddress, target: InetAddress, port: Int, path: String): List<BrowserEntry> {
        require(source.isSiteLocalAddress && target.isSiteLocalAddress && port in 1..65535)
        val client = FTPClient()
        client.connectTimeout = 4000
        client.defaultTimeout = 5000
        client.setDataTimeout(java.time.Duration.ofSeconds(8))
        client.setIpAddressFromPasvResponse(false)
        client.setRemoteVerificationEnabled(true)
        client.setControlEncoding("UTF-8")
        client.setReportActiveExternalIPAddress(source.hostAddress)
        try {
            client.connect(target, port, source, 0)
            check(client.login("anonymous", "switchnest")) { "FTP login rejected" }
            client.enterLocalPassiveMode()
            val files = client.listFiles(path)
            check(client.replyCode in 200..299) { "Directory listing failed: ${client.replyCode}" }
            return files.filter { it.name != "." && it.name != ".." && '/' !in it.name && '\r' !in it.name && '\n' !in it.name }
                .map { BrowserEntry(it.name, it.isDirectory, it.size) }
                .sortedWith(compareBy<BrowserEntry> { !it.directory }.thenBy { it.name.lowercase() })
        } finally { if (client.isConnected) runCatching { client.disconnect() } }
    }
}

@Composable
fun FtpBrowserPanel(sourceIp: String, targetIp: String, port: Int, active: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var remotePath by remember(sourceIp, targetIp, port, active) { mutableStateOf("/") }
    var remote by remember(sourceIp, targetIp, port, active) { mutableStateOf(emptyList<BrowserEntry>()) }
    var status by remember(sourceIp, targetIp, port, active) { mutableStateOf("Connect hotspot and find Switch FTP first") }
    var busy by remember(sourceIp, targetIp, port, active) { mutableStateOf(false) }
    var tree by remember { mutableStateOf<Uri?>(null) }
    var localPath by remember { mutableStateOf(emptyList<String>()) }
    var local by remember { mutableStateOf(emptyList<BrowserEntry>()) }
    var localStatus by remember { mutableStateOf("Choose a phone folder") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) { tree = uri; localPath = listOf(DocumentsContract.getTreeDocumentId(uri)) }
    }
    LaunchedEffect(tree, localPath) {
        val root = tree ?: return@LaunchedEffect
        val id = localPath.lastOrNull() ?: return@LaunchedEffect
        local = emptyList()
        val result = withContext(Dispatchers.IO) { runCatching {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(root, id)
            val cols = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE)
            val rows = mutableListOf<BrowserEntry>()
            context.contentResolver.query(children, cols, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) rows.add(BrowserEntry(cursor.getString(1).orEmpty(), cursor.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR, cursor.getLong(3), cursor.getString(0)))
            } ?: error("Folder unavailable")
            rows.sortedWith(compareBy<BrowserEntry> { !it.directory }.thenBy { it.name.lowercase() })
        } }
        local = result.getOrDefault(emptyList())
        localStatus = result.fold({ "${it.size} entries" }, { it.message ?: "Cannot open folder" })
    }
    fun load(path: String) {
        if (!active || busy) return
        busy = true
        status = "Loading..."
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching {
                fun ipv4(value: String): InetAddress {
                    val parts = value.split('.')
                    require(parts.size == 4 && parts.all { it.isNotEmpty() && it.all { ch -> ch in '0'..'9' } && (it.toIntOrNull() ?: -1) in 0..255 })
                    return InetAddress.getByAddress(parts.map { it.toInt().toByte() }.toByteArray())
                }
                val source = ipv4(sourceIp)
                val target = ipv4(targetIp)
                val iface = NetworkInterfaceLookup.find(source) ?: error("Hotspot interface unavailable")
                require(HotspotDiscovery.hosts(source.address, iface.networkPrefixLength.toInt()).any { it.contentEquals(target.address) }) { "Target outside hotspot subnet" }
                FtpBrowser.list(source, target, port, path)
            } }
            result.onSuccess { remotePath = path; remote = it }
            status = result.fold({ "${it.size} entries" }, { it.message ?: "FTP connection failed" })
            busy = false
        }
    }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("FTP Manager", style = MaterialTheme.typography.titleMedium)
            Text("Read-only browser • transfers coming next")
            Text("Phone files")
            OutlinedButton(onClick = { picker.launch(null) }) { Text("Choose folder") }
            OutlinedButton(onClick = { localPath = localPath.dropLast(1) }, enabled = localPath.size > 1) { Text("Parent folder") }
            Text(localStatus)
            local.take(200).forEach { entry ->
                TextButton(onClick = { if (entry.directory) localPath = localPath + entry.id }, enabled = entry.directory) { Text((if (entry.directory) "Folder: " else "File: ") + entry.name) }
            }
            if (local.size > 200) Text("Showing first 200 entries")
            HorizontalDivider()
            Text("Switch 2 files")
            Text(remotePath)
            Row {
                OutlinedButton(onClick = { load(remotePath) }, enabled = active && !busy && targetIp.isNotBlank() && sourceIp.isNotBlank()) { Text("Connect / Refresh") }
                TextButton(onClick = { load(remotePath.trimEnd('/').substringBeforeLast('/', "") + "/") }, enabled = !busy && remotePath != "/") { Text("Up") }
            }
            Text(status)
            remote.take(200).forEach { entry ->
                TextButton(onClick = { load(remotePath.trimEnd('/') + "/" + entry.name + "/") }, enabled = entry.directory && !busy) { Text((if (entry.directory) "Folder: " else "File: ") + entry.name) }
            }
            if (remote.size > 200) Text("Showing first 200 entries")
        }
    }
}
private object NetworkInterfaceLookup {
    fun find(address: InetAddress) = HotspotDiscovery.interfaces().firstOrNull { it.second.address == address }?.second
}
