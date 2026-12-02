package com.premraj.notiflow.wellbeing

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.*
import com.premraj.notiflow.MainActivity
import com.premraj.notiflow.wellbeing.capture.CaptureRecovery
import com.premraj.notiflow.wellbeing.data.*
import com.premraj.notiflow.wellbeing.extras.WellbeingLocales
import com.premraj.notiflow.wellbeing.reports.*
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Disposable-emulator integration: actual WorkManager execution, OS notification and local-only report generation. */
@RunWith(AndroidJUnit4::class)
class ReportDeliveryInstrumentedTest {
    private val context=ApplicationProvider.getApplicationContext<Context>()
    private fun shell(command:String):String {
        val fd=InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().use { it.readText() }
    }
    @Test fun optedInStartupSchedulesUniqueWorkAndWorkerPersistsAllPeriods() = runBlocking {
        val graph=EntryPointAccessors.fromApplication(context,WellbeingEntryPoint::class.java)
        val settings=graph.settings()
        val consent=settings.consent();val notifications=settings.reportNotifications()
        val old=shell("appops get ${context.packageName} GET_USAGE_STATS")
        val mode=Regex("GET_USAGE_STATS: (allow|ignore|deny|default|foreground)").find(old)?.groupValues?.get(1) ?: "default"
        val manager=WorkManager.getInstance(context)
        val request=OneTimeWorkRequestBuilder<ReportWorker>().build()
        try {
            shell("appops set ${context.packageName} GET_USAGE_STATS allow")
            settings.setConsent(true);settings.setReportNotifications(false)
            CaptureRecovery.restoreWork(context)
            val first=manager.getWorkInfosForUniqueWork("wellbeing-reports").get(10,TimeUnit.SECONDS).filter { !it.state.isFinished }
            assertEquals(1,first.size)
            assertEquals(TimeUnit.HOURS.toMillis(12),first.single().periodicityInfo!!.repeatIntervalMillis)
            CaptureRecovery.restoreWork(context)
            assertEquals(first.single().id,manager.getWorkInfosForUniqueWork("wellbeing-reports").get(10,TimeUnit.SECONDS).first { !it.state.isFinished }.id)
            manager.enqueue(request).result.get(10,TimeUnit.SECONDS)
            withTimeout(60_000) { while (!manager.getWorkInfoById(request.id).get(10,TimeUnit.SECONDS)!!.state.isFinished) delay(200) }
            assertEquals(WorkInfo.State.SUCCEEDED,manager.getWorkInfoById(request.id).get()!!.state)
            for (period in ReportPeriod.entries) {
                val key=ReportRepository.key(ReportWindow.completed(period,LocalDate.now()),ZoneId.systemDefault())
                val stored=graph.database().reports().get(key)
                assertNotNull("Worker persisted $period",stored)
                assertEquals(period,ReportCodec.decode(stored!!.payload).window.period)
            }
            settings.setConsent(false);CaptureRecovery.restoreWork(context)
            assertTrue(manager.getWorkInfosForUniqueWork("wellbeing-reports").get(10,TimeUnit.SECONDS).all { it.state.isFinished })
        } finally {
            manager.cancelWorkById(request.id).result.get(10,TimeUnit.SECONDS)
            settings.setReportNotifications(notifications);settings.setConsent(consent)
            shell("appops set ${context.packageName} GET_USAGE_STATS $mode")
            CaptureRecovery.restoreWork(context)
        }
    }
    @Test fun notificationsDefaultOffPostPrivatelyOnceAndRouteEachPeriod() = runBlocking {
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val file=File(context.cacheDir,"reports-${UUID.randomUUID()}.preferences_pb")
        val settings=WellbeingSettings(PreferenceDataStoreFactory.create(scope=scope,produceFile={file}))
        val notifier=ReportNotifier(context,settings)
        val manager=context.getSystemService(NotificationManager::class.java)
        val granted=Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context,Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED
        try {
            // The external emulator harness may revoke permission before instrumentation starts.
            // Revoking a runtime permission inside instrumentation can terminate its process.
            settings.setConsent(true)
            assertFalse(settings.reportNotifications())
            for (period in ReportPeriod.entries) {
                val r=ReportEngine.build(ReportWindow.completed(period,LocalDate.of(2020,3,2)),ZoneId.systemDefault(),
                    emptyList(),emptyMap(),emptySet(),emptyList(),0,0,0,0,null)
                assertFalse(notifier.post(r))
            }
            settings.setReportNotifications(true)
            if (Build.VERSION.SDK_INT>=33 && !granted) {
                val denied=ReportEngine.build(ReportWindow.completed(ReportPeriod.DAILY,LocalDate.of(2020,3,2)),ZoneId.systemDefault(),
                    emptyList(),emptyMap(),emptySet(),emptyList(),0,0,0,0,null)
                assertFalse(notifier.post(denied))
                assertFalse(settings.reportNotified(ReportRepository.key(denied.window,ZoneId.of(denied.zone))))
                shell("pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS")
            }
            for (period in ReportPeriod.entries) {
                val r=ReportEngine.build(ReportWindow.completed(period,LocalDate.of(2020,3,2)),ZoneId.systemDefault(),
                    emptyList(),emptyMap(),emptySet(),emptyList(),0,0,0,0,null)
                val intent=ReportNotifier.openIntent(context,r)
                assertEquals(MainActivity::class.java.name,intent.component!!.className)
                assertEquals(period.name,intent.getStringExtra(MainActivity.EXTRA_OPEN_REPORT))
                assertEquals(ReportRepository.key(r.window,ZoneId.of(r.zone)),intent.getStringExtra(MainActivity.EXTRA_REPORT_KEY))
                assertTrue(notifier.post(r))
                withTimeout(10_000) {
                    while (manager.activeNotifications.none { it.id==6803+period.ordinal }) delay(100)
                }
                val posted=manager.activeNotifications.first { it.id==6803+period.ordinal }
                assertEquals(android.app.Notification.VISIBILITY_PRIVATE,posted.notification.visibility)
                assertNotNull(posted.notification.contentIntent)
                assertFalse(notifier.post(r))
                assertEquals(posted.postTime,manager.activeNotifications.first { it.id==posted.id }.postTime)
            }
            settings.setConsent(false)
            assertFalse(notifier.post(ReportEngine.build(ReportWindow.completed(ReportPeriod.DAILY,LocalDate.of(2020,3,3)),
                ZoneId.systemDefault(),emptyList(),emptyMap(),emptySet(),emptyList(),0,0,0,0,null)))
        } finally {
            for (period in ReportPeriod.entries) manager.cancel(6803+period.ordinal)
            // Permission restoration belongs to the external harness, after instrumentation exits.
            scope.cancel();scope.coroutineContext[Job]!!.join();file.delete()
        }
    }
    @Test fun notificationDestinationLoadsHistoricReportAndDoesNotReplayAfterBack() = runBlocking {
        val graph=EntryPointAccessors.fromApplication(context,WellbeingEntryPoint::class.java)
        val report=ReportEngine.build(ReportWindow.completed(ReportPeriod.WEEKLY,LocalDate.of(2020,3,2)),
            ZoneId.systemDefault(),emptyList(),emptyMap(),emptySet(),emptyList(),0,0,0,0,null)
        val locale = WellbeingLocales.saved(context).resources.configuration.locales[0]
        val formatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
        val historicStart = report.window.start.format(formatter)
        val key=ReportRepository.key(report.window,ZoneId.of(report.zone))
        val old=graph.database().reports().get(key)
        graph.database().reports().save(StoredReport(key,report.generatedAt,ReportCodec.encode(report)))
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        fun visibleText(): String {
            fun collect(node: android.view.accessibility.AccessibilityNodeInfo?): String {
                if (node==null) return ""
                return buildString {
                    append(node.text);append(' ');append(node.contentDescription)
                    for (i in 0 until node.childCount) append(collect(node.getChild(i)))
                }
            }
            return collect(instrumentation.uiAutomation.rootInActiveWindow)
        }
        val scenario=androidx.test.core.app.ActivityScenario.launch<MainActivity>(ReportNotifier.openIntent(context,report))
        try {
            withTimeout(20_000) { while (!visibleText().contains(historicStart)) delay(200) }
            scenario.onActivity {
                assertFalse(it.intent.hasExtra(MainActivity.EXTRA_OPEN_REPORT))
                assertFalse(it.intent.hasExtra(MainActivity.EXTRA_REPORT_KEY))
            }
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            withTimeout(10_000) { while (visibleText().contains(historicStart)) delay(200) }
            scenario.recreate()
            delay(1000)
            assertFalse("Consumed notification must not replay on recreation",visibleText().contains(historicStart))
        } finally {
            scenario.close()
            if (old!=null) graph.database().reports().save(old)
            else graph.database().openHelper.writableDatabase.execSQL("DELETE FROM wellbeing_reports WHERE reportKey = ?",arrayOf(key))
        }
    }

}
