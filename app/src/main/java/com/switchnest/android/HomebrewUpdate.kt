package com.switchnest.android

import java.io.File
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID

object HomebrewUpdate {
    fun eligible(old: InstallReceipt, files: List<InstalledFile>): Boolean =
        HomebrewBackup.eligible(old.files) && HomebrewBackup.eligible(files) &&
        old.files.size == 1 && files.size == 1 &&
        old.files[0].path == files[0].path && files[0].path.endsWith(".nro",true)

    fun update(root: File, staged: File, old: InstallReceipt, next: InstallReceipt,
               sourceIp: String, targetIp: String, port: Int, progress: InstallProgress,
               active: () -> Boolean, save: () -> Unit): String = FtpBrowser.exclusive {
        require(old.repo.equals(next.repo,true) && old.target == next.target && old.target == "$targetIp:$port")
        require(eligible(old,next.files)) { "Only matching single-NRO installations can be updated automatically" }
        val previous = old.files.single()
        val replacement = next.files.single()
        val local = HomebrewInstall.plan(staged).single().first
        check(local.length() == replacement.size && HomebrewBackup.hash(local) == replacement.sha256)
        val (source,target) = HomebrewInstall.endpoints(sourceIp,targetIp)
        fun checkActive() { progress.check(); check(active()) { "Hotspot changed" } }
        val parent = previous.path.substringBeforeLast('/')
        val name = previous.path.substringAfterLast('/')
        val id = UUID.randomUUID().toString()
        val parked = ".switchnest-$id.old"
        val incoming = ".switchnest-$id.new"
        fun path(n: String) = "$parent/$n"
        fun verify(n: String, file: InstalledFile) {
            val digest = MessageDigest.getInstance("SHA-256")
            val sink = object : OutputStream() {
                override fun write(b: Int) { digest.update(b.toByte()) }
                override fun write(b: ByteArray, off: Int, len: Int) { digest.update(b,off,len) }
            }
            FtpBrowser.download(source,target,port,path(n),sink,TransferMonitor(n,file.size,false))
            check(digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == file.sha256) { "Content mismatch: $n" }
        }
        fun rename(from: String, to: String) {
            FtpBrowser.mutate(source,target,port,parent,"Rename",BrowserEntry(from,false,0),to)
        }
        checkActive()
        val backup = HomebrewBackup.backup(root,old,sourceIp,targetIp,port) { active() && !progress.cancelled.get() }
        val journal = File(backup,"update-journal.txt")
        fun mark(state: String) {
            java.io.FileOutputStream(journal,true).use { out ->
                out.write(("$state\n").toByteArray()); out.fd.sync()
            }
        }
        mark("target=${old.target}\npath=${previous.path}\nparked=$parked\nincoming=$incoming\nnewHash=${replacement.sha256}")
        var parkedOk = false
        var installed = false
        try {
            checkActive()
            val monitor = TransferMonitor(incoming,replacement.size,true)
            progress.current = monitor
            try { local.inputStream().use { FtpBrowser.upload(source,target,port,parent,incoming,it,monitor) } }
            finally { progress.current = null }
            checkActive()
            verify(incoming,replacement)
            verify(name,previous)
            checkActive()
            mark("PARK_INTENT")
            rename(name,parked)
            parkedOk = true
            mark("PARKED")
            verify(parked,previous)
            checkActive()
            mark("INSTALL_INTENT")
            rename(incoming,name)
            installed = true
            verify(name,replacement)
            checkActive()
            save()
        } catch (e: Exception) {
            val restored = if (parkedOk && active()) runCatching {
                verify(parked,previous)
                if (installed) { verify(name,replacement); rename(name,incoming) }
                rename(parked,name)
                verify(name,previous)
                mark("ROLLED_BACK")
            }.isSuccess else false
            throw IllegalStateException((e.message ?: "Update failed") + if (restored) "; original restored. Backup: ${backup.name}" else "; inspect recovery journal and backup: ${backup.name}",e)
        }
        runCatching { mark("COMMITTED") }
        progress.completed.incrementAndGet()
        "Updated and SHA-256 verified. Original retained as $parked; backup ${backup.name}"
    }
}
