package com.premraj.notiflow.wellbeing

import com.premraj.notiflow.wellbeing.protection.*
import java.io.*
import java.net.Socket
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.HttpsURLConnection
import java.net.URL
import java.security.cert.Certificate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ProtectionRecoveryTest {
    private fun udp(query: ByteArray, answerSize: Int): ByteArray = IpDnsPacket.response(
        UdpDnsPacket(byteArrayOf(10, 111, 0, 1), IpDnsPacket.dnsAddress, 49000, query),
        DnsProtocol.error(query, 0)!!.copyOf(answerSize))
    private fun withEdns(size: Int): ByteArray = query.let { original ->
        original.copyOf(original.size + 11).apply {
            DnsProtocol.put16(this, 10, 1)
            DnsProtocol.put16(this, original.size + 1, 41)
            DnsProtocol.put16(this, original.size + 3, size)
        }
    }
    @Test fun oversizedDnsReplyIsTruncatedInsteadOfBreakingTheTunnel() {
        val packet = udp(query, 65535)
        assertTrue(packet.size <= 540)
        val dns = packet.copyOfRange(28, packet.size)
        assertEquals(42, DnsProtocol.u16(dns, 0))
        assertTrue(DnsProtocol.u16(dns, 2) and 0x0200 != 0)
        assertEquals(0, DnsProtocol.u16(dns, 6)); assertEquals(0, DnsProtocol.u16(dns, 10))
    }
    @Test fun validEdnsAllowsLargerRepliesButIsCappedToAvoidFragmentation() {
        assertEquals(1028, udp(withEdns(4096), 1000).size)
        val bounded = udp(withEdns(65535), 2000)
        assertTrue(bounded.size <= 1260)
        assertTrue(DnsProtocol.u16(bounded, 30) and 0x0200 != 0)
        assertTrue(DnsProtocol.u16(udp(withEdns(512), 600), 30) and 0x0200 != 0)
    }
    @Test fun malformedEdnsFallsBackToClassicUdpLimit() {
        val malformed = withEdns(4096).dropLast(1).toByteArray()
        val bounded = udp(malformed, 1000)
        assertTrue(bounded.size <= 540)
        assertTrue(DnsProtocol.u16(bounded, 30) and 0x0200 != 0)
    }
    private class FakeEndpoint(private val status: Int, private val fails: Boolean = false) : HttpsURLConnection(URL("https://partner.example/fixture")) {
        val body = ByteArrayOutputStream()
        var disconnected = false
        override fun connect() = Unit
        override fun disconnect() { disconnected = true }
        override fun usingProxy() = false
        override fun getCipherSuite() = "fixture"
        override fun getLocalCertificates(): Array<Certificate>? = null
        override fun getServerCertificates(): Array<Certificate> = emptyArray()
        override fun getOutputStream(): OutputStream = if (fails) throw IOException() else body
        override fun getResponseCode() = status
    }
    @Test fun partnerTransportSendsOnlyEventWithoutIdentifiersAndNeverFollowsRedirects() {
        val endpoint = FakeEndpoint(302)
        assertEquals(302, PartnerTransport.post("https://partner.example/fixture") { endpoint })
        assertEquals("{\"event\":\"protection_disabled\"}", endpoint.body.toString("UTF-8"))
        assertEquals("POST", endpoint.requestMethod)
        assertEquals("application/json", endpoint.getRequestProperty("Content-Type"))
        assertNull(endpoint.getRequestProperty("Idempotency-Key"))
        assertFalse(endpoint.instanceFollowRedirects); assertFalse(endpoint.useCaches)
        assertEquals(8000, endpoint.connectTimeout); assertEquals(8000, endpoint.readTimeout)
        assertTrue(endpoint.disconnected)
    }
    @Test fun partnerTransportClosesEvenOnOutputFailure() {
        val endpoint = FakeEndpoint(200, fails = true)
        assertThrows(IOException::class.java) { PartnerTransport.post("https://partner.example/fixture") { endpoint } }
        assertTrue(endpoint.disconnected)
    }
    @Test fun keywordScanIncludesLaterBoundedTitlesAndEncodedHindi() {
        assertTrue(DomainPolicy.keywordMatch("https://example.com", "a".repeat(301) + " porn", DomainPolicy.defaultKeywords))
        assertTrue(DomainPolicy.keywordMatch("https://example.com/?q=%E0%A4%85%E0%A4%B6%E0%A5%8D%E0%A4%B2%E0%A5%80%E0%A4%B2", "", DomainPolicy.defaultKeywords))
        assertFalse(DomainPolicy.keywordMatch("https://example.com", "Essex sextant", DomainPolicy.defaultKeywords))
    }
    private val query get() = DnsProtocol.query("example.com", 1, 42)
    private fun channel(reply: ByteArray): Socket = object : Socket() {
        val input = ByteArrayInputStream(ByteArrayOutputStream().apply {
            DataOutputStream(this).apply { writeShort(reply.size); write(reply) }
        }.toByteArray())
        val output = ByteArrayOutputStream()
        override fun getInputStream(): InputStream = input
        override fun getOutputStream(): OutputStream = output
    }
    @Test fun staleConnectionReconnectsOnceAndPreservesResponse() = runBlocking {
        var calls = 0
        val reply = DnsProtocol.addressAnswer(query, listOf(byteArrayOf(1, 2, 3, 4)))!!
        val resolver = TlsDnsResolver({ true }) {
            if (calls++ == 0) throw EOFException() else channel(reply)
        }
        try { assertArrayEquals(reply, resolver.exchange(query)); assertEquals(2, calls) }
        finally { resolver.close() }
    }
    @Test fun connectionFailureIsBoundedToTwoAttempts() {
        var calls = 0
        val resolver = TlsDnsResolver({ true }) { calls++; throw IOException() }
        assertThrows(IOException::class.java) { runBlocking { resolver.exchange(query) } }
        assertEquals(2, calls)
    }
    @Test fun certificateFailureNeverRetriesOrFallsBack() {
        var calls = 0
        val resolver = TlsDnsResolver({ true }) { calls++; throw SSLHandshakeException("fixture") }
        assertThrows(SSLHandshakeException::class.java) { runBlocking { resolver.exchange(query) } }
        assertEquals(1, calls)
    }
    @Test fun sameIdWithDifferentQuestionIsRejected() {
        val bad = DnsProtocol.error(DnsProtocol.query("other.example", 1, 42), 3)!!
        val resolver = TlsDnsResolver({ true }) { channel(bad) }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { resolver.exchange(query) } }
        assertFalse(DnsProtocol.matchesResponse(query, bad))
    }
    @Test fun responseMustMatchTypeAndBeAReply() {
        assertFalse(DnsProtocol.matchesResponse(query, query))
        assertFalse(DnsProtocol.matchesResponse(query, DnsProtocol.error(DnsProtocol.query("example.com", 28, 42), 3)!!))
        assertTrue(DnsProtocol.matchesResponse(query, DnsProtocol.error(query, 3)!!))
        assertFalse(DnsProtocol.matchesResponse(query, byteArrayOf()))
    }
    @Test fun largeTlsResponseHasNoUdpSizedLimit() = runBlocking {
        val reply = DnsProtocol.error(query, 3)!!.copyOf(60_000)
        val resolver = TlsDnsResolver({ true }) { channel(reply) }
        try { assertEquals(60_000, resolver.exchange(query).size) } finally { resolver.close() }
    }
    @Test fun everyProfileReadsItsOwnAddressIncludingCustomTabs() {
        assertEquals(7, BrowserProfiles.all.size)
        for (profile in BrowserProfiles.all) for (pkg in profile.packages) for (id in profile.urls) {
            val snapshot = BrowserInspection.inspect(pkg, listOf(BrowserField("$pkg:id/$id", "https://example.com/path")))!!
            assertEquals("https://example.com/path", snapshot.url)
        }
    }
    @Test fun editingAnyProfileAddressSuppressesStaleTitlesAndUrls() {
        for (profile in BrowserProfiles.all) {
            val pkg = profile.packages.first(); val id = profile.urls.first()
            assertNull(BrowserInspection.inspect(pkg, listOf(
                BrowserField("$pkg:id/$id", "new search", editable = true, focused = true),
                BrowserField("$pkg:id/page_title", "porn"))))
        }
    }
    @Test fun unknownInAppWebviewsAreOutsideInspectionScope() {
        assertNull(BrowserInspection.inspect("com.example.chat", listOf(BrowserField("", "porn", title = true))))
    }
    @Test fun foreignResourceIdsAndEmptyDuplicateAddressesDoNotOverrideEvidence() {
        val fields = listOf(BrowserField("com.other:id/url_bar", "https://private.example"),
            BrowserField("com.android.chrome:id/url_bar", "https://example.com"),
            BrowserField("com.android.chrome:id/url_bar", ""))
        assertEquals("https://example.com", BrowserInspection.inspect("com.android.chrome", fields)!!.url)
    }
    @Test fun profilesAndAccessibilityXmlHaveIdenticalPackageScope() {
        val xml = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/res/xml/browser_protection_service.xml")).documentElement
        assertEquals(BrowserProfiles.packages, xml.getAttribute("android:packageNames").split(',').toSet())
        assertEquals("false", xml.getAttribute("android:canPerformGestures"))
    }
    @Test fun retryPolicyExpiresAt24HoursRejectsFutureTimesAndCapsAttempts() {
        assertTrue(WebhookPolicy.eligible(1000, 1000, 0))
        assertTrue(WebhookPolicy.eligible(1000, 86_400_999, 4))
        assertFalse(WebhookPolicy.eligible(1000, 86_401_000, 0))
        assertFalse(WebhookPolicy.eligible(1000, 999, 0))
        assertFalse(WebhookPolicy.eligible(1000, 1000, 5))
        assertFalse(WebhookPolicy.eligible(0, 1000, 0))
        assertTrue(WebhookPolicy.retryable(408)); assertTrue(WebhookPolicy.retryable(429))
        assertTrue(WebhookPolicy.retryable(503)); assertFalse(WebhookPolicy.retryable(302))
        assertFalse(WebhookPolicy.retryable(401)); assertFalse(WebhookPolicy.retryable(200))
    }
    @Test fun cachedAndDownloadedListsShareStrictByteBounds() {
        assertArrayEquals(byteArrayOf(1, 2), DomainLists.readBounded(ByteArrayInputStream(byteArrayOf(1, 2))))
        val oversized = object : InputStream() {
            var remaining = DomainIndex.MAX_BYTES + 1
            override fun read() = error("Bulk read expected")
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (remaining == 0) return -1
                val count = minOf(length, remaining); remaining -= count; return count
            }
        }
        assertThrows(IllegalArgumentException::class.java) { DomainLists.readBounded(oversized) }
    }
}
