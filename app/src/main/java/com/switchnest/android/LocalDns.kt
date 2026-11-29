package com.switchnest.android

object LocalDns {
    // Single uncompressed IN question; no recursion or upstream traffic.
    fun reply(query: ByteArray, ipv4: ByteArray): ByteArray? {
        if (query.size !in 17..512 || ipv4.size != 4) return null
        fun u(i: Int) = query[i].toInt() and 255
        if ((u(2) and 0xF8) != 0 || u(4) != 0 || u(5) != 1) return null
        var p = 12
        while (p < query.size) {
            val n = u(p++)
            if (n == 0) break
            if (n > 63 || p + n >= query.size || p + n > 255 + 12) return null
            p += n
        }
        if (p + 4 > query.size || u(p - 1) != 0) return null
        val answer = u(p) == 0 && u(p + 1) == 1 && u(p + 2) == 0 && u(p + 3) == 1
        val out = query.copyOf(p + 4)
        out[2] = (0x84 or (u(2) and 1)).toByte()
        out[3] = 0
        for (i in 6..11) out[i] = 0
        if (!answer) return out
        out[7] = 1
        return out + byteArrayOf(0xC0.toByte(), 12, 0, 1, 0, 1, 0, 0, 0, 30, 0, 4) + ipv4
    }
}
