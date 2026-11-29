package com.switchnest.android

import java.io.File
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID

object HomebrewUpdate {
    fun eligible(old: InstallReceipt, files: List<InstalledFile>): Boolean =
        !old.removed && HomebrewBackup.eligible(old.files) && HomebrewBackup.eligible(files) &&
        old.files.map { it.path }.toSet() == files.map { it.path }.toSet() &&
        files.any { it.path.endsWith(".nro",true) } &&
        files.all { file -> file.path.endsWith(".nro",true) || old.files.any { it == file } }

    fun update(root: File, staged: File, old: InstallReceipt, next: InstallReceipt,
               sourceIp: String, targetIp: String, port: Int, progress: InstallProgress,
               active: () -> Boolean, save: () -> Unit): String = FtpBrowser.exclusive {
        require(old.repo.equals(next.repo,true) && old.target == next.target && old.target == "$targetIp:$port")
        require(eligible(old,next.files)) { "Matching paths required; non-NRO files must be unchanged" }
        val plan = HomebrewInstall.plan(staged).associate { it.second to it.first }
        val (source,target) = HomebrewInstall.endpoints(sourceIp,targetIp)
        fun checkActive() { progress.check(); check(active()) { "Hotspot changed" } }
        data class Change(val old: InstalledFile,val next: InstalledFile,val local: File,
                          val parked: String,val incoming: String,var parkedOk: Boolean = false,var installed: Boolean = false) {
            val parent get() = this.old.path.substringBeforeLast('/')
            val name get() = this.old.path.substringAfterLast('/')
        }
        val changes = next.files.filter { file -> old.files.first { it.path == file.path } != file }.map { file ->
            val id = UUID.randomUUID().toString()
            val local = plan.getValue(file.path)
            check(local.length() == file.size && HomebrewBackup.hash(local) == file.sha256)
            Change(old.files.first { it.path == file.path },file,local,".switchnest-$id.old",".switchnest-$id.new")
        }
        fun verify(path: String, file: InstalledFile) {
            check(active()) { "Hotspot changed" }
            val digest = MessageDigest.getInstance("SHA-256")
            val sink = object : OutputStream() {
                override fun write(b: Int) { digest.update(b.toByte()) }
                override fun write(b: ByteArray, off: Int, len: Int) { digest.update(b,off,len) }
            }
            FtpBrowser.download(source,target,port,path,sink,TransferMonitor(path,file.size,false))
            check(digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == file.sha256) { "Content mismatch: $path" }
        }
        fun rename(c: Change, from: String, to: String) {
            check(active()) { "Hotspot changed" }
            FtpBrowser.mutate(source,target,port,c.parent,"Rename",BrowserEntry(from,false,0),to)
        }
        checkActive()
        val backup = HomebrewBackup.backup(root,old,sourceIp,targetIp,port) { active() && !progress.cancelled.get() }
        val journal = File(backup,"update-journal.txt")
        fun mark(state: String) {
            java.io.FileOutputStream(journal,true).use { out ->
                out.write(("$state\n").toByteArray()); out.fd.sync()
            }
        }
        mark("target=${old.target}")
        changes.forEach { mark("path=${it.old.path}\tparked=${it.parked}\tincoming=${it.incoming}\tnewHash=${it.next.sha256}") }
        try {
            for (c in changes) {
                checkActive()
                progress.path = c.old.path
                val monitor = TransferMonitor(c.incoming,c.next.size,true)
                progress.current = monitor
                try { c.local.inputStream().use { FtpBrowser.upload(source,target,port,c.parent,c.incoming,it,monitor) } }
                finally { progress.current = null }
                verify("${c.parent}/${c.incoming}",c.next)
            }
            for (c in changes) {
                checkActive()
                verify(c.old.path,c.old)
                checkActive()
                mark("PARK_INTENT ${c.old.path}")
                rename(c,c.name,c.parked)
                c.parkedOk = true
                mark("PARKED ${c.old.path}")
                verify("${c.parent}/${c.parked}",c.old)
                checkActive()
                mark("INSTALL_INTENT ${c.old.path}")
                rename(c,c.incoming,c.name)
                c.installed = true
                verify(c.old.path,c.next)
                progress.completed.incrementAndGet()
            }
            for (file in next.files) { checkActive(); verify(file.path,file) }
            checkActive()
            save()
        } catch (e: Exception) {
            var restored = true
            for (c in changes.asReversed().filter { it.parkedOk }) {
                if (!runCatching {
                    verify("${c.parent}/${c.parked}",c.old)
                    if (c.installed) { verify(c.old.path,c.next); rename(c,c.name,c.incoming) }
                    rename(c,c.parked,c.name)
                    verify(c.old.path,c.old)
                    mark("ROLLED_BACK ${c.old.path}")
                }.isSuccess) restored = false
            }
            throw IllegalStateException((e.message ?: "Update failed") + "; rollback attempts complete: $restored. Inspect journal and backup: ${backup.name}",e)
        }
        runCatching { mark("COMMITTED") }
        "Updated ${changes.size} NRO files; original copies retained. Backup ${backup.name}"
    }
}
