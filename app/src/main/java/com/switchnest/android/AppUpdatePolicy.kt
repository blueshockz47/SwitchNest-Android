package com.switchnest.android

import java.net.URI
import java.util.Locale

/** Pure validation shared by release discovery, download, and archive checks. */
internal object AppUpdatePolicy {
    const val RELEASES = "https://api.github.com/repos/blueshockz47/SwitchNest-Android/releases?per_page=10"
    const val MAX_APK = 100L * 1024 * 1024
    private const val RELEASE_PATH = "/blueshockz47/SwitchNest-Android/releases/download/"
    private val safeComponent = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,159}")
    private val numericVersion = Regex("v?([0-9]{1,9})\\.([0-9]{1,9})\\.([0-9]{1,9})(?:[-+][A-Za-z0-9._+-]+)?", RegexOption.IGNORE_CASE)
    private val digest = Regex("sha256:[0-9a-f]{64}", RegexOption.IGNORE_CASE)
    private val cdnHosts = setOf("release-assets.githubusercontent.com", "objects.githubusercontent.com")

    fun sha256(value: String): String? =
        value.takeIf(digest::matches)?.substringAfter(':')?.lowercase(Locale.ROOT)

    fun sameTag(tag: String, installedVersion: String): Boolean {
        fun canonical(value: String) = value.trim().lowercase(Locale.ROOT).removePrefix("v")
        return canonical(tag).isNotEmpty() && canonical(tag) == canonical(installedVersion)
    }

    fun definitelyOlderTag(tag: String, installedVersion: String): Boolean {
        fun core(value: String) = numericVersion.matchEntire(value.trim())
            ?.groupValues?.drop(1)?.map(String::toInt)
        val candidate = core(tag) ?: return false
        val installed = core(installedVersion) ?: return false
        for (i in 0..2) if (candidate[i] != installed[i]) return candidate[i] < installed[i]
        // Qualifiers can be project-specific. Let Android versionCode decide.
        return false
    }

    fun apkName(filename: String): Boolean = safeComponent.matches(filename) &&
        (filename.equals("SwitchNest-Android.apk", ignoreCase = true) ||
            (filename.startsWith("SwitchNest-Android-", ignoreCase = true) &&
                filename.endsWith(".apk", ignoreCase = true)))

    private fun https(uri: URI): Boolean =
        uri.scheme == "https" && uri.host != null && uri.userInfo == null &&
            uri.rawFragment == null && (uri.port == -1 || uri.port == 443)

    fun releaseAsset(rawUrl: String, tag: String, filename: String): URI? {
        if (!safeComponent.matches(tag) || !apkName(filename)) return null
        val parsed = runCatching { URI(rawUrl) }.getOrNull() ?: return null
        return parsed.takeIf {
            https(it) && it.host.equals("github.com", ignoreCase = true) && it.rawQuery == null &&
                it.rawPath == "$RELEASE_PATH$tag/$filename"
        }
    }

    fun redirect(from: URI, location: String?, original: URI): URI? {
        val next = runCatching { from.resolve(location ?: return null) }.getOrNull() ?: return null
        if (!https(next)) return null
        return next.takeIf {
            it == original ||
                (it.host.lowercase(Locale.ROOT) in cdnHosts && it.rawPath.startsWith("/") && it.rawPath.length > 1)
        }
    }

    fun compatible(
        installedPackage: String, installedVersion: Long, installedCerts: Set<String>,
        candidatePackage: String, candidateVersion: Long, candidateCerts: Set<String>,
    ): Boolean = installedPackage == candidatePackage && candidateVersion > installedVersion &&
        installedCerts.isNotEmpty() && installedCerts == candidateCerts
}
