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
                    if (entry in custom) TextButton(onClick = { custom.remove(entry); save() }) { Text("Remove") }
                }
            }
            if (message.isNotEmpty()) Text(message)
        }
    }
}
