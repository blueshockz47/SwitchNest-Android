package com.switchnest.android

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll

data class HomebrewEntry(val name: String, val repository: String, val category: String)
object HomebrewCatalog {
    val starter = listOf(
        HomebrewEntry("RetroArch-S2", "NerdsMcGee/retroarch-s2", "Emulators"),
        HomebrewEntry("CivSwitch", "Gezine/CivSwitch", "Utilities"),
        HomebrewEntry("SeedSwap", "Hinoaaaaaf212/SeedSwap", "Utilities")
    )
    fun validRepository(value: String) = value.matches(Regex("[A-Za-z0-9][A-Za-z0-9-]{0,38}/[A-Za-z0-9_.-]{1,100}")) && value.substringAfter('/') !in listOf(".", "..")
    fun filter(entries: List<HomebrewEntry>, query: String, category: String) = entries.filter {
        (category == "All" || it.category == category) && listOf(it.name, it.repository, it.category).any { field -> field.contains(query.trim(), true) }
    }.sortedBy { it.name.lowercase(java.util.Locale.ROOT) }
}
@Composable
fun HomebrewManagerPanel() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var releaseEntry by remember { mutableStateOf<HomebrewEntry?>(null) }
    var release by remember { mutableStateOf<HomebrewRelease?>(null) }
    var releaseError by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf(emptyList<HomebrewRelease>()) }
    var historyPage by remember { mutableIntStateOf(1) }
    var historyMode by remember { mutableStateOf(false) }
    var selectedAsset by remember { mutableStateOf<ReleaseAsset?>(null) }
    var confirmedAsset by remember { mutableStateOf<String?>(null) }
    var download by remember { mutableStateOf<DownloadProgress?>(null) }
    var staged by remember { mutableStateOf<StagedHomebrew?>(null) }
    var downloadMessage by remember { mutableStateOf("") }
    var transferred by remember { mutableLongStateOf(0L) }
    var elapsed by remember { mutableLongStateOf(1L) }
    var stageLabel by remember { mutableStateOf("") }
    DisposableEffect(Unit) { onDispose { download?.cancelled?.set(true) } }
    LaunchedEffect(download) {
        val task = download ?: return@LaunchedEffect
        while (true) {
            transferred = task.bytes.get()
            elapsed = (android.os.SystemClock.elapsedRealtime() - task.started).coerceAtLeast(1)
            stageLabel = task.stage
            kotlinx.coroutines.delay(250)
        }
    }
    fun startDownload(entry: HomebrewEntry, asset: ReleaseAsset) {
        if (download != null || staged != null) return
        val task = DownloadProgress(asset.size)
        download = task
        transferred = 0
        elapsed = 1
        stageLabel = "Downloading"
        downloadMessage = ""
        selectedAsset = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { HomebrewDownload.download(java.io.File(context.filesDir, "homebrew-staging"), entry.repository, asset, task) }
            }
            result.onSuccess { staged = it; downloadMessage = "Staged " + it.files + " files" }.onFailure { downloadMessage = it.message ?: "Download failed" }
            download = null
        }
    }
    fun browseHistory(entry: HomebrewEntry, page: Int) {
        if (loading) return
        loading = true
        historyMode = true
        releaseError = ""
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { GithubReleases.history(entry.repository, page) } }
            result.onSuccess { history = it; historyPage = page }.onFailure { releaseError = it.message ?: "Cannot load releases" }
            loading = false
        }
    }
    fun checkRelease(entry: HomebrewEntry, force: Boolean = false) {
        if (loading) return
        releaseEntry = entry
        historyMode = false
        history = emptyList()
        selectedAsset = null
        confirmedAsset = null
        release = GithubReleases.cached(entry.repository)
        releaseError = ""
        loading = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { GithubReleases.latest(entry.repository, force) } }
            result.onSuccess { release = it }.onFailure { releaseError = it.message ?: "Connection failed" }
            loading = false
        }
    }
    val prefs = remember { context.getSharedPreferences("homebrew_catalog", android.content.Context.MODE_PRIVATE) }
    val custom = remember {
        mutableStateListOf<HomebrewEntry>().apply {
            runCatching {
                val data = JSONArray(prefs.getString("custom", "[]"))
                for (i in 0 until data.length()) {
                    val item = data.getJSONObject(i)
                    val repo = item.getString("repository")
                    if (HomebrewCatalog.validRepository(repo)) add(HomebrewEntry(item.getString("name"), repo, item.getString("category")))
                }
            }
        }
    }
    fun save() {
        val data = JSONArray()
        custom.forEach { data.put(JSONObject().put("name", it.name).put("repository", it.repository).put("category", it.category)) }
        prefs.edit().putString("custom", data.toString()).apply()
    }
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("All") }
    var adding by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var repo by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    val entries = (HomebrewCatalog.starter + custom).distinctBy { it.repository.lowercase(java.util.Locale.ROOT) }
    val visible = HomebrewCatalog.filter(entries, query, category)
    releaseEntry?.let { entry ->
        if (selectedAsset != null) {
            val asset = selectedAsset!!
            AlertDialog(onDismissRequest = { selectedAsset = null }, title = { Text("Confirm asset") }, text = { Text(entry.repository + "\n" + (release?.tag ?: "") + "\n" + asset.name + " • " + BrowserPresentation.size(asset.size) + "\nOnly install trusted Switch 2 compatible files. Files will be staged privately on this phone.") }, confirmButton = { TextButton(onClick = { startDownload(entry, asset) }) { Text("Download") } }, dismissButton = { TextButton(onClick = { selectedAsset = null }) { Text("Cancel") } })
        } else {
        AlertDialog(onDismissRequest = { if (!loading && download == null) releaseEntry = null }, title = { Text(entry.name + " releases") }, text = {
            Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                download?.let { task ->
                    Text(stageLabel)
                    LinearProgressIndicator(progress = { (transferred.toDouble() / task.total.coerceAtLeast(1)).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    val speed = transferred * 1000 / elapsed
                    Text(BrowserPresentation.size(transferred) + " / " + BrowserPresentation.size(task.total))
                    if (stageLabel == "Downloading") Text(BrowserPresentation.size(speed) + "/s • ETA " + if (speed > 0) ((task.total - transferred).coerceAtLeast(0) / speed).toString() + " s" else "—")
                    TextButton(onClick = { task.cancelled.set(true) }) { Text("Cancel download") }
                }
                if (downloadMessage.isNotEmpty()) Text(downloadMessage)
                staged?.let { item ->
                    Text(if (item.verified) "SHA-256 matches GitHub metadata" else "SHA-256 calculated; no published digest")
                    Text(item.sha256)
                    TextButton(onClick = {
                        val removed = item.directory.parentFile?.deleteRecursively() == true
                        if (removed) { staged = null; downloadMessage = "Staging cleared" } else downloadMessage = "Unable to clear staging"
                    }) { Text("Clear staged files") }
                }
                if (releaseError.isNotEmpty()) Text(releaseError + if (release != null) " • Showing cached metadata" else "")
                Row {
                    TextButton(onClick = { checkRelease(entry) }, enabled = !loading && download == null) { Text("Latest stable") }
                    TextButton(onClick = { browseHistory(entry, 1) }, enabled = !loading && download == null) { Text("All releases") }
                }
                if (historyMode) {
                    Text("Release history • page $historyPage")
                    history.forEach { item -> TextButton(onClick = { release = item; historyMode = false; confirmedAsset = null }, enabled = !loading && download == null) { Text(item.tag + if (item.prerelease) " • Prerelease" else " • Stable") } }
                    Row {
                        TextButton(onClick = { browseHistory(entry, historyPage - 1) }, enabled = !loading && download == null && historyPage > 1) { Text("Previous") }
                        TextButton(onClick = { browseHistory(entry, historyPage + 1) }, enabled = !loading && download == null && history.size == 10 && historyPage < 100) { Text("Next") }
                    }
                } else release?.let { info ->
                    Text("Version: " + info.tag + if (info.prerelease) " • Prerelease" else " • Stable")
                    Text("Published: " + info.published)
                    Text("NRO / ZIP assets: " + info.assets.size)
                    info.assets.forEach { asset -> TextButton(onClick = { selectedAsset = asset }, enabled = !loading && download == null && staged == null && GithubReleases.validAsset(entry.repository, asset)) { Text(asset.name + " • " + BrowserPresentation.size(asset.size)) } }
                    confirmedAsset?.let { Text("Selected: $it") }
                    Text("Release notes", style = MaterialTheme.typography.titleSmall)
                    Text(info.notes.ifBlank { "No release notes" })
                }
            }
        }, confirmButton = { TextButton(onClick = { if (historyMode) browseHistory(entry, historyPage) else checkRelease(entry, true) }, enabled = !loading && download == null) { Text("Refresh") } }, dismissButton = { TextButton(onClick = { releaseEntry = null }, enabled = !loading && download == null) { Text("Close") } })
        }
    }
    if (adding) AlertDialog(onDismissRequest = { adding = false }, title = { Text("Add GitHub repository") }, text = {
        Column {
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Display name") }, singleLine = true)
            OutlinedTextField(value = repo, onValueChange = { repo = it }, label = { Text("owner/repository") }, singleLine = true)
        }
    }, confirmButton = {
        TextButton(enabled = name.isNotBlank() && HomebrewCatalog.validRepository(repo.trim()) && entries.none { it.repository.equals(repo.trim(), true) }, onClick = {
            custom.add(HomebrewEntry(name.trim(), repo.trim(), "Custom")); save(); adding = false; category = "All"; query = ""
        }) { Text("Add") }
    }, dismissButton = { TextButton(onClick = { adding = false }) { Text("Cancel") } })
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Homebrew Manager", style = MaterialTheme.typography.titleMedium)
            Text("Repository catalog • compatibility and release assets not yet verified")
            OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text("Search homebrew") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row { listOf("All", "Emulators", "Utilities", "Custom").forEach { item ->
                TextButton(onClick = { category = item }, modifier = Modifier.weight(1f)) { Text(if (category == item) "✓ $item" else item) }
            } }
            OutlinedButton(onClick = { name = ""; repo = ""; adding = true }) { Text("Add repository") }
            Text("${visible.size} projects")
            visible.forEach { entry ->
                HorizontalDivider()
                Text(entry.name, style = MaterialTheme.typography.titleSmall)
                Text(entry.repository + " • " + entry.category)
                Row {
                    TextButton(onClick = {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/" + entry.repository))) }.onFailure { message = "No browser available" }
                    }) { Text("Repository") }
                    TextButton(onClick = { checkRelease(entry) }, enabled = !loading && download == null) { Text("Releases") }
                    if (entry in custom) TextButton(onClick = { custom.remove(entry); save() }) { Text("Remove") }
                }
            }
            if (message.isNotEmpty()) Text(message)
        }
    }
}
