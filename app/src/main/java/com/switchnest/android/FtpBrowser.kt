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
    fun validName(name: String) = name.isNotBlank() && name !in listOf(".", "..") && name.none { it == '/' || it == '\\' || it.isISOControl() }
    fun mutate(source: InetAddress, target: InetAddress, port: Int, path: String, operation: String, entry: BrowserEntry?, name: String) = session(source, target, port) { client ->
        require(path.startsWith("/") && path.split('/').filter { it.isNotEmpty() }.all(::validName))
        val files = client.listFiles(path)
        check(client.replyCode in 200..299) { "Cannot verify directory" }
        fun child(n: String): String { require(validName(n)); return path.trimEnd('/') + "/" + n }
        fun absent() { require(validName(name)); check(files.none { it.name.equals(name, true) }) { "Destination exists" } }
        val existing = entry?.let { e -> files.singleOrNull { it.name == e.name && it.isDirectory == e.directory && (it.isDirectory || it.isFile) } }
        val ok = when (operation) {
            "Create folder" -> { absent(); client.makeDirectory(child(name)) }
            "Rename" -> { check(existing != null) { "Entry changed or unavailable" }; absent(); client.rename(child(existing.name), child(name)) }
            "Delete" -> {
                check(existing != null) { "Entry changed or unavailable" }
                val full = child(existing.name)
                if (existing.isDirectory) {
                    val children = client.listFiles(full)
                    check(client.replyCode in 200..299 && children.none { it.name !in listOf(".", "..") }) { "Folder must be empty" }
                    client.removeDirectory(full)
                } else client.deleteFile(full)
            }
            else -> error("Unknown operation")
        }
        check(ok) { "FTP operation rejected: ${client.replyCode}" }
    }

    private fun <T> session(source: InetAddress, target: InetAddress, port: Int, action: (FTPClient) -> T): T {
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
            check(client.setFileType(org.apache.commons.net.ftp.FTP.BINARY_FILE_TYPE)) { "Binary mode rejected" }
            return action(client)
        } finally { if (client.isConnected) runCatching { client.disconnect() } }
    }
    fun list(source: InetAddress, target: InetAddress, port: Int, path: String): List<BrowserEntry> = session(source, target, port) { client ->
            val files = client.listFiles(path)
            check(client.replyCode in 200..299) { "Directory listing failed: ${client.replyCode}" }
            files.filter { it.name != "." && it.name != ".." && '/' !in it.name && '\r' !in it.name && '\n' !in it.name }
                .map { BrowserEntry(it.name, it.isDirectory, it.size) }
                .sortedWith(compareBy<BrowserEntry> { !it.directory }.thenBy { it.name.lowercase() })
    }
    fun upload(source: InetAddress, target: InetAddress, port: Int, path: String, name: String, input: java.io.InputStream) = session(source, target, port) { client ->
        require(name.isNotBlank() && name !in listOf(".", "..") && name.none { it == '/' || it == '\r' || it == '\n' || it == '\u0000' })
        val finalPath = path.trimEnd('/') + "/" + name
        val temp = path.trimEnd('/') + "/.switchnest-" + java.util.UUID.randomUUID() + ".part"
        fun ensureAbsent() {
            val files = client.listFiles(path)
            check(client.replyCode in 200..299) { "Cannot verify destination" }
            check(files.none { it.name.equals(name, ignoreCase = true) }) { "Destination already exists; overwrite disabled" }
        }
        ensureAbsent()
        var completed = false
        try {
            check(client.storeFile(temp, input)) { "Upload failed" }
            ensureAbsent()
            check(client.rename(temp, finalPath)) { "Cannot finalize upload" }
            completed = true
        } finally { if (!completed) runCatching { client.deleteFile(temp) } }
    }
    fun download(source: InetAddress, target: InetAddress, port: Int, path: String, output: java.io.OutputStream) = session(source, target, port) { client ->
        check(client.retrieveFile(path, output)) { "Download failed" }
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
    var localRefresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(tree, localPath, localRefresh) {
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
    fun endpoints(): Pair<InetAddress, InetAddress> {
        fun ipv4(value: String): InetAddress {
            val parts = value.split('.')
            require(parts.size == 4 && parts.all { it.isNotEmpty() && it.all { ch -> ch in '0'..'9' } && (it.toIntOrNull() ?: -1) in 0..255 })
            return InetAddress.getByAddress(parts.map { it.toInt().toByte() }.toByteArray())
        }
        val source = ipv4(sourceIp)
        val target = ipv4(targetIp)
        val iface = NetworkInterfaceLookup.find(source) ?: error("Hotspot interface unavailable")
        require(HotspotDiscovery.hosts(source.address, iface.networkPrefixLength.toInt()).any { it.contentEquals(target.address) }) { "Target outside hotspot subnet" }
        return source to target
    }
    var pending by remember { mutableStateOf<Pair<BrowserEntry, Boolean>?>(null) }
    var loadedPath by remember { mutableStateOf<String?>(null) }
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
            result.onSuccess { remotePath = path; remote = it; loadedPath = path }.onFailure { loadedPath = null }
            status = result.fold({ "${it.size} entries" }, { it.message ?: "FTP connection failed" })
            busy = false
        }
    }
    fun transfer(entry: BrowserEntry, upload: Boolean) {
        if (!active || busy) return
        val root = tree ?: return
        val folder = localPath.lastOrNull() ?: return
        val path = remotePath
        busy = true
        status = if (upload) "Uploading..." else "Downloading..."
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching {
                val (source, target) = endpoints()
                val resolver = context.contentResolver
                if (upload) {
                    val uri = DocumentsContract.buildDocumentUriUsingTree(root, entry.id)
                    resolver.openInputStream(uri)?.use { FtpBrowser.upload(source, target, port, path, entry.name, it) } ?: error("Cannot open source")
                } else {
                    require(entry.name.isNotBlank() && entry.name !in listOf(".", "..") && entry.name.none { it == '/' || it == '\r' || it == '\n' })
                    val children = DocumentsContract.buildChildDocumentsUriUsingTree(root, folder)
                    val exists = resolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { cursor ->
                        var found = false
                        while (cursor.moveToNext()) if (cursor.getString(0).equals(entry.name, ignoreCase = true)) found = true
                        found
                    } ?: error("Cannot verify destination")
                    check(!exists) { "Destination already exists; overwrite disabled" }
                    val parent = DocumentsContract.buildDocumentUriUsingTree(root, folder)
                    val temp = DocumentsContract.createDocument(resolver, parent, "application/octet-stream", "switchnest-" + java.util.UUID.randomUUID() + ".part") ?: error("Cannot create temporary file")
                    var done = false
                    try {
                        resolver.openOutputStream(temp, "w")?.use { FtpBrowser.download(source, target, port, path.trimEnd('/') + "/" + entry.name, it) } ?: error("Cannot open destination")
                        check(DocumentsContract.renameDocument(resolver, temp, entry.name) != null) { "Cannot finalize download" }
                        done = true
                    } finally { if (!done) runCatching { DocumentsContract.deleteDocument(resolver, temp) } }
                }
            } }
            busy = false
            if (result.isSuccess) {
                if (upload) load(path) else { localRefresh++; status = "Download completed" }
            } else status = result.exceptionOrNull()?.message ?: "Transfer failed"
        }
    }
    var operation by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<BrowserEntry?>(null) }
    var newName by remember { mutableStateOf("") }
    fun manage() {
        if (!active || busy || loadedPath != remotePath) return
        val op = operation
        val entry = selected
        val name = newName
        val path = remotePath
        operation = ""
        busy = true
        status = "Working..."
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching {
                val (source, target) = endpoints()
                FtpBrowser.mutate(source, target, port, path, op, entry, name)
            } }
            busy = false
            if (result.isSuccess) load(path) else status = result.exceptionOrNull()?.message ?: "Operation failed"
        }
    }
    if (operation.isNotEmpty()) {
        AlertDialog(onDismissRequest = { operation = "" }, title = { Text(operation) }, text = {
            Column {
                if (operation == "Delete") Text("Permanently delete " + selected?.name.orEmpty() + "? Only empty folders can be deleted.")
                else OutlinedTextField(value = newName, onValueChange = { newName = it }, label = { Text("Name") }, singleLine = true)
            }
        }, confirmButton = { TextButton(onClick = { manage() }, enabled = !busy && (operation == "Delete" || FtpBrowser.validName(newName))) { Text("Confirm") } }, dismissButton = { TextButton(onClick = { operation = "" }) { Text("Cancel") } })
    }
    pending?.let { (entry, upload) ->
        AlertDialog(onDismissRequest = { pending = null }, title = { Text(if (upload) "Upload file?" else "Download file?") }, text = { Text(entry.name + "\nExisting files will not be intentionally overwritten.") }, confirmButton = { TextButton(onClick = { pending = null; transfer(entry, upload) }) { Text("Transfer") } }, dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } })
    }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("FTP Manager", style = MaterialTheme.typography.titleMedium)
            Text("File transfers • existing files protected")
            Text("Phone files")
            OutlinedButton(onClick = { picker.launch(null) }, enabled = !busy) { Text("Choose folder") }
            OutlinedButton(onClick = { localPath = localPath.dropLast(1) }, enabled = localPath.size > 1 && !busy) { Text("Parent folder") }
            Text(localStatus)
            local.take(200).forEach { entry ->
                TextButton(onClick = { if (entry.directory) localPath = localPath + entry.id else pending = entry to true }, enabled = !busy && (entry.directory || (active && targetIp.isNotBlank()))) { Text((if (entry.directory) "Folder: " else "File: ") + entry.name) }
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
            OutlinedButton(onClick = { selected = null; newName = ""; operation = "Create folder" }, enabled = active && !busy && loadedPath == remotePath) { Text("New folder") }
            remote.take(200).forEach { entry ->
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                TextButton(modifier = Modifier.weight(1f), onClick = { if (entry.directory) load(remotePath.trimEnd('/') + "/" + entry.name + "/") else pending = entry to false }, enabled = !busy && (entry.directory || tree != null)) { Text((if (entry.directory) "Folder: " else "File: ") + entry.name) }
                TextButton(onClick = { selected = entry; newName = entry.name; operation = "Rename" }, enabled = active && !busy && loadedPath == remotePath) { Text("Rename") }
                TextButton(onClick = { selected = entry; operation = "Delete" }, enabled = active && !busy && loadedPath == remotePath) { Text("Delete") }
                }
            }
            if (remote.size > 200) Text("Showing first 200 entries")
        }
    }
}
private object NetworkInterfaceLookup {
    fun find(address: InetAddress) = HotspotDiscovery.interfaces().firstOrNull { it.second.address == address }?.second
}
