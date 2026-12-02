package com.premraj.notiflow.wellbeing

import com.premraj.notiflow.wellbeing.protection.*
import org.junit.Assert.*
import org.junit.Test

class ProtectionProtocolTest {
    @Test fun hostParsingRejectsSuffixTricksAndSupportsIdnAndPorts() {
        assertEquals("adult.example", DomainPolicy.domain("https://user@good.adult.example:443/video")?.substringAfter("good."))
        assertEquals("xn--bcher-kva.example", DomainPolicy.domain("https://bücher.example/page"))
        assertEquals("example.com", DomainPolicy.domain("EXAMPLE.COM./path"))
        assertNull(DomainPolicy.domain("javascript:alert(1)")); assertNull(DomainPolicy.domain("Search or enter address"))
        assertTrue(DomainPolicy.blocked("m.adult.example", setOf("adult.example")))
        assertFalse(DomainPolicy.blocked("adult.example.evil.test", setOf("adult.example")))
        assertFalse(DomainPolicy.blocked("notadult.example", setOf("adult.example")))
    }
    @Test fun keywordsUseBoundariesAndDecodedSearchTerms() {
        assertTrue(DomainPolicy.keywordMatch("https://search.example/?q=%70orn", "", DomainPolicy.defaultKeywords))
        assertTrue(DomainPolicy.keywordMatch("https://search.example", "XXX videos", DomainPolicy.defaultKeywords))
        assertFalse(DomainPolicy.keywordMatch("https://example.com", "sussex and exposition", DomainPolicy.defaultKeywords))
        assertTrue(DomainPolicy.keywordMatch("https://example.com", "अश्लील वीडियो", DomainPolicy.defaultKeywords))
    }
    @Test fun safeSearchOnlyRewritesSearchHosts() {
        assertEquals("forcesafesearch.google.com", DomainPolicy.safeSearchHost("www.google.co.in"))
        assertEquals("strict.bing.com", DomainPolicy.safeSearchHost("edgeservices.bing.com"))
        assertNull(DomainPolicy.safeSearchHost("accounts.google.com"))
        assertNull(DomainPolicy.safeSearchHost("www.google.com.evil.test"))
    }
    @Test fun compactIndexSearchesFirstLastAndChildDomains() {
        val index = DomainIndex.load("# fixture\na.example\nb.example\nz.example\n".toByteArray())
        assertEquals(3, index.size); assertTrue(index.contains("a.example")); assertTrue(index.contains("z.example"))
        assertFalse(index.contains("aa.example")); assertTrue(index.blocked("sub.b.example"))
        assertThrows(IllegalArgumentException::class.java) { DomainIndex.load("b.example\na.example\n".toByteArray()) }
    }
    @Test fun dnsQueryAndNxdomainPreserveTransactionAndQuestion() {
        val query = DnsProtocol.query("blocked.example", 1, 0xABCD)
        val question = DnsProtocol.question(query)!!
        assertEquals("blocked.example", question.domain); assertEquals(0xABCD, question.id)
        val denied = DnsProtocol.error(query, 3)!!
        assertEquals(0xABCD, DnsProtocol.u16(denied, 0)); assertEquals(3, DnsProtocol.u16(denied, 2) and 15)
        assertEquals(0, DnsProtocol.u16(denied, 6)); assertEquals(1, DnsProtocol.u16(denied, 4))
    }
    @Test fun safeSearchAddressAnswersContainOnlyCorrectAddressFamily() {
        val ipv4 = byteArrayOf(1, 2, 3, 4); val ipv6 = ByteArray(16) { 1 }
        val q = DnsProtocol.query("www.google.com", 1, 55)
        val answer = DnsProtocol.addressAnswer(q, listOf(ipv4, ipv6))!!
        assertEquals(1, DnsProtocol.u16(answer, 6)); assertArrayEquals(ipv4, DnsProtocol.addresses(answer).single())
        val q6 = DnsProtocol.query("www.bing.com", 28, 66)
        assertArrayEquals(ipv6, DnsProtocol.addresses(DnsProtocol.addressAnswer(q6, listOf(ipv4, ipv6))!!).single())
        assertEquals(0, DnsProtocol.u16(DnsProtocol.addressAnswer(DnsProtocol.query("www.google.com", 65, 77), listOf(ipv4))!!, 6))
    }
    @Test fun malformedDnsAndIpPacketsCannotEscapeBounds() {
        for (length in 0..100) assertNull(DnsProtocol.question(ByteArray(length)))
        val compressed = DnsProtocol.query("blocked.example", 1, 3).apply { this[12] = 0xC0.toByte() }
        assertNull(DnsProtocol.question(compressed))
        for (length in 0..100) assertNull(IpDnsPacket.parse(ByteArray(length)))
        val dns = DnsProtocol.query("example.com", 1, 1)
        val reply = IpDnsPacket.response(UdpDnsPacket(byteArrayOf(10, 111, 0, 1), IpDnsPacket.dnsAddress, 54321, dns), DnsProtocol.error(dns, 3)!!)
        assertEquals(reply.size, DnsProtocol.u16(reply, 2)); assertEquals(54321, DnsProtocol.u16(reply, 22))
        var sum = 0; for (i in 0 until 20 step 2) sum += DnsProtocol.u16(reply, i)
        while (sum ushr 16 != 0) sum = (sum and 65535) + (sum ushr 16)
        assertEquals(65535, sum)
    }
    @Test fun pinHashUsesSaltAndConstantTimeVerification() {
        val salt = ByteArray(32) { 2 }; val pin = "739204".toCharArray()
        val hash = PinHash.create(pin, salt)
        assertTrue(PinHash.matches(pin, salt, hash)); assertFalse(PinHash.matches("739205".toCharArray(), salt, hash))
        assertFalse(hash.contentEquals(PinHash.create(pin, ByteArray(32) { 3 })))
    }
    @Test fun partnerPayloadHasOnlyApprovedFieldsAndRequiresHttps() {
        assertTrue(WebhookPolicy.valid("https://partner.example/hooks/secret"))
        assertFalse(WebhookPolicy.valid("http://partner.example/hooks")); assertFalse(WebhookPolicy.valid("https://user:pass@partner.example"))
        val payload = org.json.JSONObject(WebhookPolicy.payload())
        assertEquals(setOf("event"), payload.keys().asSequence().toSet())
        assertEquals("protection_disabled", payload.getString("event"))
        assertEquals("{\"event\":\"protection_disabled\"}", WebhookPolicy.payload())
    }
}
