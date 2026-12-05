package com.switchnest.android

import org.junit.Assert.*
import org.junit.Test

class HomebrewPresentationTest {
    private val catalog = HomebrewPresentation.publishedSwitchNest
    private val outside = HomebrewEntry("A third-party app", "some-owner/application", "Tools")

    @Test fun allFeaturesOnlyPublishedSwitchNestProjects() {
        val sections = HomebrewPresentation.sections(listOf(outside) + catalog, "All")
        assertEquals(listOf("SwitchNest", "More homebrew"), sections.map { it.title })
        assertEquals(listOf("NS2xSNES9x", "NS2xUSBDirect", "NS2xZilla"), sections.first().entries.map { it.name })
        assertEquals(listOf(outside), sections.last().entries)
    }

    @Test fun categoryAndSearchResultsDoNotCreateDuplicatesOrEmptyFeaturedHeaders() {
        val tools = (catalog + outside).filter { it.category == "Tools" }
        assertEquals(HomebrewPresentation.Section(null, tools), HomebrewPresentation.sections(tools,"Tools").single())
        assertNull(HomebrewPresentation.sections(listOf(outside), "All").single().title)
        assertTrue(HomebrewPresentation.sections(emptyList(), "All").isEmpty())
    }

    @Test fun officialEntriesWinCaseInsensitiveDeduplication() {
        val community = HomebrewEntry("Different title", "BLUESHOCKZ47/ns2xzilla", "Other", "community")
        val merged = HomebrewPresentation.merge(catalog, emptyList(), listOf(community,outside))
        assertEquals(catalog + outside, merged)
    }

    @Test fun categoryFallbackUsesDistinctRecognizableMarks() {
        val categories = listOf("Games", "Emulation", "Tools", "Streaming", "Media", "Fun", "Other")
        assertEquals(categories.size, categories.map(HomebrewPresentation::mark).toSet().size)
        assertEquals(HomebrewPresentation.Mark.CHIP, HomebrewPresentation.mark(" Emulators "))
        assertEquals(HomebrewPresentation.Mark.APP, HomebrewPresentation.mark("Custom"))
    }
}
