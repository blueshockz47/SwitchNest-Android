package com.switchnest.android
import org.junit.Test
import org.junit.Assert.*
class FoundationTest {
 @Test fun modulesAreUnique() { assertEquals(listOf("Offline Hotspot", "FTP Manager", "Homebrew Manager"), Foundation.modules) }
 @Test fun initialStateIsDisconnected() { assertEquals("Not connected", Foundation.connectionStatus) }
}
