package com.premraj.notiflow.wellbeing

import com.premraj.notiflow.wellbeing.protection.*
import java.net.Socket
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class TlsDnsSocketTest {
    @Test fun protectionReceivesACreatedSocketBeforeAnyConnectionOrQuery() {
        var protected: Socket? = null
        var boundAtProtection = false
        var connectedAtProtection = true
        val resolver = TlsDnsResolver(protectSocket = { socket ->
            protected = socket; boundAtProtection = socket.isBound
            connectedAtProtection = socket.isConnected
            false // No network request is allowed in this regression.
        })
        try {
            assertThrows(IllegalStateException::class.java) {
                runBlocking { resolver.exchange(DnsProtocol.query("example.com", 1, 1)) }
            }
            assertNotNull(protected)
            assertTrue("VpnService.protect needs a valid socket descriptor before connect", boundAtProtection)
            assertFalse("No upstream connection precedes protection", connectedAtProtection)
            assertTrue("Rejected sockets are closed", protected!!.isClosed)
        } finally { resolver.close() }
    }
}
