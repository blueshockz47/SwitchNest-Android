package com.switchnest.android
import java.net.*
import java.util.concurrent.atomic.AtomicInteger

class LocalHttpTest(private val address: InetAddress) : AutoCloseable {
    private val server = ServerSocket()
    val requests = AtomicInteger()
    @Volatile private var running = false
    fun start() {
        require(address.isSiteLocalAddress)
        try {
            server.bind(InetSocketAddress(address, 8080))
            running = true
            Thread {
                while (running) {
                    try {
                        server.accept().use { socket ->
                            socket.soTimeout = 1500
                            val input = socket.getInputStream()
                            val line = StringBuilder()
                            while (line.length < 1024) {
                                val b = input.read()
                                if (b < 0 || b == 10) break
                                line.append(b.toChar())
                            }
                            if (line.toString().startsWith("GET / ")) {
                                val body = "SwitchNest local connection successful. This test does not verify internet isolation."
                                val bytes = body.toByteArray(Charsets.UTF_8)
                                socket.getOutputStream().apply {
                                    write(("HTTP/1.1 200 OK\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII))
                                    write(bytes)
                                    flush()
                                }
                                requests.incrementAndGet()
                            }
                        }
                    } catch (_: Exception) { if (server.isClosed) break }
                }
            }.apply { isDaemon = true; start() }
        } catch (e: Exception) { close(); throw e }
    }
    override fun close() { running = false; runCatching { server.close() } }
}
