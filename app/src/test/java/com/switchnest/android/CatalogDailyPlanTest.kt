package com.switchnest.android

import org.junit.Assert.*
import org.junit.Test

class CatalogDailyPlanTest {
    private val featured = HomebrewPresentation.publishedSwitchNest.map { it.repository }

    @Test fun alwaysChecksFeaturedAndRotatesLargeUninstalledCatalog() {
        val installed = (0..13).map { "installed/project$it" }
        val catalog = (0..52).map { "catalog/project$it" }
        val checked = mutableSetOf<String>()
        var installCursor = 0
        var catalogCursor = 0
        repeat(5) {
            val p = CatalogDailyPlan.plan(featured, installed, catalog, installCursor, catalogCursor)
            assertEquals(featured,p.repos.take(3))
            assertEquals(20,p.repos.size)
            assertEquals(20,p.repos.map { it.lowercase() }.toSet().size)
            assertEquals(5,p.repos.count { it in installed })
            checked.addAll(p.repos)
            installCursor=p.installedCursor
            catalogCursor=p.catalogCursor
        }
        assertTrue(checked.containsAll(featured+installed+catalog))
    }

    @Test fun avoidsCaseDuplicatesAndSupportsSmallOrEmptySources() {
        val p = CatalogDailyPlan.plan(featured, emptyList(), listOf(featured.first().uppercase(),"","custom/one","CUSTOM/One"), -1, 0)
        assertEquals(featured+listOf("custom/one"),p.repos)
        assertEquals(emptyList<String>(),CatalogDailyPlan.plan(emptyList(),emptyList(),emptyList(),0,0).repos)
    }

    @Test fun refreshRespectsDailyWindowAndBadClock() {
        val now = 100L + CatalogDailyPlan.refreshIntervalMillis
        assertTrue(CatalogDailyPlan.isStale(0,now))
        assertTrue(CatalogDailyPlan.isStale(100,now))
        assertFalse(CatalogDailyPlan.isStale(101,now))
        assertTrue(CatalogDailyPlan.isStale(now+1,now))
    }
}
