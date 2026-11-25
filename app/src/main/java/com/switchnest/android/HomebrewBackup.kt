package com.switchnest.android

import java.io.File
import java.security.MessageDigest
import org.json.JSONObject
import org.json.JSONArray

object HomebrewBackup {
    fun hash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer,0,n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }
    fun eligible(files: List<InstalledFile>): Boolean =
        files.isNotEmpty() && files.size <= 4096 &&
        files.all { it.path.startsWith("/switch/") && FtpBrowser.validPath(it.path) &&
            it.size in 0..(1024L*1024*1024) && it.sha256.matches(Regex("[0-9a-f]{64}")) } &&
        files.map { it.path.lowercase(java.util.Locale.ROOT) }.distinct().size == files.size &&
        files.sumOf { it.size } <= 1024L*1024*1024

    fun backup(root: File, receipt: InstallReceipt, sourceIp: String, targetIp: String, port: Int, active: () -> Boolean): File = FtpBrowser.exclusive {
        require(receipt.target == "$targetIp:$port") { "FTP endpoint changed" }
        require(eligible(receipt.files)) { "Missing trusted file hashes or unsupported backup size; legacy records cannot be backed up automatically" }
        val (source,target) = HomebrewInstall.endpoints(sourceIp,targetIp)
        check(root.isDirectory || root.mkdirs())
        check(root.usableSpace >= receipt.files.sumOf { it.size } + 16L*1024*1024) { "Insufficient backup storage" }
        val stage = File(root,java.util.UUID.randomUUID().toString())
        check(stage.mkdir())
        try {
            val entries = JSONArray()
            for ((index,file) in receipt.files.withIndex()) {
                check(active()) { "Hotspot changed" }
                val local = File(stage,"file-$index")
                val monitor = TransferMonitor(file.path,file.size,false)
                local.outputStream().buffered().use { output ->
                    FtpBrowser.download(source,target,port,file.path,output,monitor)
                }
                check(local.length() == file.size && hash(local) == file.sha256) { "File changed: " + file.path }
                entries.put(JSONObject().put("path",file.path).put("size",file.size).put("sha256",file.sha256).put("local",local.name))
            }
            check(active()) { "Hotspot changed" }
            val manifest = JSONObject().put("repo",receipt.repo).put("tag",receipt.tag).put("target",receipt.target).put("files",entries)
            File(stage,"manifest.json").writeText(manifest.toString())
            stage
        } catch (e: Exception) {
            stage.deleteRecursively()
            throw e
        }
    }
}
