package com.switchnest.android

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class HomebrewTransactionTest {
    private val hash = "a".repeat(64)
    private val a = InstalledFile("/switch/a.nro",10,hash)
    private val b = InstalledFile("/switch/b.nro",20,hash)
    private val config = InstalledFile("/switch/settings.ini",5,hash)
    private fun receipt(vararg files: InstalledFile) = InstallReceipt("owner/repo","v1","app.zip","192.168.49.2:1337",0,files.toList())

    @Test fun matchingMultiNroUpdate() {
        assertTrue(HomebrewUpdate.eligible(receipt(a,b,config),listOf(b.copy(size=21),config,a.copy(sha256="b".repeat(64)))))
    }
    @Test fun changedConfigurationRejected() {
        assertFalse(HomebrewUpdate.eligible(receipt(a,config),listOf(a,config.copy(size=6))))
    }
    @Test fun changedLayoutRejected() {
        assertFalse(HomebrewUpdate.eligible(receipt(a,b),listOf(a)))
        assertFalse(HomebrewUpdate.eligible(receipt(a),listOf(a,b)))
        assertFalse(HomebrewUpdate.eligible(receipt(a),listOf(a.copy(path="/switch/A.nro"))))
    }
    @Test fun invalidBackupRecordsRejected() {
        assertFalse(HomebrewBackup.eligible(listOf(a.copy(sha256=""))))
        assertFalse(HomebrewBackup.eligible(listOf(a.copy(path="/switch/../a.nro"))))
        assertFalse(HomebrewBackup.eligible(listOf(a,a.copy(path="/switch/A.nro"))))
        assertFalse(HomebrewBackup.eligible(listOf(a.copy(size=-1))))
        assertFalse(HomebrewBackup.eligible(listOf(a.copy(size=1024L*1024*1024),b)))
    }
    @Test fun uninstallProtectsNonNroFiles() {
        assertEquals(listOf(a,b),HomebrewUninstall.candidates(receipt(a,config,b)))
        assertTrue(HomebrewUninstall.candidates(receipt(config)).isEmpty())
        assertTrue(HomebrewUninstall.candidates(receipt(a.copy(sha256=""))).isEmpty())
    }
    @Test fun removedRecordsCannotBeUpdatedOrRemoved() {
        val removed = receipt(a).copy(removed=true)
        assertFalse(HomebrewUpdate.eligible(removed,listOf(a)))
        assertTrue(HomebrewUninstall.candidates(removed).isEmpty())
    }
    @Test fun backupHashKnownVector() {
        val file = File.createTempFile("switchnest-test",".bin")
        try {
            file.writeText("abc")
            assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",HomebrewBackup.hash(file))
        } finally { file.delete() }
    }
}
