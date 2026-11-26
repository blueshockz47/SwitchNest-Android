package com.switchnest.android
import org.junit.Test
import org.junit.Assert.*
class TransferIntegrityTest {
    @Test fun exactSize() { assertTrue(TransferIntegrity.matches(1024,1024)) }
    @Test fun truncated() { assertFalse(TransferIntegrity.matches(1024,1023)) }
    @Test fun expanded() { assertFalse(TransferIntegrity.matches(1024,1025)) }
    @Test fun unknown() { assertTrue(TransferIntegrity.matches(-1,1024)) }
    @Test fun invalid() { assertFalse(TransferIntegrity.matches(-2,1024)); assertFalse(TransferIntegrity.matches(-1,-1)) }
    @Test fun empty() { assertTrue(TransferIntegrity.matches(0,0)) }
}
