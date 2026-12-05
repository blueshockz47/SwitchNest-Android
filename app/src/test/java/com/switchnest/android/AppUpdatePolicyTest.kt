package com.switchnest.android

import org.junit.Assert.*
import org.junit.Test

class AppUpdatePolicyTest {
    private val tag = "v1.0.1-Beta"
    private val filename = "SwitchNest-Android-v1.0.1-Beta.apk"
    private val url = "https://github.com/blueshockz47/SwitchNest-Android/releases/download/$tag/$filename"

    @Test fun onlyExactRepositoryTagAndApkAreAllowed() {
        assertNotNull(AppUpdatePolicy.releaseAsset(url, tag, filename))
        assertTrue(AppUpdatePolicy.apkName("SwitchNest-Android.apk"))
        assertFalse(AppUpdatePolicy.apkName("Other-tool.apk"))
        assertNull(AppUpdatePolicy.releaseAsset(url.replace("blueshockz47", "other-owner"), tag, filename))
        assertNull(AppUpdatePolicy.releaseAsset(url.replace("https:", "http:"), tag, filename))
        assertNull(AppUpdatePolicy.releaseAsset(url.replace("github.com", "github.com.example.com"), tag, filename))
        assertNull(AppUpdatePolicy.releaseAsset(url.replace("github.com", "name@github.com"), tag, filename))
        assertNull(AppUpdatePolicy.releaseAsset(url, "v1.0.2", filename))
        assertNull(AppUpdatePolicy.releaseAsset(url + "?download=true", tag, filename))
    }

    @Test fun redirectsAreRestrictedToGithubAssetStorage() {
        val original = checkNotNull(AppUpdatePolicy.releaseAsset(url, tag, filename))
        assertNotNull(AppUpdatePolicy.redirect(
            original, "https://release-assets.githubusercontent.com/github-production-release-asset/a?token=short", original
        ))
        assertNotNull(AppUpdatePolicy.redirect(original, "https://objects.githubusercontent.com/asset/sign", original))
        assertNull(AppUpdatePolicy.redirect(original, "https://github.com/other/other/blob/main/app.apk", original))
        assertNull(AppUpdatePolicy.redirect(original, "https://release-assets.githubusercontent.com:8080/a", original))
        assertNull(AppUpdatePolicy.redirect(original, "http://objects.githubusercontent.com/a", original))
        assertNull(AppUpdatePolicy.redirect(original, "https://cdn.example.com/app.apk", original))
        assertNull(AppUpdatePolicy.redirect(original, null, original))
    }

    @Test fun sameBuildAndOlderNumericReleasesDoNotPrompt() {
        assertTrue(AppUpdatePolicy.sameTag("v1.0.0-Beta-stable", "1.0.0-beta-stable"))
        assertFalse(AppUpdatePolicy.sameTag("v1.0.1-Beta", "1.0.0-Beta-stable"))
        assertTrue(AppUpdatePolicy.definitelyOlderTag("v1.0.0-Beta-stable", "1.0.1-Beta"))
        assertTrue(AppUpdatePolicy.definitelyOlderTag("v9.9.9", "10.0.0"))
        assertFalse(AppUpdatePolicy.definitelyOlderTag("v1.0.1-Beta", "1.0.1-RC"))
        assertFalse(AppUpdatePolicy.definitelyOlderTag("build-1028", "1.0.1-Beta"))
    }

    @Test fun releaseDigestMustBeExactSha256() {
        assertEquals("a".repeat(64), AppUpdatePolicy.sha256("sha256:" + "A".repeat(64)))
        assertNull(AppUpdatePolicy.sha256("sha256:" + "A".repeat(63)))
        assertNull(AppUpdatePolicy.sha256("sha512:" + "A".repeat(64)))
    }

    @Test fun candidateMustHaveHigherCodeAndExactSigningSet() {
        val pkg = "com.switchnest.android"
        assertTrue(AppUpdatePolicy.compatible(pkg, 1029, setOf("cert"), pkg, 1030, setOf("cert")))
        assertFalse(AppUpdatePolicy.compatible(pkg, 1029, setOf("cert"), pkg, 1029, setOf("cert")))
        assertFalse(AppUpdatePolicy.compatible(pkg, 1029, setOf("cert"), pkg, 1028, setOf("cert")))
        assertFalse(AppUpdatePolicy.compatible(pkg, 1029, setOf("cert"), "other", 1030, setOf("cert")))
        assertFalse(AppUpdatePolicy.compatible(pkg, 1029, setOf("cert"), pkg, 1030, setOf("other")))
        assertFalse(AppUpdatePolicy.compatible(pkg, 1029, setOf("cert"), pkg, 1030, setOf("cert", "other")))
        assertFalse(AppUpdatePolicy.compatible(pkg, 1029, emptySet(), pkg, 1030, emptySet()))
    }
}
