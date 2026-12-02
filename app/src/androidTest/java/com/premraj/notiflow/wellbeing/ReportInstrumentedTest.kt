package com.premraj.notiflow.wellbeing

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.premraj.notiflow.wellbeing.data.*
import com.premraj.notiflow.wellbeing.domain.UsageSlice
import com.premraj.notiflow.wellbeing.reports.*
import com.premraj.notiflow.wellbeing.extras.WellbeingLocales
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.time.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReportInstrumentedTest {
    private fun sample(): ReportData {
        val date = LocalDate.of(2026, 10, 23); val zone = ZoneId.of("Asia/Kolkata")
        val a = date.atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        return ReportEngine.build(ReportWindow(ReportPeriod.DAILY, date, date.plusDays(1)), zone,
            listOf(UsageSlice("com.synthetic.reader", a, a + 3_600_000), UsageSlice("com.synthetic.social", a + 3_600_000, a + 5_400_000)),
            mapOf("com.synthetic.reader" to "Reader", "com.synthetic.social" to "Social"), setOf("com.synthetic.reader"),
            listOf(ReportVideo("com.synthetic.youtube", 32, 5, 1), ReportVideo("com.synthetic.instagram", 12),
                ReportVideo("com.synthetic.facebook", 0)), 10, 8, 1, 1, 7_200_000, blockedAttempts = 3)
    }
    @Test fun pdfAndImageExportsAreReadableAndFileProviderCanGrantAccess() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val r = sample()
        val pdf = ReportExport.create(context, r, true)
        val png = ReportExport.create(context, r, false)
        try {
            assertTrue(pdf.length() > 1000)
            ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { renderer ->
                    assertTrue(renderer.pageCount >= 1)
                    renderer.openPage(0).use { page -> assertEquals(1200, page.width); assertEquals(2000, page.height) }
                }
            }
            val bitmap = BitmapFactory.decodeFile(png.path)
            assertNotNull(bitmap); assertEquals(1200, bitmap.width); assertTrue(bitmap.height >= 2000); bitmap.recycle()
            if (androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("reportPreview") == "true")
                png.copyTo(java.io.File(context.filesDir, "synthetic-report-preview.png"), overwrite = true)
            assertEquals("content", androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", pdf).scheme)
        } finally { pdf.delete(); png.delete() }
    }
    @Test fun savedReportExportsBothLanguagesWithoutCuttingLongContentOrUnknownComparison() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val hi = WellbeingLocales.context(context, "hi")
        val en = WellbeingLocales.context(context, "en")
        val report = ReportCodec.decode(ReportCodec.encode(sample())).copy(changePercent = null,
            apps = (1..5).map { ReportApp("synthetic.app$it", "पढ़ने और सीखने वाला लंबा नाम $it ".repeat(4), 3_600_000, false) })
        assertTrue(ReportPresentation.total(hi, report).contains("कुल स्क्रीन टाइम"))
        assertTrue(ReportPresentation.total(en, report).contains("Total screen time"))
        assertEquals(3, ReportPresentation.tips(hi, report).size)
        assertTrue(ReportPresentation.tips(hi, report).first().contains("दैनिक सीमा"))
        assertTrue(ReportPresentation.change(hi, report.copy(changePercent = null)).contains("पर्याप्त"))
        for ((language, local) in listOf("hindi" to hi, "english" to en)) {
            val localizedReport = if (language == "english") report.copy(apps = (1..5).map {
                ReportApp("synthetic.app$it", "A long reading and learning application name $it ".repeat(4), 3_600_000, false)
            }) else report
            val pdf = ReportExport.create(local, localizedReport, true)
            val png = ReportExport.create(local, localizedReport, false)
            try {
                ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                    PdfRenderer(fd).use { renderer ->
                        assertTrue("Long translated report must paginate", renderer.pageCount > 1)
                        renderer.openPage(renderer.pageCount - 1).use { page ->
                            val last = android.graphics.Bitmap.createBitmap(page.width, page.height, android.graphics.Bitmap.Config.ARGB_8888)
                            try {
                                page.render(last, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                assertTrue("Final PDF page contains the remaining report", (60 until 1100 step 10).any { x ->
                                    (60 until 1800 step 10).any { y -> last.getPixel(x, y) != android.graphics.Color.WHITE }
                                })
                            } finally { last.recycle() }
                        }
                    }
                }
                val image = BitmapFactory.decodeFile(png.path)
                try { assertTrue("Image expands past the old clipping boundary", image.height > 2000) } finally { image.recycle() }
                if (androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("reportPreview") == "true") {
                    png.copyTo(java.io.File(context.filesDir, "synthetic-$language-report.png"), overwrite = true)
                    pdf.copyTo(java.io.File(context.filesDir, "synthetic-$language-report.pdf"), overwrite = true)
                }
            } finally { pdf.delete(); png.delete() }
        }
    }
    @Test fun storedReportsRoundTripAndClearWithWellbeingHistory() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, WellbeingDatabase::class.java).build()
        try {
            val r = sample()
            db.reports().save(StoredReport("sample", r.generatedAt, ReportCodec.encode(r)))
            assertEquals(r, ReportCodec.decode(db.reports().history().first().single().payload))
            db.dao().clear()
            assertTrue(db.reports().history().first().isEmpty())
        } finally { db.close() }
    }
    @Test fun repositoryGeneratesAndPersistsTheSelectedCompletedPeriod() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, WellbeingDatabase::class.java).build()
        try {
            val today = LocalDate.of(2026, 10, 24)
            val day = today.minusDays(1)
            val zone = ZoneId.systemDefault()
            val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
            val end = today.atStartOfDay(zone).toInstant().toEpochMilli()
            db.dao().replaceDay(DailyStats(day.toString(), start, end, 60_000), listOf(UsageSession("synthetic.reader", start, start + 60_000)))
            db.dao().record(DeviceEvent(start + 500, "PICKUP"))
            db.blocks().record(day.toString(), "DNS")
            db.blocks().record(day.toString(), "BROWSER")
            db.blocks().record(today.toString(), "DNS") // Excluded from yesterday's report.
            val repo = ReportRepository(context, db, WellbeingSettings(context))
            val result = repo.generate(ReportPeriod.DAILY, today)
            assertEquals(day, result.window.start)
            assertEquals(60_000L, result.totalMs)
            assertEquals(1, result.pickups)
            assertEquals(1, result.observedDays)
            assertEquals(2L, result.blockedAttempts)
            assertEquals(result, ReportCodec.decode(db.reports().history().first().single().payload))
        } finally { db.close() }
    }
    @Test fun mixedEventVersionsAndRefreshedZeroDaysPersistForEveryPeriod() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, WellbeingDatabase::class.java).build()
        try {
            val today = LocalDate.of(2026, 11, 2)
            val zone = ZoneId.systemDefault()
            val repo = ReportRepository(context, db, WellbeingSettings(context))
            for (period in ReportPeriod.entries) {
                db.dao().clear(); db.shortVideoDao().clear()
                val w = ReportWindow.completed(period, today)
                val a = w.start.atStartOfDay(zone).toInstant().toEpochMilli()
                val b = w.end.atStartOfDay(zone).toInstant().toEpochMilli()
                db.dao().putStats(DailyStats(w.start.toString(), a, w.start.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), 0))
                for ((at,version) in listOf(a-1 to 2,a to 1,a+1 to 2,a+2 to 3,b to 2))
                    db.shortVideoDao().event(com.premraj.notiflow.wellbeing.shortvideo.ShortVideoEvent(
                        packageName="synthetic.video",timestamp=at,kind="SHORT",detectorVersion=version))
                val r=repo.generate(period,today)
                assertEquals(ReportVideo("synthetic.video",3,1,1),r.videos.first { it.pkg=="synthetic.video" })
                assertEquals(1,r.observedDays);assertEquals(0L,r.totalMs)
                assertTrue(r.countQualityKnown)
                assertEquals(r,repo.load(ReportRepository.key(w,zone)))
                assertNull(repo.load("missing"))
                assertEquals(r,ReportCodec.decode(db.reports().get(ReportRepository.key(w,zone))!!.payload))
                assertTrue(ReportPresentation.quality(WellbeingLocales.context(context,"en"),r).contains("legacy"))
                assertTrue(ReportPresentation.quality(WellbeingLocales.context(context,"hi"),r).contains("पुराने"))
            }
        } finally { db.close() }
    }

    @Test fun partialRecordsSuppressScoresAndComparisonsAndLegacyReportsExplainWhy() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, WellbeingDatabase::class.java).build()
        try {
            val today = LocalDate.of(2026, 11, 2); val zone = ZoneId.systemDefault()
            fun epoch(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()
            val day = today.minusDays(1); val previous = day.minusDays(1)
            fun put(d: LocalDate, end: Long) = DailyStats(d.toString(), epoch(d), end, 60_000)
            db.dao().replaceDay(put(day, epoch(day) + 3_600_000),
                listOf(UsageSession("synthetic.reader", epoch(day), epoch(day) + 60_000)))
            db.dao().replaceDay(put(previous, epoch(day)),
                listOf(UsageSession("synthetic.reader", epoch(previous), epoch(previous) + 60_000)))
            val repo = ReportRepository(context, db, WellbeingSettings(context))
            val partial = repo.generate(ReportPeriod.DAILY, today)
            assertEquals(0, partial.observedDays); assertNull(partial.score); assertNull(partial.changePercent)
            db.dao().putStats(put(day, epoch(today)))
            val full = repo.generate(ReportPeriod.DAILY, today)
            assertEquals(1, full.observedDays); assertNotNull(full.score); assertEquals(0.0, full.changePercent!!, 0.001)
            db.dao().putStats(put(previous, epoch(previous) + 3_600_000))
            val previousPartial = repo.generate(ReportPeriod.DAILY, today)
            assertNotNull(previousPartial.score); assertNull(previousPartial.changePercent)
            val old = org.json.JSONObject(ReportCodec.encode(full)).apply { remove("coverageVersion") }
            db.reports().save(StoredReport("old-coverage", full.generatedAt, old.toString()))
            val loaded = repo.load("old-coverage")!!
            assertFalse(loaded.coverageKnown); assertNull(loaded.score); assertNull(loaded.changePercent)
            for (language in listOf("en", "hi")) {
                val local = WellbeingLocales.context(context, language)
                assertEquals(local.getString(com.premraj.notiflow.R.string.wb_report_coverage_unknown),
                    ReportPresentation.coverage(local, loaded))
            }
        } finally { db.close() }
    }
}
