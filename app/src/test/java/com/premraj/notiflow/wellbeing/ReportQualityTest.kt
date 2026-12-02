package com.premraj.notiflow.wellbeing

import com.premraj.notiflow.wellbeing.reports.*
import com.premraj.notiflow.wellbeing.shortvideo.ShortVideoEvent
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.*

class ReportQualityTest {
    private val zone=ZoneId.of("America/New_York")
    private fun report()=ReportEngine.build(ReportWindow.completed(ReportPeriod.DAILY,LocalDate.of(2026,10,26)),zone,
        emptyList(),emptyMap(),emptySet(),listOf(ReportVideo("a",50,50)),0,0,1,1,0)
    @Test fun mixedVersionsAreSeparatePerAppInEveryCompletedPeriod() {
        for (period in ReportPeriod.entries) {
            val w=ReportWindow.completed(period,LocalDate.of(2026,11,2))
            val a=w.start.atStartOfDay(zone).toInstant().toEpochMilli()
            val b=w.end.atStartOfDay(zone).toInstant().toEpochMilli()
            fun e(pkg:String,at:Long,version:Int,kind:String="SHORT")=ShortVideoEvent(packageName=pkg,timestamp=at,kind=kind,detectorVersion=version)
            val rows=listOf(e("a",a-1,2),e("a",a,1),e("a",a+1,2),e("a",a+2,3),e("b",b-1,2),e("b",b,2),e("a",a,1,"LONG"))
            assertEquals(listOf(ReportVideo("a",3,1,1),ReportVideo("b",1),ReportVideo("c",0)),
                ReportCountQuality.summarize(rows,a,b,listOf("a","b","c")))
        }
    }
    @Test fun currentPayloadRoundTripsQualityMetadata() {
        val r=report()
        assertEquals(r,ReportCodec.decode(ReportCodec.encode(r)))
        assertFalse(r.tips.last().contains("cap")) // legacy events cannot drive the short-cap tip
    }
    @Test fun unversionedSavedReportsStayReadableButQualityIsUnknown() {
        val json=JSONObject(ReportCodec.encode(report()))
        json.remove("formatVersion");json.remove("countVersion");json.remove("countQualityKnown")
        val decoded=ReportCodec.decode(json.toString())
        assertEquals(50,decoded.videos.single().count)
        assertFalse(decoded.countQualityKnown);assertEquals(1,decoded.formatVersion)
        assertEquals(decoded,ReportCodec.decode(ReportCodec.encode(decoded)))
    }
    @Test fun futureCountSemanticsAreNotClaimedAsCurrent() {
        val json=JSONObject(ReportCodec.encode(report())).put("countVersion",99)
        assertFalse(ReportCodec.decode(json.toString()).countQualityKnown)
    }
    @Test(expected=IllegalArgumentException::class) fun unsupportedPayloadFailsClearly() {
        ReportCodec.decode(JSONObject(ReportCodec.encode(report())).put("formatVersion",99).toString())
    }
    @Test(expected=IllegalArgumentException::class) fun inconsistentBreakdownIsRejected() { ReportVideo("a",1,2) }
    @Test fun savedReportsWithoutCoverageVersionDoNotRetainUnverifiedScoreOrComparison() {
        val old = JSONObject(ReportCodec.encode(report().copy(score = 80, changePercent = -20.0)))
        old.remove("coverageVersion")
        val decoded = ReportCodec.decode(old.toString())
        assertNull(decoded.score)
        assertNull(decoded.changePercent)
        assertEquals(decoded, ReportCodec.decode(ReportCodec.encode(decoded)))
    }
    @Test fun unknownFutureCoverageVersionCannotEnableScores() {
        val json = JSONObject(ReportCodec.encode(report().copy(score = 80, changePercent = -20.0)))
            .put("coverageVersion", 99)
        val decoded = ReportCodec.decode(json.toString())
        assertFalse(decoded.coverageKnown); assertNull(decoded.score); assertNull(decoded.changePercent)
    }
}
