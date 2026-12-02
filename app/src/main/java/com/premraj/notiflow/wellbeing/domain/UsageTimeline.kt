package com.premraj.notiflow.wellbeing.domain

import java.time.Instant
import java.time.ZoneId

enum class AppCategory { SOCIAL, VIDEO, GAMES, PRODUCTIVE, EDUCATION, OTHER }
enum class UsageKind { RESUME, PAUSE, SCREEN_OFF, SHUTDOWN }
data class UsageSignal(val time: Long, val packageName: String, val kind: UsageKind)
data class UsageSlice(val packageName: String, val start: Long, val end: Long)

object UsageTimeline {
    fun reconstruct(events: List<UsageSignal>, start: Long, end: Long): List<UsageSlice> {
        if (end <= start) return emptyList()
        val result = mutableListOf<UsageSlice>()
        var active: String? = null
        var since = start
        fun close(at: Long) {
            val from = maxOf(start, since)
            val until = minOf(end, at)
            active?.let { if (until > from) result += UsageSlice(it, from, until) }
        }
        events.sortedBy { it.time }.filter { it.time <= end }.forEach { event ->
            when (event.kind) {
                UsageKind.RESUME -> if (active != event.packageName) {
                    close(event.time)
                    active = event.packageName
                    since = event.time
                }
                UsageKind.PAUSE -> if (active == event.packageName) {
                    close(event.time)
                    active = null
                }
                UsageKind.SCREEN_OFF, UsageKind.SHUTDOWN -> {
                    close(event.time)
                    active = null
                }
            }
        }
        close(end)
        return result
    }

    fun hourly(slices: List<UsageSlice>, zone: ZoneId): List<Long> {
        val buckets = LongArray(24)
        slices.forEach { slice ->
            var cursor = slice.start
            while (cursor < slice.end) {
                val local = Instant.ofEpochMilli(cursor).atZone(zone)
                val boundary = LocalHourBoundary.after(cursor, zone)
                val stop = minOf(boundary, slice.end)
                buckets[local.hour] += stop - cursor
                cursor = stop
            }
        }
        return buckets.toList()
    }
}
