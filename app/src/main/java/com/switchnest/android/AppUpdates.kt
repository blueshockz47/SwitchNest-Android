package com.switchnest.android

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.URI
import java.security.MessageDigest
import java.time.Instant
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal class AppUpdateProblem(message: String) : IOException(message)

internal data class AppUpdateAsset(
    val tag: String, val url: URI, val size: Long, val sha256: String,
)
internal data class VerifiedAppUpdate internal constructor(val file: File, val versionName: String)

internal object AppUpdates {
    private const val METADATA_LIMIT = 1024 * 1024
    private const val UPDATE_CACHE = "app-updates"
    private const val READY_CACHE = "ready"
    private const val REDIRECT_LIMIT = 5

    @Suppress("DEPRECATION")
    private fun installed(context: Context): PackageInfo =
        context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)

    /** GitHub's list endpoint includes published beta/pre-releases, unlike /latest. */
    suspend fun check(context: Context): AppUpdateAsset? = withContext(Dispatchers.IO) {
        val version = installed(context).versionName ?: BuildConfig.VERSION_NAME
        val url = URI(AppUpdatePolicy.RELEASES)
        val releases = request(url, redirects = false) { input, _ ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            val started = System.nanoTime()
            while (true) {
                currentCoroutineContext().ensureActive()
                if (System.nanoTime() - started > 60 * 1_000_000_000L)
                    fail("The GitHub update check took too long. Try again.")
                val count = input.read(buffer)
                if (count < 0) break
                if (count > METADATA_LIMIT - out.size()) fail("GitHub release information is too large.")
                out.write(buffer, 0, count)
            }
            JSONArray(out.toString(Charsets.UTF_8.name()))
        }
        val release = (0 until minOf(releases.length(), 10)).mapNotNull(releases::optJSONObject)
            .filter { !it.optBoolean("draft") && hasApk(it) }
            .mapNotNull { release ->
                runCatching { Instant.parse(release.optString("published_at")) }.getOrNull()?.let { it to release }
            }
            // Publishing a new APK requires a new release/tag.
            .maxByOrNull { it.first }?.second
            ?: fail("No SwitchNest APK is attached to a published GitHub release.")
        val tag = release.optString("tag_name")
        if (AppUpdatePolicy.sameTag(tag, version) || AppUpdatePolicy.definitelyOlderTag(tag, version))
            return@withContext null
        val assets = release.optJSONArray("assets") ?: fail("This release has no APK.")
        val eligible = (0 until minOf(assets.length(), 100)).mapNotNull { i ->
            val item = assets.optJSONObject(i) ?: return@mapNotNull null
            val name = item.optString("name")
            val url = AppUpdatePolicy.releaseAsset(item.optString("browser_download_url"), tag, name)
                ?: return@mapNotNull null
            val size = item.optLong("size")
            val sha = AppUpdatePolicy.sha256(item.optString("digest")) ?: return@mapNotNull null
            if (item.optString("state") != "uploaded" || size !in 1..AppUpdatePolicy.MAX_APK)
                return@mapNotNull null
            AppUpdateAsset(tag, url, size, sha)
        }
        eligible.singleOrNull() ?: fail(
            "This release needs exactly one uploaded APK with a GitHub SHA-256 checksum (100 MiB max)."
        )
    }

    private fun hasApk(release: JSONObject): Boolean {
        val assets = release.optJSONArray("assets") ?: return false
        return (0 until minOf(assets.length(), 100)).any { i ->
            assets.optJSONObject(i)?.optString("name")?.let(AppUpdatePolicy::apkName) == true
        }
    }

    @Suppress("DEPRECATION")
    suspend fun download(context: Context, asset: AppUpdateAsset): VerifiedAppUpdate = withContext(Dispatchers.IO) {
        val folder = File(context.cacheDir, UPDATE_CACHE)
        if (!folder.mkdirs() && !folder.isDirectory) fail("Cannot open the update cache.")
        val ready = File(folder, READY_CACHE)
        if (!ready.mkdirs() && !ready.isDirectory) fail("Cannot open the verified update cache.")
        // Delete only our own past staging files, not unrelated cache data.
        val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        for (dir in listOf(folder, ready)) {
            dir.listFiles()?.filter { it.isFile && it.name.startsWith("switchnest-") && it.lastModified() < cutoff }
                ?.forEach { it.delete() }
        }
        val staging = File.createTempFile("switchnest-", ".download.apk", folder)
        var verified: File? = null
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            request(asset.url, redirects = true) { input, length ->
                if (length >= 0L && length != asset.size) fail("GitHub reported an unexpected APK size.")
                var received = 0L
                val buffer = ByteArray(64 * 1024)
                val started = System.nanoTime()
                staging.outputStream().use { output ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        if (System.nanoTime() - started > 8 * 60 * 1_000_000_000L)
                            fail("The APK download took too long. Try again.")
                        val count = input.read(buffer)
                        if (count < 0) break
                        received += count
                        if (received > asset.size || received > AppUpdatePolicy.MAX_APK)
                            fail("The APK download exceeded its expected size.")
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                }
                if (received != asset.size || digest.digest().hex() != asset.sha256)
                    fail("The APK did not match GitHub's SHA-256 checksum.")
            }
            currentCoroutineContext().ensureActive()
            val manager = context.packageManager
            val current = installed(context)
            val apk = manager.getPackageArchiveInfo(staging.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
                ?: fail("Android could not read this APK.")
            if (apk.packageName != context.packageName)
                fail("This APK belongs to a different app.")
            if (apk.longVersionCode <= current.longVersionCode)
                fail("This APK is not newer than the installed app.")
            if (!AppUpdatePolicy.compatible(
                    context.packageName, current.longVersionCode, current.signers(),
                    apk.packageName, apk.longVersionCode, apk.signers()
                )
            ) fail("This APK was not signed with the same key as the installed app.")
            val final = File(ready, staging.name.removeSuffix(".download.apk") + ".apk")
            if (!staging.renameTo(final)) fail("Could not save the verified APK.")
            verified = final
            VerifiedAppUpdate(final, apk.versionName ?: asset.tag)
        } finally {
            if (verified == null) staging.delete()
        }
    }

    fun installIntent(context: Context, verified: VerifiedAppUpdate): Intent {
        val folder = File(File(context.cacheDir, UPDATE_CACHE), READY_CACHE).canonicalFile
        val file = verified.file.canonicalFile
        if (file.parentFile != folder || !file.name.endsWith(".apk") || !file.isFile)
            fail("The verified APK is no longer available. Download it again.")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.appupdates", file)
        return Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    fun permissionIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", context.packageName, null))

    private suspend fun <T> request(
        original: URI, redirects: Boolean,
        consume: suspend (java.io.InputStream, Long) -> T,
    ): T {
        var url = original
        repeat(REDIRECT_LIMIT + 1) {
            currentCoroutineContext().ensureActive()
            val connection = url.toURL().openConnection() as HttpsURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 10_000
                connection.readTimeout = 15_000
                connection.setRequestProperty("User-Agent", "SwitchNest-Android")
                connection.setRequestProperty("Accept-Encoding", "identity")
                connection.setRequestProperty("Accept", if (redirects) "application/octet-stream" else "application/vnd.github+json")
                when (val status = connection.responseCode) {
                    200 -> return connection.inputStream.use { consume(it, connection.contentLengthLong) }
                    301, 302, 303, 307, 308 -> {
                        if (!redirects) fail("GitHub redirected the release check unexpectedly.")
                        url = AppUpdatePolicy.redirect(url, connection.getHeaderField("Location"), original)
                            ?: fail("GitHub redirected the APK to an unexpected host.")
                    }
                    403, 429 -> fail("GitHub temporarily blocked the request. Try again later.")
                    404 -> fail("The GitHub release or APK could not be found.")
                    else -> fail("GitHub returned HTTP $status. Try again later.")
                }
            } finally {
                connection.disconnect()
            }
        }
        fail("The APK download redirected too many times.")
    }

    private fun PackageInfo.signers(): Set<String> = signingInfo?.apkContentsSigners.orEmpty()
        .map { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).hex() }.toSet()

    private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun fail(message: String): Nothing = throw AppUpdateProblem(message)
}
