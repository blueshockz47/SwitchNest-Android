package com.switchnest.android

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class InstalledFile(val path: String, val size: Long, val sha256: String = "")
data class InstallReceipt(val repo: String, val tag: String, val asset: String, val target: String, val time: Long, val files: List<InstalledFile>, val removed: Boolean = false)
class InstalledHomebrew(context: Context) {
    private val prefs = context.getSharedPreferences("homebrew_receipts", Context.MODE_PRIVATE)
    fun records(): List<InstallReceipt> {
        val array = JSONArray(prefs.getString("records", "[]") ?: "[]")
        return (0 until array.length()).map { i ->
            val obj = array.getJSONObject(i)
            val files = obj.getJSONArray("files")
            InstallReceipt(obj.getString("repo"),obj.getString("tag"),obj.getString("asset"),obj.getString("target"),obj.getLong("time"),
                (0 until files.length()).map { j -> files.getJSONObject(j).let { InstalledFile(it.getString("path"),it.getLong("size"),it.optString("sha256")) } },obj.optBoolean("removed",false))
        }
    }
    @Synchronized fun add(receipt: InstallReceipt) {
        val array = JSONArray(prefs.getString("records", "[]") ?: "[]")
        val files = JSONArray()
        receipt.files.forEach { files.put(JSONObject().put("path",it.path).put("size",it.size).put("sha256",it.sha256)) }
        array.put(JSONObject().put("repo",receipt.repo).put("tag",receipt.tag).put("asset",receipt.asset).put("target",receipt.target).put("time",receipt.time).put("files",files).put("removed",receipt.removed))
        check(prefs.edit().putString("records",array.toString()).commit()) { "Installation receipt could not be saved" }
    }
    fun verify(receipt: InstallReceipt, sourceIp: String, targetIp: String, port: Int, active: () -> Boolean): String = FtpBrowser.exclusive {
        require(receipt.target == "$targetIp:$port") { "Receipt belongs to a different FTP endpoint" }
        val (source,target) = HomebrewInstall.endpoints(sourceIp,targetIp)
        var matched = 0
        for ((parent, files) in receipt.files.groupBy { it.path.substringBeforeLast('/') }) {
            check(active()) { "Hotspot changed" }
            val entries = FtpBrowser.list(source,target,port,parent)
            matched += files.count { file -> entries.any { !it.directory && it.name == file.path.substringAfterLast('/') && it.size == file.size } }
        }
        "$matched / ${receipt.files.size} files match recorded names and sizes; identity and content not verified"
    }
}
