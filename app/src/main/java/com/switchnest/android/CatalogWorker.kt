package com.switchnest.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.work.*
import org.json.JSONArray
import java.util.Locale
import java.util.concurrent.TimeUnit

object CatalogSchedule {
    fun prefs(context:Context) = context.getSharedPreferences("catalog_schedule",Context.MODE_PRIVATE)
    fun configure(context:Context, replace:Boolean = true) {
        val p = prefs(context)
        val wm = WorkManager.getInstance(context)
        if (!p.getBoolean("enabled",true)) { wm.cancelUniqueWork("catalog-daily"); return }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (p.getBoolean("wifi",true)) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<CatalogWorker>(24,TimeUnit.HOURS)
            .setConstraints(constraints).build()
        val policy = if (replace) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP
        wm.enqueueUniquePeriodicWork("catalog-daily",policy,request)
    }
}

class CatalogWorker(context:Context,params:WorkerParameters) : Worker(context,params) {
    override fun doWork():Result {
        val context = applicationContext
        val prefs = CatalogSchedule.prefs(context)
        fun enabled() = prefs.getBoolean("enabled",true) && !isStopped
        if (!enabled()) return Result.success()
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val network = manager.activeNetwork ?: return Result.retry()
        fun suitable(): Boolean {
            val caps = manager.getNetworkCapabilities(network) ?: return false
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ||
                !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return false
            return !prefs.getBoolean("wifi",true) ||
                (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
        }
        if (!suitable()) return Result.retry()
        return NetworkRoutes.onInternetNetwork(network) {
            val previous = CommunityCache.read(context)
            val snapshot = runCatching { CommunityCache.refreshIfStale(context) }.getOrElse { return@onInternetNetwork Result.retry() }
            val key: (String) -> String = { it.lowercase(Locale.ROOT) }
            val known = (previous.result.entries + HomebrewCatalog.starter).map { key(it.repository) }.toSet()
            val newCount = if (previous.checked == 0L) 0 else snapshot.result.entries.count { key(it.repository) !in known }

            val records = runCatching { InstalledHomebrew(context).records() }.getOrDefault(emptyList())
                .groupBy { key(it.repo) to it.target }.values.mapNotNull { it.lastOrNull() }
                .filter { !it.removed && HomebrewCatalog.validRepository(it.repo) }
                .groupBy { key(it.repo) }.toSortedMap()
            val custom = runCatching {
                val raw = context.getSharedPreferences("homebrew_catalog",Context.MODE_PRIVATE)
                    .getString("custom","[]").orEmpty()
                require(raw.length <= 1024 * 1024)
                val entries = JSONArray(raw)
                (0 until minOf(entries.length(), 100)).mapNotNull { entries.optJSONObject(it)?.optString("repository") }
            }.getOrDefault(emptyList())
            val repos = (HomebrewCatalog.starter.map { it.repository } + custom +
                snapshot.result.entries.map { it.repository }).filter(HomebrewCatalog::validRepository)
            val daily = CatalogDailyPlan.plan(HomebrewPresentation.publishedSwitchNest.map { it.repository },
                records.values.map { it.first().repo }, repos, prefs.getInt("cursor",0), prefs.getInt("catalog_cursor",0))
            val notifications = context.getSystemService(NotificationManager::class.java)
            val channel = "catalog_updates"
            notifications.createNotificationChannel(NotificationChannel(channel,"Homebrew updates",NotificationManager.IMPORTANCE_DEFAULT))
            val allowed = notifications.areNotificationsEnabled() &&
                notifications.getNotificationChannel(channel)?.importance != NotificationManager.IMPORTANCE_NONE &&
                (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
            var changed = 0
            var rateLimited = false
            val edit = prefs.edit()
            for (repo in daily.repos) {
                if (!enabled()) return@onInternetNetwork Result.success()
                if (!suitable()) return@onInternetNetwork Result.retry()
                val latest = try {
                    if (prefs.getBoolean("prerelease",false)) GithubReleases.history(repo,1).firstOrNull { release ->
                        release.assets.any { GithubReleases.validAsset(repo,it) }
                    } else GithubReleases.latest(repo,true)
                } catch (_: GithubRateLimited) {
                    rateLimited = true
                    break
                } catch (_: Exception) {
                    null
                } ?: continue
                if (latest.assets.none { GithubReleases.validAsset(repo,it) }) continue
                val id = key(repo)
                edit.putString("latest:$id",latest.tag)
                if (records[id].orEmpty().any { it.tag != latest.tag } && prefs.getString("seen:$id","") != latest.tag) {
                    changed++
                    if (allowed) edit.putString("seen:$id",latest.tag)
                }
            }
            if (!enabled()) return@onInternetNetwork Result.success()
            if (!rateLimited) edit.putInt("cursor",daily.installedCursor).putInt("catalog_cursor",daily.catalogCursor)
            edit.putLong("last_check",System.currentTimeMillis()).apply()
            if (allowed && (newCount > 0 || changed > 0)) runCatching {
                val intent = PendingIntent.getActivity(context,0,Intent(context,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                notifications.notify(503,Notification.Builder(context,channel).setSmallIcon(android.R.drawable.stat_notify_sync)
                    .setContentTitle("SwitchNest Homebrew").setContentText("$newCount new listings • $changed release differences")
                    .setContentIntent(intent).setAutoCancel(true).build())
            }
            Result.success()
        }
    }
}
