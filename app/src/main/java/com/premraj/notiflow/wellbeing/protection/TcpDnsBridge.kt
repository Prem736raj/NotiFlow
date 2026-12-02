package com.premraj.notiflow.wellbeing.protection

import java.io.ByteArrayOutputStream
import java.security.SecureRandom

data class TcpDnsSegment(val source: ByteArray, val destination: ByteArray, val port: Int,
    val sequence: Long, val acknowledgement: Long, val flags: Int, val window: Int, val payload: ByteArray)
object TcpDnsPacket {
    fun u32(a: ByteArray, p: Int): Long = (DnsProtocol.u16(a, p).toLong() shl 16) or DnsProtocol.u16(a, p + 2).toLong()
    private fun put32(a: ByteArray, p: Int, value: Long) { DnsProtocol.put16(a, p, (value ushr 16).toInt()); DnsProtocol.put16(a, p + 2, value.toInt()) }
    fun parse(a: ByteArray): TcpDnsSegment? = runCatching {
        if (a.size < 40 || a[0].toInt() ushr 4 and 15 != 4 || a[9].toInt() != 6) return null
        val ip = (a[0].toInt() and 15) * 4; val total = DnsProtocol.u16(a, 2)
        if (ip < 20 || total > a.size || total < ip + 20 || DnsProtocol.u16(a, 6) and 0x3FFF != 0) return null
        val header = (a[ip + 12].toInt() ushr 4 and 15) * 4
        if (header < 20 || ip + header > total || DnsProtocol.u16(a, ip + 2) != 53 || !a.copyOfRange(16, 20).contentEquals(IpDnsPacket.dnsAddress)) return null
        TcpDnsSegment(a.copyOfRange(12, 16), a.copyOfRange(16, 20), DnsProtocol.u16(a, ip), u32(a, ip + 4), u32(a, ip + 8), a[ip + 13].toInt() and 255,
            DnsProtocol.u16(a, ip + 14), a.copyOfRange(ip + header, total))
    }.getOrNull()
    fun response(s: TcpDnsSegment, sequence: Long, ack: Long, flags: Int, payload: ByteArray = byteArrayOf()): ByteArray = ByteArray(40 + payload.size).apply {
        this[0] = 0x45; DnsProtocol.put16(this, 2, size); this[8] = 64; this[9] = 6
        s.destination.copyInto(this, 12); s.source.copyInto(this, 16)
        DnsProtocol.put16(this, 20, 53); DnsProtocol.put16(this, 22, s.port); put32(this, 24, sequence); put32(this, 28, ack)
        this[32] = 0x50; this[33] = flags.toByte(); DnsProtocol.put16(this, 34, 32768); payload.copyInto(this, 40)
        DnsProtocol.put16(this, 10, checksum(copyOfRange(0, 20)))
        val pseudo = ByteArray(12 + size - 20)
        copyInto(pseudo, 0, 12, 20); pseudo[9] = 6; DnsProtocol.put16(pseudo, 10, size - 20); copyInto(pseudo, 12, 20)
        DnsProtocol.put16(this, 36, checksum(pseudo))
    }
    private fun checksum(bytes: ByteArray): Int {
        var sum = 0L
        for (i in bytes.indices step 2) sum += ((bytes[i].toInt() and 255) shl 8) + (if (i + 1 < bytes.size) bytes[i + 1].toInt() and 255 else 0)
        while (sum ushr 16 != 0L) sum = (sum and 65535) + (sum ushr 16)
        return sum.toInt().inv() and 65535
    }
}
/** Bounded local TCP endpoint for DNS fallback. It forwards DNS messages, never general TCP. */
class TcpDnsBridge(private val resolve: suspend (ByteArray) -> ByteArray?) {
    private data class Sent(val start: Long, val end: Long, val packet: ByteArray, var at: Long, var retries: Int = 0)
    private class Flow(val peer: TcpDnsSegment, var next: Long, var clientNext: Long, var last: Long) {
        var acked = next; var window = peer.window; var input = byteArrayOf(); var output = byteArrayOf()
        var peerFin = false; var finSent = false; val sent = mutableListOf<Sent>()
    }
    private val flows = linkedMapOf<String, Flow>()
    private fun key(s: TcpDnsSegment) = s.source.joinToString(".") { (it.toInt() and 255).toString() } + ":" + s.port
    private fun plus(value: Long, n: Int) = (value + n) and 0xFFFF_FFFFL
    private fun distance(a: Long, b: Long) = (a - b) and 0xFFFF_FFFFL
    suspend fun accept(s: TcpDnsSegment, now: Long): List<ByteArray> {
        val key = key(s)
        if (s.flags and 4 != 0) { flows.remove(key); return emptyList() }
        val output = mutableListOf<ByteArray>()
        if (s.flags and 2 != 0) {
            val existing = flows[key]
            if (existing != null && existing.clientNext == plus(s.sequence, 1)) return existing.sent.map { it.packet }
            if (flows.size >= 16) flows.remove(flows.keys.first())
            val initial = SecureRandom().nextInt().toLong() and 0xFFFF_FFFFL
            val flow = Flow(s, plus(initial, 1), plus(s.sequence, 1), now)
            val syn = TcpDnsPacket.response(s, initial, flow.clientNext, 0x12)
            flow.acked = initial; flow.sent += Sent(initial, flow.next, syn, now); flows[key] = flow
            return listOf(syn)
        }
        val f = flows[key] ?: return listOf(TcpDnsPacket.response(s, s.acknowledgement, plus(s.sequence, s.payload.size), 0x14))
        f.last = now; f.window = s.window.coerceAtMost(32768)
        if (s.flags and 16 != 0 && distance(s.acknowledgement, f.acked) <= distance(f.next, f.acked)) {
            val oldAck = f.acked
            f.sent.removeAll { distance(it.end, oldAck) <= distance(s.acknowledgement, oldAck) }
            f.acked = s.acknowledgement
            if (f.finSent && f.sent.isEmpty()) { flows.remove(key); return emptyList() }
        }
        if (s.payload.isNotEmpty()) {
            if (s.sequence != f.clientNext || f.input.size + s.payload.size > 65537 || f.output.size > 131074) {
                return listOf(TcpDnsPacket.response(s, f.next, f.clientNext, 0x10))
            }
            f.clientNext = plus(f.clientNext, s.payload.size); f.input += s.payload
            output += TcpDnsPacket.response(s, f.next, f.clientNext, 0x10)
            while (f.input.size >= 2) {
                val length = DnsProtocol.u16(f.input, 0)
                if (length < 12) { flows.remove(key); return output + TcpDnsPacket.response(s, f.next, f.clientNext, 0x14) }
                if (f.input.size < length + 2) break
                val query = f.input.copyOfRange(2, length + 2); f.input = f.input.copyOfRange(length + 2, f.input.size)
                val answer = resolve(query) ?: continue
                if (answer.size > 65535 || f.output.size + answer.size + 2 > 131074) { flows.remove(key); return output }
                val frame = ByteArray(answer.size + 2); DnsProtocol.put16(frame, 0, answer.size); answer.copyInto(frame, 2); f.output += frame
            }
        }
        if (s.flags and 1 != 0 && plus(s.sequence, s.payload.size) == f.clientNext) {
            f.clientNext = plus(f.clientNext, 1); f.peerFin = true
            output += TcpDnsPacket.response(s, f.next, f.clientNext, 0x10)
        }
        var space = (f.window - distance(f.next, f.acked)).toInt().coerceAtLeast(0)
        while (f.output.isNotEmpty() && space > 0) {
            val n = minOf(space, 1200, f.output.size); val data = f.output.copyOf(n); f.output = f.output.copyOfRange(n, f.output.size)
            val packet = TcpDnsPacket.response(s, f.next, f.clientNext, 0x18, data)
            val next = plus(f.next, n); f.sent += Sent(f.next, next, packet, now); f.next = next; output += packet; space -= n
        }
        if (f.peerFin && f.output.isEmpty() && !f.finSent) {
            val packet = TcpDnsPacket.response(s, f.next, f.clientNext, 0x11)
            val next = plus(f.next, 1); f.sent += Sent(f.next, next, packet, now); f.next = next; f.finSent = true; output += packet
        }
        return output
    }
    fun retries(now: Long): List<ByteArray> {
        val output = mutableListOf<ByteArray>()
        flows.entries.removeAll { (_, f) ->
            if (now - f.last > 30_000 || f.sent.any { it.retries >= 5 }) true
            else { f.sent.filter { now - it.at >= 2000 }.forEach { it.at = now; it.retries++; output += it.packet }; false }
        }
        return output
    }
}
