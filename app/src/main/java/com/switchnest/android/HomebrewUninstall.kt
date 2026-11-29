package com.switchnest.android

import java.io.File
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID

object HomebrewUninstall {
    fun candidates(record: InstallReceipt): List<InstalledFile> =
        record.files.filter { !record.removed && it.path.endsWith(".nro",true) }.takeIf { HomebrewBackup.eligible(it) } ?: emptyList()

    fun remove(root: File, record: InstallReceipt, sourceIp: String, targetIp: String,
               port: Int, active: () -> Boolean, save: () -> Unit): String = FtpBrowser.exclusive {
        require(record.target == "$targetIp:$port")
        val files = candidates(record)
        require(files.isNotEmpty()) { "No verified NRO files" }
        val (source,target) = HomebrewInstall.endpoints(sourceIp,targetIp)
        val backup = HomebrewBackup.backup(root,record.copy(files=files),sourceIp,targetIp,port,active)
        val journal = File(backup,"uninstall-journal.txt")
        fun mark(line: String) {
            java.io.FileOutputStream(journal,true).use { out ->
                out.write(("$line\n").toByteArray()); out.fd.sync()
            }
        }
        data class Removal(val file: InstalledFile,val parked: String) {
            val parent get() = file.path.substringBeforeLast('/')
            val name get() = file.path.substringAfterLast('/')
        }
        val plan = files.map { Removal(it,".switchnest-${UUID.randomUUID()}.removed") }
        fun verify(path: String, file: InstalledFile) {
            check(active()) { "Hotspot changed" }
            val digest = MessageDigest.getInstance("SHA-256")
            val sink = object : OutputStream() {
                override fun write(b: Int) { digest.update(b.toByte()) }
                override fun write(b: ByteArray, off: Int, len: Int) { digest.update(b,off,len) }
            }
            FtpBrowser.download(source,target,port,path,sink,TransferMonitor(path,file.size,false))
            check(digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == file.sha256) { "Modified file: $path" }
        }
        fun rename(item: Removal, from: String, to: String) {
            check(active()) { "Hotspot changed" }
            FtpBrowser.mutate(source,target,port,item.parent,"Rename",BrowserEntry(from,false,0),to)
        }
        mark("target=${record.target}")
        plan.forEach { mark("path=${it.file.path}\tparked=${it.parked}") }
        val moved = mutableListOf<Removal>()
        try {
            for (item in plan) {
                verify(item.file.path,item.file)
                mark("REMOVE_INTENT ${item.file.path}")
                rename(item,item.name,item.parked)
                moved.add(item)
                verify("${item.parent}/${item.parked}",item.file)
                mark("REMOVED ${item.file.path}")
            }
            check(active()) { "Hotspot changed" }
            save()
        } catch (e: Exception) {
            for (item in moved.asReversed()) runCatching {
                verify("${item.parent}/${item.parked}",item.file)
                rename(item,item.parked,item.name)
                verify(item.file.path,item.file)
                mark("RESTORED ${item.file.path}")
            }
            throw IllegalStateException((e.message ?: "Uninstall failed") + "; inspect backup and recovery journal ${backup.name}",e)
        }
        runCatching { mark("COMMITTED") }
        "Removed ${files.size} NRO files from their original paths. Original copies retained; backup ${backup.name}. Other files untouched."
    }
}
