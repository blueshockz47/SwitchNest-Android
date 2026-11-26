package com.switchnest.android
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URL
import javax.net.ssl.HttpsURLConnection

object ArtworkCache {
    @Synchronized fun load(context:Context,repo:String,fetch:Boolean):Bitmap? {
        if(!HomebrewCatalog.validRepository(repo)) return null
        if(fetch) original(context,repo)?.let { return it }
        val owner=repo.substringBefore('/').lowercase(java.util.Locale.ROOT)
        val dir=File(context.cacheDir,"owner-artwork").apply { mkdirs() }
        val file=File(dir,owner+".png")
        if(file.isFile && file.length()<=262144) {
            decode(file.readBytes())?.let { file.setLastModified(System.currentTimeMillis());return it }
        }
        if(!fetch) return null
        val network=context.getSystemService(android.net.ConnectivityManager::class.java)
        if(network.getNetworkCapabilities(network.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)!=true) return null
        return runCatching {
            val c=URL("https://github.com/"+owner+".png?size=96").openConnection() as HttpsURLConnection
            c.instanceFollowRedirects=false;c.connectTimeout=4000;c.readTimeout=4000
            val bytes=try {
                val code=c.responseCode
                if(code==200) read(c) else {
                    require(code in listOf(301,302,307,308))
                    val u=java.net.URI(c.getHeaderField("Location"))
                    require(u.scheme=="https" && u.host=="avatars.githubusercontent.com" && u.userInfo==null && u.port==-1)
                    val next=u.toURL().openConnection() as HttpsURLConnection
                    next.instanceFollowRedirects=false;next.connectTimeout=4000;next.readTimeout=4000
                    try { check(next.responseCode==200);read(next) } finally { next.disconnect() }
                }
            } finally { c.disconnect() }
            val bitmap=decode(bytes) ?: return null
            file.writeBytes(bytes)
            dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(100)?.forEach { it.delete() }
            bitmap
        }.getOrNull()
    }
    private fun original(context:Context,repo:String):Bitmap? {
        val dir=File(context.cacheDir,"project-artwork").apply { mkdirs() }
        val file=File(dir,repo.lowercase(java.util.Locale.ROOT).replace('/','_')+".img")
        if(file.isFile && file.length()<=262144) decode(file.readBytes())?.let { return it }
        val network=context.getSystemService(android.net.ConnectivityManager::class.java)
        if(network.getNetworkCapabilities(network.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)!=true) return null
        for(path in listOf("icon.jpg","icon.png","assets/icon.png")) {
            val bitmap=runCatching {
                val c=URL("https://raw.githubusercontent.com/$repo/HEAD/$path").openConnection() as HttpsURLConnection
                c.instanceFollowRedirects=false;c.connectTimeout=2000;c.readTimeout=2000
                try {
                    if(c.responseCode!=200) null else {
                        val bytes=read(c)
                        decode(bytes)?.also { file.writeBytes(bytes);dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(100)?.forEach { it.delete() } }
                    }
                } finally { c.disconnect() }
            }.getOrNull()
            if(bitmap!=null) return bitmap
        }
        return null
    }
    private fun read(c:HttpsURLConnection):ByteArray=c.inputStream.use { input ->
        val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(4096)
        while(true) { val n=input.read(buffer);if(n<0) break;require(out.size()+n<=262144);out.write(buffer,0,n) }
        out.toByteArray()
    }
    private fun decode(bytes:ByteArray):Bitmap? {
        val opts=BitmapFactory.Options().apply { inJustDecodeBounds=true }
        BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts)
        if(opts.outWidth !in 1..256 || opts.outHeight !in 1..256) return null
        return BitmapFactory.decodeByteArray(bytes,0,bytes.size)
    }
}
@Composable fun HomebrewArtwork(entry:HomebrewEntry) {
    val context=LocalContext.current
    var requested by remember(entry.repository) { mutableStateOf(true) }
    var bitmap by remember(entry.repository) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(entry.repository,requested) {
        bitmap=withContext(Dispatchers.IO) { runCatching { ArtworkCache.load(context,entry.repository,requested) }.getOrNull() }
    }
    val image=bitmap
    if(image!=null) Image(image.asImageBitmap(),contentDescription="Homebrew artwork or repository avatar",modifier=Modifier.size(48.dp))
    else TextButton(onClick={requested=true},enabled=!requested && HomebrewCatalog.validRepository(entry.repository)) {
        Text(entry.name.take(2).uppercase(java.util.Locale.ROOT),style=MaterialTheme.typography.titleLarge)
    }
}
