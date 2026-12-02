package com.premraj.notiflow.wellbeing

import com.premraj.notiflow.wellbeing.protection.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class TcpDnsBridgeTest {
    private fun segment(seq: Long, ack: Long = 0, flags: Int = 16, bytes: ByteArray = byteArrayOf(), window: Int = 32000) =
        TcpDnsSegment(byteArrayOf(10, 111, 0, 1), IpDnsPacket.dnsAddress, 49000, seq, ack, flags, window, bytes)
    private fun frame(bytes: ByteArray) = ByteArray(bytes.size + 2).also { DnsProtocol.put16(it, 0, bytes.size); bytes.copyInto(it, 2) }
    @Test fun handshakeSplitQueryDuplicateAndDnsReplyAreSequencedOnce() = runBlocking {
        var calls = 0
        val bridge = TcpDnsBridge { calls++; DnsProtocol.error(it, 3) }
        val syn = bridge.accept(segment(100, flags = 2), 0).single()
        assertEquals(0x12, syn[33].toInt() and 255)
        assertEquals(101L, TcpDnsPacket.u32(syn, 28))
        val serverNext = (TcpDnsPacket.u32(syn, 24) + 1) and 0xFFFF_FFFFL
        bridge.accept(segment(101, serverNext), 1)
        val query = frame(DnsProtocol.query("blocked.example", 1, 44))
        val first = query.copyOfRange(0, 5)
        assertEquals(1, bridge.accept(segment(101, serverNext, bytes = first), 2).size)
        assertEquals(0, calls)
        bridge.accept(segment(101, serverNext, bytes = first), 3)
        assertEquals(0, calls)
        val answers = bridge.accept(segment(106, serverNext, bytes = query.copyOfRange(5, query.size)), 4)
        assertEquals(1, calls)
        val data = answers.first { it[33].toInt() and 8 != 0 }.copyOfRange(40, answers.first { it[33].toInt() and 8 != 0 }.size)
        assertEquals(data.size - 2, DnsProtocol.u16(data, 0))
        val dns = data.copyOfRange(2, data.size)
        assertEquals(44, DnsProtocol.u16(dns, 0)); assertEquals(3, DnsProtocol.u16(dns, 2) and 15)
        bridge.accept(segment(106, serverNext, bytes = query.copyOfRange(5, query.size)), 5)
        assertEquals(1, calls)
    }
    @Test fun lostSynAckRetriesThenExpiresWithoutUnboundedState() = runBlocking {
        val bridge = TcpDnsBridge { null }
        val syn = bridge.accept(segment(100, flags = 2), 0).single()
        assertTrue(bridge.retries(1999).isEmpty())
        assertArrayEquals(syn, bridge.retries(2000).single())
        assertTrue(bridge.retries(31_000).isEmpty())
    }
    @Test fun largeReplyRespectsAdvertisedWindowAndContinuesOnAck() = runBlocking {
        val bridge = TcpDnsBridge { ByteArray(5000) { 42 } }
        val syn = bridge.accept(segment(1, flags = 2), 0).single()
        val next = (TcpDnsPacket.u32(syn, 24) + 1) and 0xFFFF_FFFFL
        bridge.accept(segment(2, next), 1)
        val query = frame(DnsProtocol.query("example.com", 1, 1))
        val first = bridge.accept(segment(2, next, bytes = query, window = 100), 2)
        assertEquals(100, first.filter { it[33].toInt() and 8 != 0 }.sumOf { it.size - 40 })
        val following = bridge.accept(segment(2 + query.size.toLong(), (next + 100) and 0xFFFF_FFFFL, window = 10000), 3)
        assertEquals(4902, following.sumOf { it.size - 40 })
        assertTrue(following.all { it.size <= 1240 })
    }
    @Test fun malformedAndOutOfOrderDataCannotCreateQueries() = runBlocking {
        var calls = 0; val bridge = TcpDnsBridge { calls++; null }
        val syn = bridge.accept(segment(2, flags = 2), 0).single()
        val next = (TcpDnsPacket.u32(syn, 24) + 1) and 0xFFFF_FFFFL
        bridge.accept(segment(999, next, bytes = frame(DnsProtocol.query("example.com", 1, 1))), 1)
        assertEquals(0, calls)
        val reset = bridge.accept(segment(3, next, bytes = byteArrayOf(0, 1, 0)), 2).last()
        assertTrue(reset[33].toInt() and 4 != 0)
        for (n in 0..100) assertNull(TcpDnsPacket.parse(ByteArray(n)))
    }
}
