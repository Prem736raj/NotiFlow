package com.premraj.notiflow.wellbeing

import com.premraj.notiflow.wellbeing.reduction.*
import com.premraj.notiflow.wellbeing.shortvideo.*
import org.junit.Assert.*
import org.junit.Test

class ReductionEvidenceTest {
    private val pkg = ResourceDetector.YOUTUBE
    private val now = 1_000_000L
    private val active = ActiveVideoSurface(pkg, VideoMode.SHORT, now, sessionId = 7)
    private val session = VideoModeSession(7, pkg, "SHORT", now - 700_000, now)
    private fun event(at: Long, app: String = pkg, version: Int = 2, kind: String = "SHORT") =
        ShortVideoEvent(packageName = app, timestamp = at, kind = kind, detectorVersion = version)
    private fun count(events: List<ShortVideoEvent>, a: ActiveVideoSurface? = active,
        row: VideoModeSession? = session, fence: Long = 0, healthy: Boolean = true) =
        ReductionEvidence.doomCount(events, pkg, a, row, now, fence, healthy)

    @Test fun dailyCapsUseOnlyCorrectedPerAppShortImpressionsInsideDay() {
        assertEquals(2, ReductionEvidence.shortCount(listOf(event(10), event(now), event(9),
            event(now + 1), event(20, "other"), event(30, version = 1), event(40, kind = "LONG")), pkg, 10, now))
    }
    @Test fun longSingleClipDoesNotBreakConfirmedContinuousMode() {
        assertEquals(2, count(listOf(event(now - 300_000), event(now - 120_000))))
    }
    @Test fun windowIncludesBoundaryButExcludesFutureAndOldRecords() {
        assertEquals(2, count(listOf(event(now - 600_001), event(now - 600_000), event(now), event(now + 1))))
    }
    @Test fun activeSessionIdentityPreventsBridgingNormalModeOrProcessRestart() {
        val events = listOf(event(now - 100_000), event(now - 1000))
        assertEquals(0, count(events, row = session.copy(id = 8)))
        assertEquals(1, count(events, row = session.copy(startMs = now - 2000)))
        assertEquals(0, count(events, a = active.copy(mode = VideoMode.NORMAL)))
        assertEquals(0, count(events, row = null))
        assertEquals(0, count(events, a = active.copy(sessionId = null)))
    }
    @Test fun foregroundAndScreenOffFencesExcludeEarlierEventsEvenIfSamplerMissedTransition() {
        val events = listOf(event(now - 2000), event(now - 500))
        assertEquals(1, count(events, fence = now - 1000))
        assertEquals(0, count(events, fence = now + 1))
    }
    @Test fun unavailableStaleFutureOrWrongAppEvidenceNeverEnforces() {
        val events = listOf(event(now))
        assertEquals(0, count(events, healthy = false))
        assertEquals(0, count(events, a = active.copy(sampledAt = now - 2001)))
        assertEquals(0, count(events, a = active.copy(sampledAt = now + 1)))
        assertEquals(0, count(events, a = active.copy(pkg = "other")))
        assertEquals(0, count(events, row = session.copy(endMs = now - 2001)))
        assertEquals(0, count(events, row = session.copy(endMs = now + 1)))
        assertEquals(0, count(events, row = session.copy(mode = "NORMAL")))
    }
    @Test fun newerRunImpressionsCannotLeakPastCapturedSessionCheckpoint() {
        assertEquals(1, count(listOf(event(now - 1000), event(now)), row = session.copy(endMs = now - 500)))
    }
    @Test fun healthRequiresEnabledConnectedAndDurableStorage() {
        assertTrue(ReductionEvidence.healthy(true, true, null))
        assertFalse(ReductionEvidence.healthy(false, true, null))
        assertFalse(ReductionEvidence.healthy(true, false, null))
        assertFalse(ReductionEvidence.healthy(true, true, "failed"))
        assertFalse(ReductionEvidence.inShort("unsupported", active.copy(pkg = "unsupported"), now, true))
    }
    @Test fun rateLimitIncludesExactBoundaryAndSuppressesClockRollback() {
        assertTrue(ReductionEvidence.mayAlert(null, now))
        assertFalse(ReductionEvidence.mayAlert(now - 599_999, now))
        assertTrue(ReductionEvidence.mayAlert(now - 600_000, now))
        assertFalse(ReductionEvidence.mayAlert(now + 1, now))
    }
}
