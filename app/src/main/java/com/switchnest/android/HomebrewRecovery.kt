package com.switchnest.android

import java.io.File
import java.io.OutputStream
import java.security.MessageDigest
import org.json.JSONObject

data class RecoveryBackup(val directory: File,val repo: String,val tag: String,val target: String,val files: List<Pair<InstalledFile,File>>,val status: String)

object HomebrewRecovery {
    fun read(directory: File): RecoveryBackup {
        val manifest = File(directory,"manifest.json")
        require(manifest.length() in 1..(4L*1024*1024))
        val obj = JSONObject(manifest.readText())
        val array = obj.getJSONArray("files")
        require(array.length() in 1..4096)
        val files = (0 until array.length()).map { i ->
            val item = array.getJSONObject(i)
            val name = item.getString("local")
            require(name == "file-$i")
            val local = File(directory,name)
            require(local.canonicalPath == File(directory.canonicalFile,name).path && local.isFile)
            InstalledFile(item.getString("path"),item.getLong("size"),item.getString("sha256")) to local
        }
        require(HomebrewBackup.eligible(files.map { it.first }))
        val journals = listOf("update-journal.txt","uninstall-journal.txt").map { File(directory,it) }.filter { it.isFile }
        val status = if (journals.isEmpty()) "Backup" else if (journals.all { it.length() <= 4L*1024*1024 && it.readLines().lastOrNull() == "COMMITTED" }) "Committed transaction" else "Review interrupted transaction"
        return RecoveryBackup(directory,obj.getString("repo"),obj.getString("tag"),obj.getString("target"),files,status)
    }
    fun scan(root: File): List<RecoveryBackup> = root.listFiles().orEmpty().filter { it.isDirectory && it.canonicalFile.parentFile == root.canonicalFile }.sortedByDescending { it.lastModified() }.mapNotNull { runCatching { read(it) }.getOrNull() }
    fun restore(backup: RecoveryBackup, sourceIp: String,targetIp: String,port: Int,active: () -> Boolean): String = FtpBrowser.exclusive {
        require(backup.target == "$targetIp:$port") { "Backup endpoint differs" }
        val (source,target) = HomebrewInstall.endpoints(sourceIp,targetIp)
        val missing = mutableListOf<Pair<InstalledFile,File>>()
        fun verify(file: InstalledFile) {
            check(active()) { "Hotspot changed" }
            val digest = MessageDigest.getInstance("SHA-256")
            val sink = object : OutputStream() {
                override fun write(b: Int) { digest.update(b.toByte()) }
                override fun write(b: ByteArray,off: Int,len: Int) { digest.update(b,off,len) }
            }
            FtpBrowser.download(source,target,port,file.path,sink,TransferMonitor(file.path,file.size,false))
            check(digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == file.sha256) { "Existing file differs: ${file.path}" }
        }
        for ((file,local) in backup.files) {
            check(active()) { "Hotspot changed" }
            check(local.length() == file.size && HomebrewBackup.hash(local) == file.sha256) { "Backup integrity failure: ${file.path}" }
            val entries = FtpBrowser.list(source,target,port,file.path.substringBeforeLast('/')).filter { it.name.equals(file.path.substringAfterLast('/'),true) }
            if (entries.isEmpty()) missing.add(file to local)
            else {
                check(entries.size == 1 && !entries[0].directory && entries[0].name == file.path.substringAfterLast('/')) { "Destination conflict: ${file.path}" }
                verify(file)
            }
        }
        for ((file,local) in missing) {
            check(active()) { "Hotspot changed" }
            local.inputStream().use { FtpBrowser.upload(source,target,port,file.path.substringBeforeLast('/'),file.path.substringAfterLast('/'),it,TransferMonitor(file.path,file.size,true)) }
            verify(file)
        }
        "Restored ${missing.size} missing files; ${backup.files.size-missing.size} existing files verified. No existing files overwritten. Review installation history separately."
    }
}
