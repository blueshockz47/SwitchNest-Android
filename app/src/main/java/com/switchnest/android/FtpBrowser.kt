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

data class QueueItem(val entry: BrowserEntry, val upload: Boolean)
data class QueueResult(val item: QueueItem, val success: Boolean, val message: String)

class TransferMonitor(val name: String, val total: Long, val upload: Boolean) {
    val bytes = java.util.concurrent.atomic.AtomicLong(0)
    private val state = java.util.concurrent.atomic.AtomicInteger(0)
    val started = android.os.SystemClock.elapsedRealtime()
    val cancelled: Boolean get() = state.get() == 1
    val cancellable: Boolean get() = state.get() == 0
    fun cancel() { state.compareAndSet(0, 1) }
    fun check() { if (cancelled) throw java.io.InterruptedIOException("Transfer cancelled") }
    fun finalizeTransfer() { if (!state.compareAndSet(0, 2)) check() }
    fun listener() = object : org.apache.commons.net.io.CopyStreamListener {
        override fun bytesTransferred(event: org.apache.commons.net.io.CopyStreamEvent) {
            bytesTransferred(event.totalBytesTransferred, event.bytesTransferred, event.streamSize)
        }
        override fun bytesTransferred(totalBytesTransferred: Long, bytesTransferred: Int, streamSize: Long) {
            bytes.set(totalBytesTransferred)
            check()
        }
    }
}

object BrowserPresentation {
    fun entries(items: List<BrowserEntry>, query: String, bySize: Boolean): List<BrowserEntry> {
        val filtered = items.filter { it.name.contains(query.trim(), ignoreCase = true) }
        val order = compareBy<BrowserEntry> { !it.directory }
        return filtered.sortedWith(if (bySize) order.thenByDescending { it.size }.thenBy { it.name.lowercase(java.util.Locale.ROOT) } else order.thenBy { it.name.lowercase(java.util.Locale.ROOT) })
    }
    fun size(bytes: Long): String {
        if (bytes < 0) return "Unknown size"
        if (bytes < 1024) return "$bytes B"
        val units = listOf("KiB", "MiB", "GiB", "TiB", "PiB", "EiB")
        var value = bytes / 1024.0
        var index = 0
        while (value >= 1024 && index < units.lastIndex) { value /= 1024; index++ }
        return String.format(java.util.Locale.US, "%.1f %s", value, units[index])
    }
    fun label(entry: BrowserEntry, selected: Boolean): String =
        (if (selected) "✓ " else "") + (if (entry.directory) "📁 " else "📄 ") + entry.name + (if (entry.directory) "" else " • " + size(entry.size))
}

object FtpBrowser {
    @Synchronized fun <T> exclusive(action: () -> T): T = action()
    fun validPath(path: String) = path == "/" || (path.startsWith("/") && path.substring(1).split('/').all(::validName))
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

    @Synchronized private fun <T> session(source: InetAddress, target: InetAddress, port: Int, action: (FTPClient) -> T): T {
        require(source.isSiteLocalAddress && target.isSiteLocalAddress && port in 1..65535)
        val client = FTPClient()
        client.bufferSize = 65536
        client.setPassiveLocalIPAddress(source)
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
            require(validPath(path))
            val files = client.listFiles(path)
            check(client.replyCode in 200..299) { "Directory listing failed: ${client.replyCode}" }
            files.filter { validName(it.name) && (it.isDirectory || it.isFile) }
                .map { BrowserEntry(it.name, it.isDirectory, it.size) }
                .sortedWith(compareBy<BrowserEntry> { !it.directory }.thenBy { it.name.lowercase() })
    }
    fun upload(source: InetAddress, target: InetAddress, port: Int, path: String, name: String, input: java.io.InputStream, monitor: TransferMonitor) = session(source, target, port) { client ->
        require(validName(name) && validPath(path))
        val finalPath = path.trimEnd('/') + "/" + name
        val temp = path.trimEnd('/') + "/.switchnest-" + java.util.UUID.randomUUID() + ".part"
        fun ensureAbsent() {
            val files = client.listFiles(path)
            check(client.replyCode in 200..299) { "Cannot verify destination" }
            check(files.none { it.name.equals(name, ignoreCase = true) }) { "Destination already exists; overwrite disabled" }
        }
        monitor.check()
        ensureAbsent()
        client.setCopyStreamListener(monitor.listener())
        var completed = false
        try {
            check(client.storeFile(temp, input)) { "Upload failed" }
            client.setCopyStreamListener(null)
            if (monitor.total >= 0) {
                val uploaded = client.listFiles(temp)
                check(client.replyCode in 200..299 && uploaded.size == 1 && uploaded[0].isFile && uploaded[0].size == monitor.total) { "Uploaded size verification failed" }
            }
            client.setCopyStreamListener(null)
            ensureAbsent()
            monitor.finalizeTransfer()
            check(client.rename(temp, finalPath)) { "Cannot finalize upload" }
            completed = true
        } finally { if (!completed) { runCatching { client.disconnect() }; runCatching { session(source, target, port) { cleanup -> cleanup.deleteFile(temp) } } } }
    }
    fun download(source: InetAddress, target: InetAddress, port: Int, path: String, output: java.io.OutputStream, monitor: TransferMonitor) = session(source, target, port) { client ->
        require(validPath(path) && path != "/")
        monitor.check()
        client.setCopyStreamListener(monitor.listener())
        check(client.retrieveFile(path, output)) { "Download failed" }
        monitor.check()
        check(monitor.total < 0 || monitor.bytes.get() == monitor.total) { "Downloaded size mismatch" }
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
    var localQuery by remember { mutableStateOf("") }
    var remoteQuery by remember { mutableStateOf("") }
    var bySize by remember { mutableStateOf(false) }
    var localLimit by remember(localPath, localQuery, bySize) { mutableIntStateOf(50) }
    var remoteLimit by remember(remotePath, remoteQuery, bySize) { mutableIntStateOf(50) }
    val localVisible = remember(local, localQuery, bySize) { BrowserPresentation.entries(local, localQuery, bySize) }
    val remoteVisible = remember(remote, remoteQuery, bySize) { BrowserPresentation.entries(remote, remoteQuery, bySize) }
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
    var monitor by remember { mutableStateOf<TransferMonitor?>(null) }
    DisposableEffect(Unit) { onDispose { monitor?.cancel() } }
    val queue = remember { mutableStateListOf<QueueItem>() }
    val results = remember { mutableStateListOf<QueueResult>() }
    var multi by remember { mutableStateOf(false) }
    var stopQueue by remember { mutableStateOf(false) }
    var batchTotal by remember { mutableIntStateOf(0) }
    fun enqueue(entry: BrowserEntry, upload: Boolean) {
        val item = QueueItem(entry, upload)
        if (item in queue) queue.remove(item) else queue.add(item)
        results.clear()
    }
    fun transferBatch() {
        if (!active || busy || queue.isEmpty() || loadedPath != remotePath) return
        val root = tree ?: return
        val folder = localPath.lastOrNull() ?: return
        val path = remotePath
        busy = true
        results.clear()
        stopQueue = false
        batchTotal = queue.size
        scope.launch {
          while (queue.isNotEmpty() && !stopQueue) {
            val item = queue.removeAt(0)
            val (entry, upload) = item
            val task = TransferMonitor(entry.name, entry.size, upload)
            monitor = task
            status = if (upload) "Uploading..." else "Downloading..."
            val result = withContext(Dispatchers.IO) { runCatching {
                val (source, target) = endpoints()
                val resolver = context.contentResolver
                if (upload) {
                    val uri = DocumentsContract.buildDocumentUriUsingTree(root, entry.id)
                    resolver.openInputStream(uri)?.use { FtpBrowser.upload(source, target, port, path, entry.name, it, task) } ?: error("Cannot open source")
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
                        resolver.openOutputStream(temp, "w")?.use { FtpBrowser.download(source, target, port, path.trimEnd('/') + "/" + entry.name, it, task) } ?: error("Cannot open destination")
                        task.finalizeTransfer()
                        check(DocumentsContract.renameDocument(resolver, temp, entry.name) != null) { "Cannot finalize download" }
                        done = true
                    } finally { if (!done) runCatching { DocumentsContract.deleteDocument(resolver, temp) } }
                }
            } }
            monitor = null
            results.add(QueueResult(item, result.isSuccess, if (result.isSuccess) "Completed" else if (task.cancelled) "Cancelled" else result.exceptionOrNull()?.message ?: "Failed"))
            if (task.cancelled) stopQueue = true
          }
          busy = false
          localRefresh++
          load(path)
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
        AlertDialog(onDismissRequest = { pending = null }, title = { Text(if (upload) "Upload file?" else "Download file?") }, text = { Text(entry.name + "\nExisting files will not be intentionally overwritten.") }, confirmButton = { TextButton(onClick = { pending = null; queue.clear(); queue.add(QueueItem(entry, upload)); transferBatch() }) { Text("Transfer") } }, dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } })
    }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("FTP Manager", style = MaterialTheme.typography.titleMedium)
            Text("File transfers • existing files protected")
            monitor?.let { TransferMonitorPanel(it) }
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Checkbox(checked = multi, onCheckedChange = { multi = it }, enabled = !busy && queue.isEmpty())
                Text("Multi-select files")
            }
            if (batchTotal > 0 && (busy || results.isNotEmpty())) {
                Text("Batch: ${results.size} / $batchTotal processed")
                LinearProgressIndicator(progress = { (results.size.toFloat() / batchTotal).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                Text("${results.count { it.success }} completed • ${results.count { !it.success }} failed/cancelled")
            }
            if (queue.isNotEmpty()) {
                Text("Pending transfers: ${queue.size}")
                queue.toList().forEach { item ->
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text((if (item.upload) "↑ " else "↓ ") + item.entry.name, Modifier.weight(1f))
                        TextButton(onClick = { queue.remove(item); if (busy) batchTotal-- }) { Text("Remove") }
                    }
                }
                if (!busy) Button(onClick = { transferBatch() }, enabled = active && tree != null && loadedPath == remotePath) { Text("Start queue") }
            }
            if (busy && monitor != null) OutlinedButton(onClick = { stopQueue = true; monitor?.cancel() }) { Text("Stop batch") }
            results.filter { !it.success }.forEach { failure ->
                Text(failure.item.entry.name + ": " + failure.message)
            }
            if (!busy && results.any { !it.success }) OutlinedButton(onClick = {
                results.filter { !it.success }.forEach { if (it.item !in queue) queue.add(it.item) }
                results.clear()
            }) { Text("Retry failed files") }
            if (!busy && (queue.isNotEmpty() || results.isNotEmpty())) TextButton(onClick = { queue.clear(); results.clear(); batchTotal = 0 }) { Text("Clear queue and history") }
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("Sort by: " + if (bySize) "Size" else "Name", Modifier.weight(1f))
                TextButton(onClick = { bySize = !bySize }) { Text("Change") }
            }
            Text("Phone files")
            OutlinedTextField(value = localQuery, onValueChange = { localQuery = it }, label = { Text("Search phone files") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = { picker.launch(null) }, enabled = !busy && queue.isEmpty() && results.isEmpty()) { Text("Choose folder") }
            OutlinedButton(onClick = { localPath = localPath.dropLast(1) }, enabled = localPath.size > 1 && !busy && queue.isEmpty() && results.isEmpty()) { Text("Parent folder") }
            Text(localStatus)
            localVisible.take(localLimit).forEach { entry ->
                TextButton(onClick = { if (entry.directory) localPath = localPath + entry.id else if (multi) enqueue(entry, true) else pending = entry to true }, enabled = !busy && (if (entry.directory) queue.isEmpty() && results.isEmpty() else active && loadedPath == remotePath && (multi || queue.isEmpty()))) { Text(BrowserPresentation.label(entry, QueueItem(entry, true) in queue)) }
            }
            Text("Showing ${minOf(localLimit, localVisible.size)} of ${localVisible.size}")
            if (localVisible.size > localLimit) TextButton(onClick = { localLimit += 50 }) { Text("Show more") }
            HorizontalDivider()
            Text("Switch 2 files")
            OutlinedTextField(value = remoteQuery, onValueChange = { remoteQuery = it }, label = { Text("Search Switch files") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text(remotePath)
            Row {
                OutlinedButton(onClick = { load(remotePath) }, enabled = active && !busy && targetIp.isNotBlank() && sourceIp.isNotBlank()) { Text("Connect / Refresh") }
                TextButton(onClick = { load(remotePath.trimEnd('/').substringBeforeLast('/', "") + "/") }, enabled = !busy && remotePath != "/" && queue.isEmpty() && results.isEmpty()) { Text("Up") }
            }
            Text(status)
            OutlinedButton(onClick = { selected = null; newName = ""; operation = "Create folder" }, enabled = active && !busy && loadedPath == remotePath && queue.isEmpty() && results.isEmpty()) { Text("New folder") }
            remoteVisible.take(remoteLimit).forEach { entry ->
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                TextButton(modifier = Modifier.weight(1f), onClick = { if (entry.directory) load(remotePath.trimEnd('/') + "/" + entry.name + "/") else if (multi) enqueue(entry, false) else pending = entry to false }, enabled = !busy && (if (entry.directory) queue.isEmpty() && results.isEmpty() else tree != null && loadedPath == remotePath && (multi || queue.isEmpty()))) { Text(BrowserPresentation.label(entry, QueueItem(entry, false) in queue)) }
                TextButton(onClick = { selected = entry; newName = entry.name; operation = "Rename" }, enabled = active && !busy && loadedPath == remotePath && queue.isEmpty() && results.isEmpty()) { Text("Rename") }
                TextButton(onClick = { selected = entry; operation = "Delete" }, enabled = active && !busy && loadedPath == remotePath && queue.isEmpty() && results.isEmpty()) { Text("Delete") }
                }
            }
            Text("Showing ${minOf(remoteLimit, remoteVisible.size)} of ${remoteVisible.size}")
            if (remoteVisible.size > remoteLimit) TextButton(onClick = { remoteLimit += 50 }) { Text("Show more") }
        }
    }
}
private object NetworkInterfaceLookup {
    fun find(address: InetAddress) = HotspotDiscovery.interfaces().firstOrNull { it.second.address == address }?.second
}

@Composable
private fun TransferMonitorPanel(task: TransferMonitor) {
    var bytes by remember(task) { mutableLongStateOf(0L) }
    var speed by remember(task) { mutableDoubleStateOf(0.0) }
    var cancelling by remember(task) { mutableStateOf(false) }
    var canCancel by remember(task) { mutableStateOf(true) }
    LaunchedEffect(task) {
        while (true) {
            bytes = task.bytes.get()
            speed = bytes * 1000.0 / (android.os.SystemClock.elapsedRealtime() - task.started).coerceAtLeast(1L)
            canCancel = task.cancellable
            kotlinx.coroutines.delay(250)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text((if (task.upload) "Uploading: " else "Downloading: ") + task.name)
        if (task.total > 0) {
            val fraction = (bytes.toDouble() / task.total).coerceIn(0.0, 1.0)
            LinearProgressIndicator(progress = { fraction.toFloat() }, modifier = Modifier.fillMaxWidth())
            Text("${(fraction * 100).toInt()}% • ${BrowserPresentation.size(bytes)} / ${BrowserPresentation.size(task.total)}")
        } else {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text("$bytes bytes")
        }
        Text(String.format(java.util.Locale.US, "%.2f MiB/s (average)", speed / 1048576.0))
        if (task.total > bytes && speed > 0) Text("ETA: ${((task.total - bytes) / speed).toLong()} s")
        OutlinedButton(onClick = { task.cancel(); cancelling = task.cancelled }, enabled = canCancel && !cancelling) { Text(if (cancelling) "Cancelling..." else if (!canCancel) "Finalizing..." else "Cancel transfer") }
    }
}
