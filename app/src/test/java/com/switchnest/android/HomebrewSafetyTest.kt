package com.switchnest.android

import org.junit.Test
import org.junit.Assert.*
import java.io.File
import java.net.URL

class HomebrewSafetyTest {
    @Test fun ftpPaths() {
        assertTrue(FtpBrowser.validPath("/"))
        assertTrue(FtpBrowser.validPath("/switch/app.nro"))
        listOf("switch/app.nro","/switch/../app.nro","/switch//app.nro","/switch/a\\b","/switch/a\n").forEach { assertFalse(it,FtpBrowser.validPath(it)) }
    }
    @Test fun archivePaths() {
        assertTrue(HomebrewDownload.safePath("switch/app/app.nro"))
        listOf("../a","/a","C:/a","a\\b","a//b","a/./b").forEach { assertFalse(it,HomebrewDownload.safePath(it)) }
    }
    @Test fun redirects() {
        assertTrue(HomebrewDownload.allowedRedirect(URL("https://release-assets.githubusercontent.com/file")))
        listOf("http://github.com/file","https://github.com.evil.example/file","https://user@github.com/file","https://github.com:444/file").forEach { assertFalse(it,HomebrewDownload.allowedRedirect(URL(it))) }
    }
    @Test fun installMapping() {
        val root = java.nio.file.Files.createTempDirectory("homebrew-test").toFile()
        try {
            File(root,"switch/app").mkdirs()
            File(root,"switch/app/app.nro").writeText("sample")
            File(root,"readme.txt").writeText("sample")
            assertEquals(listOf("/switch/app/app.nro","/switch/readme.txt"),HomebrewInstall.plan(root).map { it.second })
            File(root,"app").mkdir()
            File(root,"app/app.nro").writeText("duplicate")
            assertTrue(runCatching { HomebrewInstall.plan(root) }.isFailure)
        } finally { root.deleteRecursively() }
    }
}
