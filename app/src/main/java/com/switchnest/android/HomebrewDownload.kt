package com.switchnest.android

import java.io.File
import java.io.InterruptedIOException
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipInputStream
import javax.net.ssl.HttpsURLConnection

class DownloadProgress(val total: Long) {
    val bytes = AtomicLong()
    val cancelled = AtomicBoolean()
    val started = android.os.SystemClock.elapsedRealtime()
    @Volatile var stage = "Downloading"
    fun check() { if (cancelled.get()) throw InterruptedIOException("Download cancelled") }
}
data class StagedHomebrew(val directory: File, val sha256: String, val verified: Boolean, val files: Int)
object HomebrewDownload {
    private const val LIMIT = 512L * 1024 * 1024
    private const val EXPANDED = 1024L * 1024 * 1024
    fun allowedRedirect(url: URL): Boolean = url.protocol == "https" && url.userInfo == null && url.port in listOf(-1, 443) && url.host in listOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")
    fun safePath(name: String): Boolean = name.isNotEmpty() && !name.startsWith("/") && name.split('/').all { FtpBrowser.validName(it) && ':' !in it }
    fun download(root: File, repo: String, asset: ReleaseAsset, progress: DownloadProgress, archiveOnly: Boolean = false): StagedHomebrew {
        require(GithubReleases.validAsset(repo, asset) && asset.size in 1..LIMIT) { "Invalid asset or exceeds 512 MiB" }
        check(root.isDirectory || root.mkdirs())
        check(root.usableSpace >= asset.size + 16L * 1024 * 1024) { "Not enough storage" }
        val stage = File(root, java.util.UUID.randomUUID().toString())
        check(stage.mkdir())
        try {
            val payload = File(stage, "payload.part")
            val digest = MessageDigest.getInstance("SHA-256")
            var url = URL(asset.url)
            var finished = false
            for (attempt in 0..5) {
                progress.check()
                check(allowedRedirect(url)) { "Untrusted download host" }
                val connection = NetworkRoutes.internet(url) as HttpsURLConnection
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 10000
                connection.readTimeout = 15000
                connection.setRequestProperty("User-Agent", "SwitchNest-Android")
                connection.setRequestProperty("Accept-Encoding", "identity")
                try {
                    val code = connection.responseCode
                    if (code in listOf(301,302,303,307,308)) {
                        url = URL(url, connection.getHeaderField("Location") ?: error("Missing redirect"))
                        continue
                    }
                    check(code == 200) { "Download HTTP $code" }
                    connection.inputStream.use { input ->
                        payload.outputStream().buffered().use { output ->
                            val buffer = ByteArray(65536)
                            while (true) {
                                progress.check()
                                val n = input.read(buffer)
                                if (n < 0) break
                                check(progress.bytes.get() + n <= asset.size) { "Download exceeds expected size" }
                                output.write(buffer, 0, n)
                                digest.update(buffer, 0, n)
                                progress.bytes.addAndGet(n.toLong())
                            }
                        }
                    }
                    finished = true
                    break
                } finally { connection.disconnect() }
            }
            check(finished && progress.bytes.get() == asset.size) { "Incomplete download" }
            val hash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
            val expected = asset.digest
            if (expected.isNotBlank()) check(expected.matches(Regex("sha256:[0-9a-fA-F]{64}")) && expected.substringAfter(':').equals(hash, true)) { "SHA-256 mismatch or unsupported digest" }
            progress.check()
            val output = File(stage, "files")
            check(output.mkdir())
            val count = if (asset.name.endsWith(".zip", true) && !archiveOnly) {
                progress.stage = "Extracting"
                val count = extract(payload, output, progress)
                check(payload.delete())
                count
            } else {
                check(payload.renameTo(File(output, asset.name)))
                1
            }
            progress.check()
            return StagedHomebrew(output, hash, expected.isNotBlank(), count)
        } catch (e: Exception) {
            stage.deleteRecursively()
            throw e
        }
    }
    fun extract(zip: File, output: File, progress: DownloadProgress): Int {
        val seen = HashSet<String>()
        val casing = HashMap<String,String>()
        java.util.zip.ZipFile(zip).use { archive -> check(archive.size() in 1..4096) { "Invalid archive entry count" } }
        var total = 0L
        var files = 0
        var entries = 0
        ZipInputStream(zip.inputStream().buffered()).use { input ->
            while (true) {
                progress.check()
                val entry = input.nextEntry ?: break
                check(++entries <= 4096) { "Too many archive entries" }
                val name = if (entry.isDirectory) entry.name.removeSuffix("/") else entry.name
                check(safePath(name) && seen.add(name.lowercase(java.util.Locale.ROOT))) { "Unsafe or duplicate archive path" }
                val parts = name.split('/')
                for (i in parts.indices) {
                    val prefix = parts.take(i + 1).joinToString("/")
                    val previous = casing.putIfAbsent(prefix.lowercase(java.util.Locale.ROOT), prefix)
                    check(previous == null || previous == prefix) { "Case-conflicting archive paths" }
                }
                val target = File(output, name)
                check(target.canonicalPath.startsWith(output.canonicalPath + File.separator))
                if (entry.isDirectory) {
                    check(input.read() == -1) { "Directory entry contains data" }
                    check(target.isDirectory || target.mkdirs())
                } else {
                    check(target.parentFile!!.isDirectory || target.parentFile!!.mkdirs())
                    check(target.createNewFile()) { "Archive path conflict" }
                    target.outputStream().buffered().use { stream ->
                        val buffer = ByteArray(65536)
                        while (true) {
                            progress.check()
                            val n = input.read(buffer)
                            if (n < 0) break
                            total += n
                            check(total <= EXPANDED && output.usableSpace >= 16L * 1024 * 1024 + n) { "Extraction limit or storage exhausted" }
                            stream.write(buffer, 0, n)
                        }
                    }
                    files++
                }
                input.closeEntry()
            }
        }
        check(files > 0) { "Empty archive" }
        return files
    }
}
