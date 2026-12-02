package com.premraj.notiflow.intelligence

import com.premraj.notiflow.data.NotificationCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.TimeZone

class SearchInterpreterTest {
    @Test
    fun understandsPaymentAmountWithoutLeavingNoiseText() {
        val intent = SearchInterpreter.interpret("find the payment around 2000 rupees")
        assertEquals(NotificationCategory.PAYMENT, intent.category)
        assertEquals(2000.0, intent.amount ?: 0.0, 0.001)
        assertTrue(intent.freeText.isBlank())
    }

    @Test
    fun keepsSourceNameWhileExtractingDeliveryAndDateWindow() {
        val intent = SearchInterpreter.interpret("Amazon delivery notifications from last week")
        assertEquals(NotificationCategory.DELIVERY, intent.category)
        assertEquals("amazon", intent.freeText)
        assertNotNull(intent.from)
    }

    @Test
    fun yesterdayUsesLocalCalendarBoundariesAcrossDaylightSavingChanges() {
        val previousZone = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
            val cases = listOf(
                Triple("2026-03-09T16:00:00Z", "2026-03-08T05:00:00Z", "2026-03-09T04:00:00Z"),
                Triple("2026-11-02T17:00:00Z", "2026-11-01T04:00:00Z", "2026-11-02T05:00:00Z")
            )
            cases.forEach { (now, expectedFrom, expectedUntil) ->
                val intent = SearchInterpreter.interpret("yesterday", Instant.parse(now).toEpochMilli())
                assertEquals(Instant.parse(expectedFrom).toEpochMilli(), intent.from)
                assertEquals(Instant.parse(expectedUntil).toEpochMilli(), intent.until)
            }
        } finally {
            TimeZone.setDefault(previousZone)
        }
    }
}
