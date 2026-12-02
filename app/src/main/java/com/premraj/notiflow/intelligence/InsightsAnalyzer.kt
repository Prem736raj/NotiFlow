package com.premraj.notiflow.intelligence

import com.premraj.notiflow.data.InsightsTimeRange
import com.premraj.notiflow.data.NotificationInsights
import com.premraj.notiflow.data.NotificationItem
import com.premraj.notiflow.data.NotificationCategory
import java.util.Calendar

object InsightsAnalyzer {
    fun computeInsights(
        notifications: List<NotificationItem>,
        timeRange: InsightsTimeRange,
        nowMillis: Long = System.currentTimeMillis()
    ): NotificationInsights {
        val startMillis = startOfRange(timeRange, nowMillis)
        val accumulator = Accumulator(timeRange)
        notifications.asSequence().filter { it.postedAt in startMillis..nowMillis }.forEach {
            accumulator.add(it.postedAt, it.appName, it.category)
        }
        return accumulator.result()
    }

    class Accumulator(private val timeRange: InsightsTimeRange) {
        private val calendar = Calendar.getInstance()
        private val hourly = (0..23).associateWithTo(linkedMapOf()) { 0 }
        private val apps = linkedMapOf<String, Int>()
        private val categories = linkedMapOf<NotificationCategory, Int>()
        private var total = 0

        fun add(postedAt: Long, appName: String, category: NotificationCategory) {
            calendar.timeInMillis = postedAt
            val hour = calendar.get(Calendar.HOUR_OF_DAY)
            hourly[hour] = hourly.getValue(hour) + 1
            apps[appName] = apps.getOrDefault(appName, 0) + 1
            categories[category] = categories.getOrDefault(category, 0) + 1
            total++
        }

        fun result(): NotificationInsights {
            val peak = if (total == 0) null else hourly.entries.maxByOrNull { it.value }
            return NotificationInsights(
                totalCount = total,
                hourlyDistribution = hourly.toMap(),
                appDistributions = apps.entries.sortedWith(
                    compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key.lowercase() }
                ).map { it.key to it.value },
                categoryDistributions = categories.toMap(),
                peakHour = peak?.key,
                peakHourCount = peak?.value ?: 0,
                timeRange = timeRange
            )
        }
    }

    fun startOfRange(
        timeRange: InsightsTimeRange,
        nowMillis: Long
    ): Long {
        return Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)

            when (timeRange) {
                InsightsTimeRange.TODAY -> Unit
                InsightsTimeRange.LAST_7_DAYS -> add(Calendar.DAY_OF_YEAR, -6)
                InsightsTimeRange.LAST_30_DAYS -> add(Calendar.DAY_OF_YEAR, -29)
            }
        }.timeInMillis
    }
}
