package com.switchnest.android
import java.net.*
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class LocalHttpTest(private val address: InetAddress) : AutoCloseable {
    private val server = ServerSocket()
    val requests = AtomicInteger()
    val received = AtomicLong()
    val sent = AtomicLong()
    @Volatile var lastClient = "none"
        private set
    @Volatile var lastError = "none"
        private set
    @Volatile private var running = false
    private fun handle(socket: Socket) {
        socket.soTimeout = 2000
        val input = socket.getInputStream()
        val header = java.io.ByteArrayOutputStream()
        val deadline = System.nanoTime() + 5_000_000_000L
        var tail = 0
        while (header.size() < 16384 && System.nanoTime() < deadline) {
            val b = input.read()
            if (b < 0) return
            received.incrementAndGet()
            header.write(b)
            tail = (tail shl 8) or b
            if (tail == 0x0d0a0d0a) break
        }
        if (tail != 0x0d0a0d0a) return
        val line = header.toString("US-ASCII").substringBefore("\r\n")
        val ok = line.startsWith("GET / ")
        val body = if (ok) "<!doctype html><html><head><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>SwitchNest</title></head><body style=\"background:white;color:#167342;font-family:sans-serif;padding:24px\"><h1>Connection Successful</h1><p>SwitchNest local HTTP test passed.</p><p>Internet isolation is not verified by this test.</p></body></html>" else "Not found"
        val bytes = body.toByteArray(Charsets.UTF_8)
        val status = if (ok) "200 OK" else "404 Not Found"
        val response = "HTTP/1.1 $status\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII)
        socket.getOutputStream().apply { write(response); write(bytes); flush() }
        sent.addAndGet((response.size + bytes.size).toLong())
        if (ok) requests.incrementAndGet()
        socket.shutdownOutput()
        socket.soTimeout = 500
        runCatching { repeat(4096) { if (System.nanoTime() >= deadline || input.read() < 0) return@runCatching } }
    }
    fun start() {
        require(address.isSiteLocalAddress)
        try {
            server.bind(InetSocketAddress(address, 8080))
            running = true
            Thread {
                while (running) {
                    try {
                        server.accept().use { socket ->
                            lastClient = socket.inetAddress.hostAddress.orEmpty()
                            handle(socket)
                        }
                    } catch (e: Exception) { if (server.isClosed) break else lastError = e.javaClass.simpleName }
                }
            }.apply { isDaemon = true; start() }
        } catch (e: Exception) { close(); throw e }
    }
    override fun close() { running = false; runCatching { server.close() } }
}
