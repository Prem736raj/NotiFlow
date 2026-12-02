package com.premraj.notiflow.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class LaterGroupTest {
    @Test fun dueBoundaryAndUnscheduledAreDistinct() {
        assertEquals(LaterGroup.DUE, laterGroup(999, 1000))
        assertEquals(LaterGroup.DUE, laterGroup(1000, 1000))
        assertEquals(LaterGroup.UPCOMING, laterGroup(1001, 1000))
        assertEquals(LaterGroup.UNSCHEDULED, laterGroup(null, 1000))
    }

    @Test fun anUpcomingReminderMovesIntoDueWhenClockAdvances() {
        assertEquals(LaterGroup.UPCOMING, laterGroup(1001, 1000))
        assertEquals(LaterGroup.DUE, laterGroup(1001, 1001))
    }
}
