package com.premraj.notiflow.wellbeing

import com.premraj.notiflow.wellbeing.shortvideo.*
import org.junit.Assert.*
import org.junit.Test

class VideoModeClockTest {
    @Test fun eachConfirmedSampleProducesAnIdempotentCumulativeCheckpoint() {
        val clock = VideoModeClock()
        assertNull(clock.sample("yt", VideoMode.SHORT, 0, 10_000))
        val first = clock.sample("yt", VideoMode.SHORT, 500, 10_500)!!
        val next = clock.sample("yt", VideoMode.SHORT, 1000, 11_000)!!
        assertEquals(first.sequence, next.sequence)
        assertEquals(10_000L, next.startMs)
        assertEquals(11_000L, next.endMs)
    }
    @Test fun modeAppLockAndMissingRootsNeverBridgeUnobservedTime() {
        val clock = VideoModeClock()
        clock.sample("yt", VideoMode.SHORT, 0, 10_000)
        val short = clock.sample("yt", VideoMode.SHORT, 500, 10_500)!!
        assertNull(clock.sample("yt", VideoMode.NORMAL, 1000, 11_000))
        val normal = clock.sample("yt", VideoMode.NORMAL, 1500, 11_500)!!
        assertNotEquals(short.sequence, normal.sequence)
        assertNull(clock.sample("ig", VideoMode.NORMAL, 2000, 12_000))
        clock.close()
        assertNull(clock.sample("ig", VideoMode.NORMAL, 2500, 12_500))
        assertEquals(12_500L, clock.sample("ig", VideoMode.NORMAL, 3000, 13_000)!!.startMs)
    }
    @Test fun adAndUnknownSamplesStopTimeAtLastConfirmedCheckpoint() {
        for (mode in listOf(VideoMode.AD, VideoMode.UNKNOWN)) {
            val clock = VideoModeClock()
            clock.sample("yt", VideoMode.SHORT, 0, 10_000)
            assertEquals(10_500L, clock.sample("yt", VideoMode.SHORT, 500, 10_500)!!.endMs)
            assertNull(clock.sample("yt", mode, 1000, 11_000))
            assertNull(clock.sample("yt", VideoMode.SHORT, 1500, 11_500))
        }
    }
    @Test fun callbackStallsAndWallClockChangesStartNewSegments() {
        val clock = VideoModeClock()
        clock.sample("yt", VideoMode.SHORT, 0, 10_000)
        assertNull(clock.sample("yt", VideoMode.SHORT, 3000, 13_000))
        assertEquals(13_000L, clock.sample("yt", VideoMode.SHORT, 3500, 13_500)!!.startMs)
        assertNull(clock.sample("yt", VideoMode.SHORT, 4000, 100_000))
        assertEquals(100_000L, clock.sample("yt", VideoMode.SHORT, 4500, 100_500)!!.startMs)
        assertNull(clock.sample("yt", VideoMode.SHORT, 5000, 9000))
    }
    @Test fun processRestartHasNoBackfill() {
        val before = VideoModeClock()
        before.sample("yt", VideoMode.SHORT, 0, 10_000)
        assertEquals(10_500L, before.sample("yt", VideoMode.SHORT, 500, 10_500)!!.endMs)
        val after = VideoModeClock()
        assertNull(after.sample("yt", VideoMode.SHORT, 20_000, 30_000))
        assertEquals(30_000L, after.sample("yt", VideoMode.SHORT, 20_500, 30_500)!!.startMs)
    }
}
