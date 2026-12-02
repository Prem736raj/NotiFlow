package com.premraj.notiflow.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.premraj.notiflow.MainActivity
import com.premraj.notiflow.R
import com.premraj.notiflow.appGraph
import com.premraj.notiflow.data.readNotificationData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class NotiFlowWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                NotificationWidget.update(appContext)
            } finally {
                pendingResult.finish()
            }
        }
    }
}

object NotificationWidget {
    private val updateMutex = Mutex()

    suspend fun update(context: Context) = updateMutex.withLock {
        val manager = AppWidgetManager.getInstance(context) ?: return@withLock
        val component = ComponentName(context, NotiFlowWidgetProvider::class.java)
        val ids = manager.getAppWidgetIds(component)
        if (ids.isEmpty()) return@withLock

        val (pending, high, later) = readNotificationData("Load inbox widget counts") {
            context.appGraph.store.widgetCounts()
        }.getOrNull() ?: return@withLock

        val summary = when {
            pending == 0 && later == 0 -> "Inbox clear"
            pending == 0 -> "$later waiting for later"
            later == 0 -> "$pending ${if (pending == 1) "alert" else "alerts"} waiting"
            else -> "$pending waiting · $later later"
        }
        val meta = when {
            high > 0 -> "$high important · Tap to review"
            pending > 0 -> "Tap to triage"
            else -> "Tap to open NotiFlow"
        }

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val views = RemoteViews(context.packageName, R.layout.notification_widget).apply {
            setTextViewText(R.id.widget_summary, summary)
            setTextViewText(R.id.widget_meta, meta)
            setOnClickPendingIntent(R.id.widget_root, pendingIntent)
        }
        manager.updateAppWidget(ids, views)
    }
}
