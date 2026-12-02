package com.premraj.notiflow.wellbeing.protection

import java.io.ByteArrayOutputStream
import java.net.InetAddress

data class DnsQuestion(val id: Int, val domain: String, val type: Int, val questionEnd: Int)
/** Bounded parser; malformed packets are dropped, never logged with their content. */
object DnsProtocol {
    fun matchesResponse(query: ByteArray, response: ByteArray): Boolean {
        val expected = question(query) ?: return false
        if (response.size < 12 || u16(response, 2) and 0x8000 == 0) return false
        val copy = response.copyOf()
        put16(copy, 2, u16(copy, 2) and 0x7FFF)
        val actual = question(copy) ?: return false
        return expected.id == actual.id && expected.domain == actual.domain && expected.type == actual.type
    }
    fun u16(a: ByteArray, at: Int) = (a[at].toInt() and 255 shl 8) or (a[at + 1].toInt() and 255)
    fun put16(a: ByteArray, at: Int, value: Int) { a[at] = (value ushr 8).toByte(); a[at + 1] = value.toByte() }
    fun question(a: ByteArray): DnsQuestion? = runCatching {
        if (a.size !in 17..65535 || u16(a, 4) != 1 || u16(a, 2) and 0xF800 != 0) return null
        var at = 12; val labels = mutableListOf<String>()
        while (true) {
            if (at >= a.size) return null
            val length = a[at++].toInt() and 255
            if (length == 0) break
            if (length > 63 || at + length > a.size) return null // Compressed queries are not accepted.
            labels += String(a, at, length, Charsets.US_ASCII); at += length
            if (labels.size > 127) return null
        }
        if (at + 4 > a.size || u16(a, at + 2) != 1) return null
        DnsQuestion(u16(a, 0), DomainPolicy.ascii(labels.joinToString(".")) ?: return null, u16(a, at), at + 4)
    }.getOrNull()
    fun query(domain: String, type: Int, id: Int): ByteArray {
        val out = ByteArrayOutputStream(); val header = ByteArray(12)
        put16(header, 0, id); put16(header, 2, 0x0100); put16(header, 4, 1); out.write(header)
        domain.split('.').forEach { out.write(it.length); out.write(it.toByteArray(Charsets.US_ASCII)) }
        out.write(0); out.write(type ushr 8); out.write(type); out.write(0); out.write(1)
        return out.toByteArray()
    }
    fun error(query: ByteArray, rcode: Int): ByteArray? {
        val q = question(query) ?: return null
        return query.copyOf(q.questionEnd).apply {
            put16(this, 2, 0x8080 or (u16(query, 2) and 0x0100) or rcode)
            put16(this, 6, 0); put16(this, 8, 0); put16(this, 10, 0)
        }
    }
    /** UDP is bounded by client negotiation; oversized TLS answers retry through our TCP bridge. */
    fun udpResponse(query: ByteArray, response: ByteArray): ByteArray {
        val q = question(query) ?: return response
        val opt = q.questionEnd
        // Recognize the ordinary single root OPT record. Unrecognized/malformed additions
        // use the conservative classic limit; no arbitrary RR pointer traversal is needed.
        val limit = if (u16(query, 6) == 0 && u16(query, 8) == 0 && u16(query, 10) == 1 &&
            opt + 11 <= query.size && query[opt] == 0.toByte() && u16(query, opt + 1) == 41 &&
            opt + 11 + u16(query, opt + 9) == query.size) u16(query, opt + 3).coerceIn(512, 1232) else 512
        if (response.size <= limit) return response
        return requireNotNull(error(query, u16(response, 2) and 15)).apply {
            put16(this, 2, u16(response, 2) or 0x0200) // TC=1; no partial records or extra counts.
        }
    }
    fun addresses(response: ByteArray): List<ByteArray> = runCatching {
        if (response.size < 12 || u16(response, 2) and 15 != 0) return emptyList()
        fun skipName(begin: Int): Int {
            var p = begin; var labels = 0
            while (true) {
                require(p < response.size && labels++ < 128)
                val n = response[p++].toInt() and 255
                if (n == 0) return p
                if (n and 0xC0 == 0xC0) { require(p < response.size); return p + 1 }
                require(n <= 63 && p + n <= response.size); p += n
            }
            @Suppress("UNREACHABLE_CODE") return p
        }
        var p = 12
        repeat(u16(response, 4).coerceAtMost(32)) { p = skipName(p); require(p + 4 <= response.size); p += 4 }
        val found = mutableListOf<ByteArray>()
        repeat(u16(response, 6).coerceAtMost(128)) {
            p = skipName(p); require(p + 10 <= response.size)
            val type = u16(response, p); val cls = u16(response, p + 2); val size = u16(response, p + 8); p += 10
            require(p + size <= response.size)
            if (cls == 1 && (type == 1 && size == 4 || type == 28 && size == 16)) found += response.copyOfRange(p, p + size)
            p += size
        }; found
    }.getOrDefault(emptyList())
    fun addressAnswer(query: ByteArray, addresses: List<ByteArray>): ByteArray? {
        val q = question(query) ?: return null
        val values = addresses.filter { q.type == 1 && it.size == 4 || q.type == 28 && it.size == 16 }
        val header = query.copyOf(q.questionEnd)
        put16(header, 2, 0x8180); put16(header, 6, values.size); put16(header, 8, 0); put16(header, 10, 0)
        val out = ByteArrayOutputStream(); out.write(header)
        values.forEach { address ->
            out.write(byteArrayOf(0xC0.toByte(), 12, 0, q.type.toByte(), 0, 1, 0, 0, 0, 60, 0, address.size.toByte())); out.write(address)
        }; return out.toByteArray()
    }
}
data class UdpDnsPacket(val source: ByteArray, val destination: ByteArray, val port: Int, val payload: ByteArray)
object IpDnsPacket {
    val dnsAddress: ByteArray = byteArrayOf(10, 111, 0, 2)
    fun parse(a: ByteArray): UdpDnsPacket? = runCatching {
        if (a.size < 28 || a[0].toInt() ushr 4 and 15 != 4 || a[9].toInt() != 17) return null
        val ihl = (a[0].toInt() and 15) * 4
        val total = DnsProtocol.u16(a, 2)
        if (ihl < 20 || total > a.size || total < ihl + 8 || DnsProtocol.u16(a, 6) and 0x3FFF != 0) return null
        val dest = a.copyOfRange(16, 20)
        if (!dest.contentEquals(dnsAddress) || DnsProtocol.u16(a, ihl + 2) != 53) return null
        val udp = DnsProtocol.u16(a, ihl + 4)
        if (udp < 8 || ihl + udp > total) return null
        UdpDnsPacket(a.copyOfRange(12, 16), dest, DnsProtocol.u16(a, ihl), a.copyOfRange(ihl + 8, ihl + udp))
    }.getOrNull()
    fun response(packet: UdpDnsPacket, answer: ByteArray): ByteArray {
        val dns = DnsProtocol.udpResponse(packet.payload, answer)
        require(dns.size <= 65507)
        return ByteArray(28 + dns.size).apply {
            this[0] = 0x45; DnsProtocol.put16(this, 2, size); this[8] = 64; this[9] = 17
            packet.destination.copyInto(this, 12); packet.source.copyInto(this, 16)
            DnsProtocol.put16(this, 20, 53); DnsProtocol.put16(this, 22, packet.port); DnsProtocol.put16(this, 24, dns.size + 8)
            dns.copyInto(this, 28)
            var sum = 0
            for (i in 0 until 20 step 2) sum += DnsProtocol.u16(this, i)
            while (sum ushr 16 != 0) sum = (sum and 65535) + (sum ushr 16)
            DnsProtocol.put16(this, 10, sum.inv() and 65535) // UDP checksum zero is valid for IPv4.
        }
    }
}
