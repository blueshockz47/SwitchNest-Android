package com.switchnest.android

import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPReply
import java.net.InetAddress
import java.io.Closeable
import java.io.IOException
import java.time.Duration

data class RemoteEntry(val name: String, val directory: Boolean, val size: Long)

class FtpSession : Closeable {
    private var client: FTPClient? = null

    @Synchronized fun connect(host: String, port: Int = 5000, user: String = "anonymous", password: String = "anonymous@") {
        close()
        val parts = host.split('.')
        require(parts.size == 4 && parts.all { it.isNotEmpty() && it.all { ch -> ch in '0'..'9' } && (it.toIntOrNull() ?: -1) in 0..255 })
        val address = InetAddress.getByAddress(parts.map { it.toInt().toByte() }.toByteArray())
        require(address.isSiteLocalAddress) { "Only private IPv4 endpoints are supported" }
        require(port in 1..65535)
        val ftp = FTPClient()
        try {
            ftp.connectTimeout = 3000
            ftp.defaultTimeout = 5000
            ftp.setDataTimeout(Duration.ofSeconds(10))
            ftp.setIpAddressFromPasvResponse(false)
            ftp.connect(address, port)
            ftp.soTimeout = 5000
            if (!FTPReply.isPositiveCompletion(ftp.replyCode)) throw IOException("FTP connection rejected")
            if (!ftp.login(user, password)) throw IOException("FTP login rejected")
            ftp.enterLocalPassiveMode()
            if (!ftp.setFileType(FTP.BINARY_FILE_TYPE)) throw IOException("Binary mode rejected")
            client = ftp
        } catch (e: Exception) {
            runCatching { ftp.disconnect() }
            throw e
        }
    }

    @Synchronized fun list(path: String = "/"): List<RemoteEntry> {
        require(path.startsWith("/") && path.none { it == '\r' || it == '\n' || it == '\u0000' })
        val ftp = client ?: throw IOException("FTP not connected")
        val files = ftp.listFiles(path)
        if (!FTPReply.isPositiveCompletion(ftp.replyCode)) throw IOException("Directory listing failed")
        return files.filter { it.name != "." && it.name != ".." && (it.isDirectory || it.isFile) }
            .map { RemoteEntry(it.name, it.isDirectory, it.size) }
            .sortedWith(compareByDescending<RemoteEntry> { it.directory }.thenBy { it.name.lowercase(java.util.Locale.ROOT) })
    }

    @Synchronized override fun close() {
        val ftp = client ?: return
        client = null
        runCatching { ftp.disconnect() }
    }
}
