package com.switchnest.android

import org.junit.Test
import org.junit.Assert.*

class CommunityCatalogTest {
    @Test fun repositoryValidation() {
        assertEquals("owner/project",CommunityDiscovery.repo("https://github.com/owner/project"))
        listOf("http://github.com/owner/project","https://github.com.evil.example/owner/project","https://github.com/owner/project/releases","https://github.com/owner/project?x=1","https://user@github.com/owner/project").forEach {
            assertEquals("",CommunityDiscovery.repo(it))
        }
    }
    @Test fun curatedCatalog() {
        assertEquals(38,HomebrewCatalog.starter.size)
        assertEquals(2,HomebrewCatalog.starter.count { it.repository.isBlank() })
        val repos=HomebrewCatalog.starter.map { it.repository }.filter { it.isNotBlank() }
        assertTrue(repos.all { HomebrewCatalog.validRepository(it) })
        assertEquals(repos.size,repos.map { it.lowercase(java.util.Locale.ROOT) }.distinct().size)
    }
    @Test fun parseCatalog() {
        val rows=CommunityDiscovery.parseIz("IZSTORE2\napp\ta\tb\tc\tExample\td\temulators\nrepository\thttps://github.com/owner/project\nrepository\thttps://evil.example/owner/project")
        assertEquals(1,rows.size)
        assertEquals(HomebrewEntry("Example","owner/project","Emulation","i2zs"),rows.first())
    }
    @Test fun preserveFailedSource() {
        val a=HomebrewEntry("A","owner/a","Tools","BrewStore")
        val b=HomebrewEntry("B","owner/b","Games","i2zs")
        val c=HomebrewEntry("C","owner/c","Games","i2zs")
        val post=CommunityDiscovery.Announcement("Example","https://www.reddit.com/r/switch2hacks/comments/abc/example/")
        val old=CommunityDiscovery.Result(listOf(a,b),listOf(post),emptyList())
        val fresh=CommunityDiscovery.Result(listOf(c),emptyList(),listOf("BrewStore unavailable","Reddit unavailable"))
        val merged=CommunityCache.merge(old,fresh)
        assertEquals(setOf(a,c),merged.entries.toSet())
        assertEquals(listOf(post),merged.posts)
    }
    @Test fun duplicateRepositories() {
        val a=HomebrewEntry("A","owner/project","Tools","BrewStore")
        val b=HomebrewEntry("B","Owner/Project","Tools","i2zs")
        val empty=CommunityDiscovery.Result(emptyList(),emptyList(),emptyList())
        assertEquals(1,CommunityCache.merge(empty,empty.copy(entries=listOf(a,b))).entries.size)
    }
}
