package com.premraj.notiflow.wellbeing.reports

import android.content.*
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.premraj.notiflow.R
import java.io.File

/** Native text shaping and measured blocks keep translated reports readable without clipping. */
object ReportExport {
    private const val WIDTH = 1200
    private const val PAGE_HEIGHT = 2000
    private const val MARGIN = 60
    private data class Block(val height: Int, val draw: (Canvas, Float) -> Unit)

    fun create(context: Context, report: ReportData, pdf: Boolean): File {
        val dir = File(context.cacheDir, "wellbeing_reports").apply { mkdirs() }
        dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000 }?.forEach { it.delete() }
        val file = File(dir, "${report.window.period.name.lowercase()}-${report.window.start}-${java.util.UUID.randomUUID()}.${if (pdf) "pdf" else "png"}")
        val blocks = blocks(context, report)
        try {
            if (pdf) {
                val document = PdfDocument()
                var page: PdfDocument.Page? = null
                try {
                    var y = MARGIN; var number = 0
                    for (block in blocks) {
                        require(block.height <= PAGE_HEIGHT - MARGIN * 2) { "Report paragraph exceeds a page" }
                        if (page == null || y + block.height > PAGE_HEIGHT - MARGIN) {
                            page?.let(document::finishPage); page = null
                            page = document.startPage(PdfDocument.PageInfo.Builder(WIDTH, PAGE_HEIGHT, ++number).create())
                            page.canvas.drawColor(Color.WHITE); y = MARGIN
                        }
                        block.draw(page.canvas, y.toFloat()); y += block.height
                    }
                    page?.let(document::finishPage); page = null
                    file.outputStream().use { document.writeTo(it) }
                } finally {
                    page?.let(document::finishPage)
                    document.close()
                }
            } else {
                val height = maxOf(PAGE_HEIGHT, MARGIN * 2 + blocks.sumOf { it.height })
                require(height <= 16_000) { "Report image is too large; use PDF" }
                val bitmap = Bitmap.createBitmap(WIDTH, height, Bitmap.Config.ARGB_8888)
                try {
                    val canvas = Canvas(bitmap); canvas.drawColor(Color.WHITE)
                    var y = MARGIN
                    blocks.forEach { it.draw(canvas, y.toFloat()); y += it.height }
                    file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                } finally { bitmap.recycle() }
            }
            return file
        } catch (error: Exception) { file.delete(); throw error }
    }
    fun share(context: Context, file: File, pdf: Boolean) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val title = context.getString(R.string.wb_report_share_title)
        val intent = Intent(Intent.ACTION_SEND).setType(if (pdf) "application/pdf" else "image/png")
            .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .apply { clipData = ClipData.newUri(context.contentResolver, title, uri) }
        context.startActivity(Intent.createChooser(intent, title))
    }
    private fun blocks(c: Context, r: ReportData): List<Block> = buildList {
        fun text(value: String, size: Float = 25f) {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(30, 35, 45); textSize = size
                textLocale = c.resources.configuration.locales[0]
            }
            val layout = StaticLayout.Builder.obtain(value, 0, value.length, paint, WIDTH - MARGIN * 2)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(true).setLineSpacing(4f, 1f).build()
            add(Block(layout.height + 12) { canvas, top ->
                canvas.save(); canvas.translate(MARGIN.toFloat(), top); layout.draw(canvas); canvas.restore()
            })
        }
        fun label(id: Int, size: Float = 27f) = text(c.getString(id), size)
        fun duration(ms: Long) = ReportPresentation.duration(c, ms)
        text(c.getString(R.string.wb_report_export_title, c.getString(ReportPresentation.period(r.window.period))), 36f)
        text("${r.window.start} – ${r.window.end.minusDays(1)} | ${r.zone}")
        text(ReportPresentation.coverage(c, r), 21f)
        text(ReportPresentation.total(c, r)); text(ReportPresentation.split(c, r))
        text(ReportPresentation.pickups(c, r)); text(ReportPresentation.sessions(c, r))
        text(ReportPresentation.blocked(c, r)); text(ReportPresentation.change(c, r)); text(ReportPresentation.score(c, r))
        label(R.string.wb_reports_habit_heuristic_not_a_medical_assessment, 20f)
        label(R.string.wb_reports_daily_trend)
        add(Block(185) { canvas, top ->
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(50, 90, 190); strokeWidth = 4f }
            val max = maxOf(1L, r.dailyMs.maxOrNull() ?: 1)
            val step = 1080f / (r.dailyMs.size - 1).coerceAtLeast(1)
            r.dailyMs.zipWithNext().forEachIndexed { i, (a, b) -> canvas.drawLine(60 + i * step, top + 120 - 120 * a.toFloat() / max,
                60 + (i + 1) * step, top + 120 - 120 * b.toFloat() / max, p) }
            if (r.dailyMs.size == 1) canvas.drawCircle(70f, top + 120 - 120 * r.dailyMs[0].toFloat() / max, 6f, p)
            p.color = Color.LTGRAY; p.strokeWidth = 1f; canvas.drawLine(60f, top + 120, 1140f, top + 120, p)
            p.color = Color.DKGRAY; p.textSize = 19f
            canvas.drawText(r.window.start.toString(), 60f, top + 150, p)
            val peak = c.getString(R.string.wb_report_peak, duration(max))
            canvas.drawText(peak, 1140f - p.measureText(peak), top + 150, p)
        })
        label(R.string.wb_reports_top_five_unproductive_apps)
        if (r.wasteApps.isEmpty()) label(R.string.wb_reports_no_unproductive_app_usage_recorded, 23f)
        val appMax = maxOf(1L, r.wasteApps.firstOrNull()?.millis ?: 1)
        r.wasteApps.forEach { app ->
            text("${app.label.take(120)}: ${duration(app.millis)}", 23f)
            add(Block(38) { canvas, top -> canvas.drawRect(60f, top, 60 + 700 * app.millis.toFloat() / appMax, top + 14,
                Paint().apply { color = Color.rgb(180, 85, 70) }) })
        }
        label(R.string.wb_report_export_chart)
        add(Block(210) { canvas, top ->
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(55, 130, 110) }
            val fraction = if (r.totalMs > 0) r.productiveMs.toFloat() / r.totalMs else 0f
            canvas.drawArc(RectF(65f, top, 235f, top + 170), -90f, fraction * 360, true, p)
            p.color = Color.rgb(200, 120, 90)
            canvas.drawArc(RectF(65f, top, 235f, top + 170), -90 + fraction * 360, (1 - fraction) * 360, true, p)
            p.color = Color.WHITE; canvas.drawCircle(150f, top + 85, 45f, p)
            val max = maxOf(1L, r.heatMs.maxOrNull() ?: 1)
            r.heatMs.forEachIndexed { i, value ->
                p.color = Color.rgb(40, 90, 170); p.alpha = (35 + 220 * value.toDouble() / max).toInt()
                val x = 370f + i % 24 * 30; val row = top + i / 24 * 24
                canvas.drawRect(x, row, x + 27, row + 21, p)
            }
        })
        label(R.string.wb_report_export_heat_note, 20f)
        label(R.string.wb_reports_observed_shorts_reels)
        label(R.string.wb_reports_zero_means_no_recorded_impressions_counting, 21f)
        text(ReportPresentation.quality(c, r), 21f)
        if (r.videos.isEmpty()) label(R.string.wb_reports_no_recorded_events_counting_may_have, 22f)
        r.videos.forEach { text(ReportPresentation.video(c, r, it), 22f) }
        label(R.string.wb_reports_three_suggestions)
        ReportPresentation.tips(c, r).forEachIndexed { i, tip -> text("${i + 1}. $tip", 22f) }
        label(R.string.wb_report_export_footer, 19f)
    }
}
