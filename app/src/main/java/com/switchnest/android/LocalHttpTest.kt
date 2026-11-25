package com.switchnest.android
import java.net.*
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class LocalHttpTest(private val address: InetAddress, val port: Int = 8080) : AutoCloseable {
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
        val host = header.toString("US-ASCII").split("\r\n").firstOrNull { it.substringBefore(":").equals("Host", true) }?.substringAfter(":")?.trim()?.lowercase()?.removeSuffix(":80")?.removeSuffix(":8080").orEmpty()
        val method = line.substringBefore(" ")
        val compatible = host in setOf("ctest.cdn.nintendo.net", "ctest.p01.ctest.srv.nintendo.net", "ctest-dl-lp1.cdn.nintendo.net", "ctest-ul-lp1.cdn.nintendo.net", "api.p01.lp1.ctest.srv.nintendo.net", "api-ipv6.p01.lp1.ctest.srv.nintendo.net", "conntest.nintendowifi.net") && method in setOf("GET", "HEAD", "POST")
        val browser = line.startsWith("GET / ") && host == address.hostAddress
        val ok = compatible || browser
        val body = if (compatible) { if (host == "conntest.nintendowifi.net") "<html><head><title>HTML Page</title></head><body>This is test.html page</body></html>" else "ok" } else if (browser) "<!doctype html><html><head><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>SwitchNest</title></head><body style=\"background:white;color:#167342;font-family:sans-serif;padding:24px\"><h1>Connection Successful</h1><p>SwitchNest local HTTP test passed.</p><p>Internet isolation is not verified by this test.</p></body></html>" else "Not found"
        val bytes = body.toByteArray(Charsets.UTF_8)
        val status = if (ok) "200 OK" else "404 Not Found"
        val response = "HTTP/1.1 $status\r\nContent-Type: ${if (compatible && host != "conntest.nintendowifi.net") "text/plain" else "text/html; charset=utf-8"}\r\n${if (compatible) "X-Organization: Nintendo\r\n" else ""}Content-Length: ${bytes.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII)
        socket.getOutputStream().apply { write(response); if (method != "HEAD") write(bytes); flush() }
        sent.addAndGet((response.size + bytes.size).toLong())
        if (ok) requests.incrementAndGet()
        socket.shutdownOutput()
        socket.soTimeout = 500
        runCatching { repeat(4096) { if (System.nanoTime() >= deadline || input.read() < 0) return@runCatching } }
    }
    fun isRunning() = running && !server.isClosed
    fun start() {
        require(address.isSiteLocalAddress)
        try {
            server.bind(InetSocketAddress(address, port))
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
