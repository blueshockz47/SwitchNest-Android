package com.switchnest.android

import org.junit.Assert.*
import org.junit.Test

class HomebrewArtworkSourcesTest {
    @Test fun curatedArtworkUsesTheCorrectPublicRepositoryAndPinnedDigest() {
        val source = HomebrewArtworkSources.candidates("example/project")
        assertTrue(source.all { it.sha256 == null })
        val original = HomebrewArtworkSources.candidates("RODPAD/sw2snes").single()
        assertTrue(original.url.startsWith("https://raw.githubusercontent.com/Rodpad/SW2SNES/"))
        assertTrue(original.url.matches(Regex("https://raw.githubusercontent.com/Rodpad/SW2SNES/[0-9a-f]{40}/icon\\.png")))
        assertEquals(64, original.sha256?.length)
        assertFalse(HomebrewArtworkSources.matches(original, "not original".encodeToByteArray()))
    }

    @Test fun arbitraryUrlsAndPathComponentsCannotBecomeArtworkRequests() {
        for (invalid in listOf("", "https://example.org/image.png", "..", "repo/..", "repo/.", "owner/repo?x=1", "owner/r%2Fx", "owner/x/sub")) {
            assertTrue(invalid, HomebrewArtworkSources.candidates(invalid).isEmpty())
        }
        val fallback = HomebrewArtworkSources.candidates("example/project")
        assertEquals(3, fallback.size)
        assertTrue(fallback.all { it.url.startsWith("https://raw.githubusercontent.com/example/project/HEAD/") })
    }

    @Test fun byteVerificationAndCacheIdentityFollowTheArtworkSource() {
        val digest = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        val source = HomebrewArtworkSource("https://raw.githubusercontent.com/example/project/HEAD/icon.png", digest)
        assertTrue(HomebrewArtworkSources.matches(source, "abc".encodeToByteArray()))
        assertFalse(HomebrewArtworkSources.matches(source, "abcd".encodeToByteArray()))
        assertNotEquals(HomebrewArtworkSources.cacheKey(listOf(source)),
            HomebrewArtworkSources.cacheKey(listOf(source.copy(sha256 = null))))
    }
}
