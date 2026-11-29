package com.switchnest.android

import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.*
import java.util.concurrent.atomic.AtomicInteger

class DnsService(private val address: Inet4Address, private val port: Int = 53) : AutoCloseable {
    private val udp = DatagramSocket(null)
    private val tcp = ServerSocket()
    val requests = AtomicInteger()
    @Volatile private var running = false
    @Volatile private var client: Socket? = null
    @Synchronized fun start() {
        check(!running)
        require(address.isSiteLocalAddress)
        try {
            udp.bind(InetSocketAddress(address, port))
            tcp.bind(InetSocketAddress(address, port))
            running = true
            Thread { udpLoop() }.apply { isDaemon = true; start() }
            Thread { tcpLoop() }.apply { isDaemon = true; start() }
        } catch (e: Exception) { close(); throw e }
    }
    private fun local(peer: InetAddress): Boolean = peer is Inet4Address && peer.isSiteLocalAddress &&
        NetworkInterface.getByInetAddress(address)?.interfaceAddresses?.any {
            val prefix = it.networkPrefixLength.toInt()
            it.address == address && prefix in 1..32 && (0 until prefix).all { bit ->
                val mask = 1 shl (7 - bit % 8)
                (peer.address[bit / 8].toInt() and mask) == (address.address[bit / 8].toInt() and mask)
            }
        } == true
    private fun udpLoop() {
        while (running) {
            try {
                val packet = DatagramPacket(ByteArray(513), 513)
                udp.receive(packet)
                if (!local(packet.address)) continue
                val response = LocalDns.reply(packet.data.copyOf(packet.length), address.address) ?: continue
                udp.send(DatagramPacket(response, response.size, packet.socketAddress))
                requests.incrementAndGet()
            } catch (_: Exception) { if (running) close() }
        }
    }
    private fun tcpLoop() {
        while (running) {
            val socket = try { tcp.accept() } catch (_: Exception) { close(); return }
            client = socket
            try {
                socket.use {
                    if (!running || !local(it.inetAddress)) return@use
                    it.soTimeout = 1500
                    val input = DataInputStream(it.getInputStream())
                    val length = input.readUnsignedShort()
                    if (length !in 17..512) return@use
                    val query = ByteArray(length)
                    input.readFully(query)
                    val response = LocalDns.reply(query, address.address) ?: return@use
                    DataOutputStream(it.getOutputStream()).apply { writeShort(response.size); write(response); flush() }
                    requests.incrementAndGet()
                }
            } catch (_: Exception) { } finally { client = null }
        }
    }
    fun isRunning() = running
    @Synchronized override fun close() {
        running = false
        runCatching { udp.close() }
        runCatching { tcp.close() }
        runCatching { client?.close() }
    }
}
