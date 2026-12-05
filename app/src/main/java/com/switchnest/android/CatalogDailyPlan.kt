package com.switchnest.android

import java.util.Locale

internal object CatalogDailyPlan {
    const val maxChecks = 20
    const val maxInstalledPriority = 5
    const val refreshIntervalMillis = 24 * 60 * 60 * 1000L

    data class Plan(val repos: List<String>, val installedCursor: Int, val catalogCursor: Int)

    fun isStale(checked: Long, now: Long) =
        checked <= 0 || now < checked || now - checked >= refreshIntervalMillis

    private fun key(repo: String) = repo.lowercase(Locale.ROOT)
    private fun distinct(rows: List<String>) = rows.filter { it.isNotBlank() }.distinctBy(::key)
    private fun rotate(rows: List<String>, cursor: Int, budget: Int): Pair<List<String>, Int> {
        if (rows.isEmpty()) return emptyList<String>() to 0
        val start = cursor.coerceAtLeast(0) % rows.size
        val count = minOf(budget, rows.size)
        return List(count) { rows[(start + it) % rows.size] } to ((start + count) % rows.size)
    }

    fun plan(featured: List<String>, installed: List<String>, catalog: List<String>,
             installedCursor: Int, catalogCursor: Int): Plan {
        val pinned = distinct(featured).take(maxChecks)
        val pinKeys = pinned.map(::key).toSet()
        val installedRows = distinct(installed).filter { key(it) !in pinKeys }
        val (priority, nextInstalled) = rotate(installedRows, installedCursor, minOf(maxInstalledPriority,maxChecks-pinned.size))
        val skipped = (pinned + priority).map(::key).toSet()
        val occupied = pinKeys + installedRows.map(::key)
        val extra = distinct(catalog).filter { key(it) !in occupied }
        val catalogRows = extra.ifEmpty { distinct(catalog + installedRows).filter { key(it) !in skipped } }
        val (remaining, nextCatalog) = rotate(catalogRows, catalogCursor, maxChecks - pinned.size - priority.size)
        return Plan(pinned + priority + remaining, nextInstalled, nextCatalog)
    }
}
