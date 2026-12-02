package com.premraj.notiflow.wellbeing.domain

import java.time.Instant
import java.time.ZoneId

/** Next strict clock-hour or zone-transition boundary, including non-hour DST. */
object LocalHourBoundary {
    fun after(at: Long, zone: ZoneId): Long {
        val local = Instant.ofEpochMilli(at).atZone(zone)
        val nextLocal = local.toLocalDateTime().withMinute(0).withSecond(0).withNano(0).plusHours(1)
        // A repeated upcoming hour has two instants. Choose the first still ahead.
        val hour = zone.rules.getValidOffsets(nextLocal).map { nextLocal.toInstant(it).toEpochMilli() }
            .filter { it > at }.minOrNull() ?: nextLocal.atZone(zone).toInstant().toEpochMilli()
        val transition = zone.rules.nextTransition(Instant.ofEpochMilli(at))?.instant?.toEpochMilli() ?: Long.MAX_VALUE
        return minOf(hour, transition).also { check(it > at) { "Local hour boundary did not advance" } }
    }
}
