package com.switchnest.android

import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection

data class ReleaseAsset(val name: String, val size: Long, val url: String)
data class HomebrewRelease(val tag: String, val published: String, val notes: String, val assets: List<ReleaseAsset>)
object GithubReleases {
    private data class Cached(val release: HomebrewRelease, val time: Long)
    private val cache = object : LinkedHashMap<String, Cached>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Cached>?): Boolean = size > 32
    }
    @Synchronized fun cached(repo: String): HomebrewRelease? = cache[repo.lowercase(java.util.Locale.ROOT)]?.release
    fun latest(repo: String, force: Boolean = false): HomebrewRelease {
        require(HomebrewCatalog.validRepository(repo))
        val key = repo.lowercase(java.util.Locale.ROOT)
        synchronized(this) {
            cache[key]?.let { if (!force && android.os.SystemClock.elapsedRealtime() - it.time < 600000) return it.release }
        }
        val connection = URL("https://api.github.com/repos/$repo/releases/latest").openConnection() as HttpsURLConnection
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 8000
        connection.readTimeout = 12000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("User-Agent", "SwitchNest-Android")
        connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        try {
            val code = connection.responseCode
            when (code) {
                200 -> Unit
                404 -> error("No public stable release found")
                403, 429 -> error("GitHub access restricted or rate limit reached. Try again later.")
                else -> error("GitHub returned HTTP $code")
            }
            val bytes = java.io.ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(8192)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    check(bytes.size() + n <= 2097152) { "Release metadata too large" }
                    bytes.write(buffer, 0, n)
                }
            }
            val release = parse(bytes.toString("UTF-8"))
            synchronized(this) { cache[key] = Cached(release, android.os.SystemClock.elapsedRealtime()) }
            return release
        } finally { connection.disconnect() }
    }
    fun parse(raw: String): HomebrewRelease {
        val json = JSONObject(raw)
        val array = json.optJSONArray("assets")
        val assets = mutableListOf<ReleaseAsset>()
        if (array != null) for (i in 0 until array.length()) {
            val asset = array.getJSONObject(i)
            val name = asset.optString("name")
            val url = asset.optString("browser_download_url")
            val uri = runCatching { java.net.URI(url) }.getOrNull()
            if ((name.endsWith(".nro", true) || name.endsWith(".zip", true)) && uri?.scheme == "https" && uri.host == "github.com" && uri.userInfo == null && uri.port == -1 && uri.path.contains("/releases/download/")) {
                assets.add(ReleaseAsset(name, asset.optLong("size", -1), url))
            }
        }
        return HomebrewRelease(json.getString("tag_name"), json.optString("published_at"), json.optString("body").take(20000), assets)
    }
}
