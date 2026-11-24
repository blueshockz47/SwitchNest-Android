package com.switchnest.android
import org.junit.Test
import org.junit.Assert.*
class FoundationTest {
 @Test fun modulesAreUnique() { assertEquals(6, Foundation.modules.toSet().size) }
 @Test fun initialStateIsDisconnected() { assertEquals("Not connected", Foundation.connectionStatus) }
}
