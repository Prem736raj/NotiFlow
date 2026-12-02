package com.premraj.notiflow.wellbeing.protection

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Cloudflare DNS over authenticated TLS only. No query/answer logging or plaintext fallback. */
class TlsDnsResolver(
    private val protectSocket: (Socket) -> Boolean,
    private val openChannel: (() -> Socket)? = null // Controlled stream fixture in tests only.
) {
    private val mutex = Mutex()
    @Volatile private var socket: Socket? = null
    private fun connect(): Socket {
        openChannel?.let { return it() }
        val base = Socket()
        try {
            // Socket() has no OS descriptor yet on Android. Bind before protect(),
            // while still unconnected, so the VPN exemption is applied to a real FD.
            base.bind(InetSocketAddress(0))
            check(protectSocket(base))
            base.connect(InetSocketAddress("1.1.1.1", 853), 5000); base.soTimeout = 5000
            return ((SSLSocketFactory.getDefault() as SSLSocketFactory)
                .createSocket(base, "cloudflare-dns.com", 853, true) as SSLSocket).apply {
                sslParameters = sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
                startHandshake()
            }
        } catch (error: Exception) { base.close(); throw error }
    }
    suspend fun exchange(query: ByteArray): ByteArray = mutex.withLock {
        require(DnsProtocol.question(query) != null)
        for (attempt in 0..1) {
            currentCoroutineContext().ensureActive()
            try {
                val channel = socket?.takeIf { !it.isClosed } ?: connect().also { socket = it }
                val output = DataOutputStream(channel.outputStream)
                output.writeShort(query.size); output.write(query); output.flush()
                val input = DataInputStream(channel.inputStream)
                val length = input.readUnsignedShort(); require(length in 12..65535)
                return@withLock ByteArray(length).also {
                    input.readFully(it)
                    require(DnsProtocol.matchesResponse(query, it))
                }
            } catch (error: Exception) {
                close()
                // DNS is idempotent. Retry one stale/changed-network connection, never a TLS validation failure.
                if (error !is IOException || error is SSLException || attempt == 1) throw error
            }
        }
        error("Unreachable")
    }
    fun close() { val old = socket; socket = null; runCatching { old?.close() } }
}
