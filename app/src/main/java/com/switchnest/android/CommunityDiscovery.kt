package com.switchnest.android

import java.net.URI
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject

object CommunityDiscovery {
    const val directory = "https://switch2homebrew.com/"
    const val reddit = "https://www.reddit.com/r/switch2hacks/new.json?limit=25"
    const val iz2s = "https://raw.githubusercontent.com/dadadush/switch2-homebrew-catalog/main/catalog/catalog.tsv"
    const val brewstore = "https://raw.githubusercontent.com/HerXayah/brewstore-repo/main/packages.json"
    data class Announcement(val title:String,val url:String)
    data class Result(val entries:List<HomebrewEntry>,val posts:List<Announcement>,val warnings:List<String>)
    fun repo(url:String):String {
        val u=runCatching { URI(url) }.getOrNull() ?: return ""
        val path=u.path.orEmpty().trim('/')
        return if(u.scheme=="https" && u.host=="github.com" && u.userInfo==null && u.port==-1 && u.query==null && u.fragment==null && HomebrewCatalog.validRepository(path)) path else ""
    }
    fun category(raw:String,name:String):String {
        val s=name.lowercase(java.util.Locale.ROOT)
        if(listOf("moonlight","chiaki","strem").any { s.contains(it) }) return "Streaming"
        return when(raw.trim().lowercase(java.util.Locale.ROOT)) {
            "tools","tool","utilities","utility","system","file managers","file manager" -> "Tools"
            "games","game","gaming" -> "Games"
            "emulators","emulator","emulation" -> "Emulation"
            "media","music","audio","video" -> "Media"
            "streaming","stream" -> "Streaming"
            "fun","entertainment" -> "Fun"
            else -> "Other"
        }
    }
    private fun fetch(url:String):String {
        val u=URI(url)
        require(u.scheme=="https" && u.host in listOf("raw.githubusercontent.com","www.reddit.com") && u.userInfo==null && u.port==-1)
        val c=NetworkRoutes.internet(URL(url)) as HttpsURLConnection
        c.instanceFollowRedirects=false
        c.connectTimeout=5000
        c.readTimeout=8000
        c.setRequestProperty("User-Agent","SwitchNest-Android/0.5 (read-only catalog)")
        try {
            check(c.responseCode==200) { "HTTP "+c.responseCode }
            return c.inputStream.use { input ->
                val out=java.io.ByteArrayOutputStream()
                val buf=ByteArray(8192)
                while(true) {
                    val n=input.read(buf)
                    if(n<0) break
                    check(out.size()+n<=1024*1024) { "Catalog too large" }
                    out.write(buf,0,n)
                }
                out.toString("UTF-8")
            }
        } finally { c.disconnect() }
    }
    fun parseIz(text:String):List<HomebrewEntry> {
        val lines=text.lineSequence().iterator()
        require(lines.hasNext() && lines.next().trim()=="IZSTORE2")
        var name=""
        var cat=""
        val rows=mutableListOf<HomebrewEntry>()
        while(lines.hasNext() && rows.size<250) {
            val p=lines.next().split('\t')
            if(p[0]=="app") { name=p.getOrNull(4).orEmpty().take(100);cat=p.getOrNull(6).orEmpty() }
            if(p[0]=="repository" && name.isNotBlank()) {
                val r=repo(p.getOrNull(1).orEmpty())
                if(r.isNotEmpty()) rows.add(HomebrewEntry(name,r,category(cat,name+" "+r),"i2zs"))
            }
        }
        return rows
    }
    fun discover():Result {
        val entries=mutableListOf<HomebrewEntry>()
        val posts=mutableListOf<Announcement>()
        val warnings=mutableListOf<String>()
        runCatching { entries.addAll(parseIz(fetch(iz2s))) }.onFailure { warnings.add("i2zs unavailable") }
        runCatching {
            val includes=JSONObject(fetch(brewstore)).getJSONArray("include")
            var failures=0
            for(i in 0 until minOf(includes.length(),100)) {
                val url=includes.optString(i)
                if(!url.matches(Regex("https://raw\\.githubusercontent\\.com/HerXayah/brewstore-repo/main/packages/[A-Za-z0-9_.-]+/manifest\\.json"))) continue
                runCatching {
                    val packages=JSONObject(fetch(url)).getJSONArray("packages")
                    for(j in 0 until minOf(packages.length(),10)) {
                        val p=packages.optJSONObject(j) ?: continue
                        val r=repo(p.optString("url"))
                        if(r.isBlank()) continue
                        val name=p.optString("title").ifBlank { p.optString("name").ifBlank { r.substringAfter('/') } }.take(100)
                        entries.add(HomebrewEntry(name,r,category(p.optString("category"),name+" "+r),"BrewStore"))
                    }
                }.onFailure { failures++ }
                if(failures>=5) break
            }
            if(failures>0) warnings.add("BrewStore partially unavailable")
        }.onFailure { warnings.add("BrewStore unavailable") }
        runCatching {
            val children=JSONObject(fetch(reddit)).getJSONObject("data").getJSONArray("children")
            for(i in 0 until minOf(children.length(),25)) {
                val p=children.optJSONObject(i)?.optJSONObject("data") ?: continue
                val title=p.optString("title")
                val path=p.optString("permalink")
                if(path.matches(Regex("/r/switch2hacks/comments/[A-Za-z0-9]+/[^?#]*",RegexOption.IGNORE_CASE)) && !path.contains("..") && listOf("switch 2","switch2","kaihen","libounce","homebrew","release","github","port").any { title.contains(it,true) }) posts.add(Announcement(title.take(140),"https://www.reddit.com"+path))
            }
        }.onFailure { warnings.add("Reddit unavailable") }
        return Result(entries.distinctBy { it.repository.lowercase(java.util.Locale.ROOT) },posts.take(15),warnings)
    }
}
