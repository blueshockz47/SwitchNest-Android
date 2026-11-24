package com.switchnest.android
import org.junit.Test
import org.junit.Assert.*
class LocalDnsTest {
    private val query = byteArrayOf(1,2,1,0,0,1,0,0,0,0,0,0,1,97,0,0,1,0,1)
    private val ip = byteArrayOf(192.toByte(),168.toByte(),1,1)
    @Test fun localAnswer() {
        val result = LocalDns.reply(query, ip)!!
        assertEquals(1, result[7].toInt())
        assertArrayEquals(ip, result.takeLast(4).toByteArray())
        assertEquals(0, result[3].toInt())
    }
    @Test fun ipv6NoAnswer() {
        val q = query.clone().apply { this[16] = 28 }
        assertEquals(0, LocalDns.reply(q, ip)!![7].toInt())
    }
    @Test fun malformedRejected() {
        assertNull(LocalDns.reply(query.copyOf(14), ip))
        assertNull(LocalDns.reply(query.clone().apply { this[12] = 192.toByte() }, ip))
    }
}
