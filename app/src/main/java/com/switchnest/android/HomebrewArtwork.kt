package com.switchnest.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URL
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

internal object ArtworkCache {
    private const val maxOriginal = 2 * 1024 * 1024
    private const val maxCached = 64 * 1024
    private const val maxDimension = 2048
    private const val thumbnailSize = 144
    private const val cacheEntries = 96
    private const val cacheTtlMs = 7L * 24 * 60 * 60 * 1000
    private const val retryDelayMs = 5L * 60 * 1000
    private val formats = setOf("image/jpeg", "image/png", "image/webp")
    private val pool = Semaphore(3)
    private val stripes = Array(17) { Mutex() }
    private val images = LruCache<String, Bitmap>(48)
    private val misses = LruCache<String, Long>(96)
    private val diskLock = Any()

    suspend fun load(context: Context, repo: String): Bitmap? {
        val sources = HomebrewArtworkSources.candidates(repo)
        if (sources.isEmpty()) return null
        val key = HomebrewArtworkSources.cacheKey(sources)
        val stripe = stripes[(key.hashCode() and Int.MAX_VALUE) % stripes.size]
        return stripe.withLock {
            images.get(key) ?: pool.withPermit {
                withContext(Dispatchers.IO) {
                    val dir = File(context.cacheDir, "homebrew-thumbnails")
                    val file = File(dir, "$key.png")
                    val age = System.currentTimeMillis() - file.lastModified()
                    if (file.isFile && file.length() in 1L..maxCached.toLong() && age in 0L..cacheTtlMs) {
                        runCatching { decode(file.readBytes()) }.getOrNull()?.let { cached ->
                            images.put(key, cached)
                            return@withContext cached
                        }
                    }

                    // Do not fetch artwork over a verified-offline console/hotspot connection.
                    val manager = context.getSystemService(ConnectivityManager::class.java)
                        ?: return@withContext null
                    val network = manager.activeNetwork ?: return@withContext null
                    if (manager.getNetworkCapabilities(network)
                            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) != true) return@withContext null
                    if ((misses.get(key) ?: 0L) > SystemClock.elapsedRealtime()) return@withContext null

                    for (source in sources) {
                        val bitmap = runCatching {
                            val connection = network.openConnection(URL(source.url)) as HttpsURLConnection
                            connection.instanceFollowRedirects = false
                            connection.connectTimeout = 2_500
                            connection.readTimeout = 2_500
                            connection.setRequestProperty("Accept", "image/png,image/jpeg,image/webp")
                            try {
                                if (connection.responseCode != 200 || connection.contentLengthLong > maxOriginal) null
                                else {
                                    val bytes = read(connection)
                                    if (HomebrewArtworkSources.matches(source, bytes)) decode(bytes) else null
                                }
                            } finally {
                                connection.disconnect()
                            }
                        }.getOrNull() ?: continue

                        images.put(key, bitmap)
                        synchronized(diskLock) { runCatching { save(dir, file, bitmap) } }
                        return@withContext bitmap
                    }
                    misses.put(key, SystemClock.elapsedRealtime() + retryDelayMs)
                    null
                }
            }
        }
    }

    private fun read(connection: HttpsURLConnection): ByteArray = connection.inputStream.use { input ->
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            require(out.size() + n <= maxOriginal)
            out.write(buffer, 0, n)
        }
        out.toByteArray()
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        if (bytes.isEmpty() || bytes.size > maxOriginal) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val mime = bounds.outMimeType ?: return null
        if (bounds.outWidth !in 16..maxDimension || bounds.outHeight !in 16..maxDimension ||
            mime !in formats) return null
        val size = maxOf(bounds.outWidth, bounds.outHeight)
        val options = BitmapFactory.Options().apply {
            while (size / (inSampleSize.coerceAtLeast(1) * 2) >= thumbnailSize) {
                inSampleSize = inSampleSize.coerceAtLeast(1) * 2
            }
        }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        val edge = maxOf(bitmap.width, bitmap.height)
        if (edge <= thumbnailSize) return bitmap
        val width = maxOf(1, bitmap.width * thumbnailSize / edge)
        val height = maxOf(1, bitmap.height * thumbnailSize / edge)
        return Bitmap.createScaledBitmap(bitmap, width, height, true).also { bitmap.recycle() }
    }

    private fun save(dir: File, file: File, bitmap: Bitmap) {
        dir.mkdirs()
        val temp = File.createTempFile("icon-", ".tmp", dir)
        try {
            val encoded = temp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (encoded && temp.length() in 1L..maxCached.toLong()) {
                temp.renameTo(file)
                dir.listFiles()?.filter { it.extension == "png" }?.sortedByDescending { it.lastModified() }
                    ?.drop(cacheEntries)?.forEach { it.delete() }
            }
        } finally {
            temp.delete()
        }
    }
}

@Composable
fun HomebrewArtwork(entry: HomebrewEntry, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    var bitmap by remember(entry.repository) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(context, entry.repository) {
        bitmap = try {
            ArtworkCache.load(context, entry.repository)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null // Artwork failure must never interfere with catalog browsing.
        }
    }
    val image = bitmap
    Surface(
        modifier = modifier.size(44.dp),
        shape = RoundedCornerShape(9.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (image != null) {
                Image(
                    image.asImageBitmap(),
                    contentDescription = null, // The adjacent app name labels the card.
                    modifier = Modifier.size(40.dp),
                    contentScale = ContentScale.Fit
                )
            } else {
                Text(
                    entry.name.trim().take(2).uppercase(Locale.ROOT),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
