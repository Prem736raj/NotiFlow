package com.premraj.notiflow.wellbeing.reduction

import android.app.PendingIntent
import android.appwidget.*
import android.content.*
import android.os.SystemClock
import android.widget.RemoteViews
import com.premraj.notiflow.MainActivity
import com.premraj.notiflow.R
import com.premraj.notiflow.wellbeing.data.WellbeingEntryPoint
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.*
import java.time.*
import java.time.format.DateTimeFormatter

class WellbeingWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try { WellbeingWidget.update(context, force = true) } finally { pending.finish() }
        }
    }
}
object WellbeingWidget {
    private var lastUpdate = 0L
    suspend fun update(context: Context, force: Boolean = false) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, WellbeingWidgetProvider::class.java))
        if (ids.isEmpty()) return
        val elapsed = SystemClock.elapsedRealtime()
        if (!force && elapsed - lastUpdate in 0..29_999) return
        lastUpdate = elapsed
        val graph = EntryPointAccessors.fromApplication(context.applicationContext, WellbeingEntryPoint::class.java)
        val local = com.premraj.notiflow.wellbeing.extras.WellbeingLocales.saved(context)
        val today = LocalDate.now(); val zone = ZoneId.systemDefault()
        val start = today.atStartOfDay(zone).toInstant().toEpochMilli(); val end = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val consent = graph.settings().consent()
        val stat = if (consent) graph.database().dao().days(start, end).firstOrNull() else null
        val shorts = if (consent) graph.database().shortVideoDao().reportEvents(start, end).count { it.kind == "SHORT" } else 0
        val open = PendingIntent.getActivity(context, 6804, Intent(context, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val views = RemoteViews(context.packageName, R.layout.wellbeing_widget).apply {
            setTextViewText(R.id.wellbeing_widget_name, local.getString(R.string.wb_widget_name))
            setTextViewText(R.id.wellbeing_widget_total, if (!consent) local.getString(R.string.wb_widget_off) else if (stat == null) local.getString(R.string.wb_widget_unknown)
                else local.getString(R.string.wb_widget_today, com.premraj.notiflow.wellbeing.reports.ReportPresentation.duration(local, stat.totalMs)))
            setTextViewText(R.id.wellbeing_widget_shorts, if (consent) local.getString(R.string.wb_widget_count, shorts) else local.getString(R.string.wb_widget_review))
            setTextViewText(R.id.wellbeing_widget_updated, stat?.let { local.getString(R.string.wb_widget_updated,
                Instant.ofEpochMilli(it.endMs).atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm"))) } ?: local.getString(R.string.wb_widget_open))
            setOnClickPendingIntent(R.id.wellbeing_widget_root, open)
        }
        manager.updateAppWidget(ids, views)
    }
}
