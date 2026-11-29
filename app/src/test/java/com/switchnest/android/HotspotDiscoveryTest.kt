package com.switchnest.android
import org.junit.Assert.*
import org.junit.Test
class HotspotDiscoveryTest {
    private fun ip(last: Int) = byteArrayOf(192.toByte(),168.toByte(),43,last.toByte())
    @Test fun slash24ExcludesHostAndReservedAddresses() {
        val hosts = HotspotDiscovery.hosts(ip(1),24)
        assertEquals(253,hosts.size)
        assertArrayEquals(ip(2),hosts.first())
        assertArrayEquals(ip(254),hosts.last())
    }
    @Test fun slash29StaysWithinSubnet() {
        val hosts = HotspotDiscovery.hosts(ip(10),29)
        assertEquals(listOf(9,11,12,13,14),hosts.map { it[3].toInt() and 255 })
    }
    @Test(expected = IllegalArgumentException::class)
    fun rejectsOversizedSubnet() { HotspotDiscovery.hosts(ip(1),16) }
}
