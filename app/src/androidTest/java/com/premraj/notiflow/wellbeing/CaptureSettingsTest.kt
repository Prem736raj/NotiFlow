package com.premraj.notiflow.wellbeing

import android.content.*
import android.provider.Settings
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.premraj.notiflow.wellbeing.capture.*
import com.premraj.notiflow.wellbeing.data.WellbeingSettings
import com.premraj.notiflow.wellbeing.ui.BatterySettings
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class CaptureSettingsTest {
    private fun isolated(test: suspend (WellbeingSettings) -> Unit) = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.cacheDir,"capture-${UUID.randomUUID()}.preferences_pb")
        val scope = CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val settings = WellbeingSettings(PreferenceDataStoreFactory.create(scope=scope,produceFile={file}))
        try { test(settings) } finally { scope.cancel(); scope.coroutineContext[Job]!!.join(); file.delete() }
    }
    @Test fun captureCannotEnableWithoutConsent() = isolated { s ->
        var rejected = false
        try { s.setCapture(true) } catch (_: IllegalStateException) { rejected = true }
        assertTrue(rejected); assertFalse(s.captureEnabled())
    }
    @Test fun revokingConsentAtomicallyClearsObservationIntent() = isolated { s ->
        s.setConsent(true); s.setCapture(true); s.setConsent(false)
        assertFalse(s.consent()); assertFalse(s.captureEnabled())
        s.setConsent(true); assertFalse(s.captureEnabled())
    }
    @Test fun stopAndHeartbeatNeverImplicitlyOptIn() = isolated { s ->
        s.setConsent(true); s.setCapture(true); s.captureStarted(100)
        s.setCapture(false); s.pickupHeartbeat(200)
        assertFalse(s.captureEnabled())
        assertEquals(200L,s.capture.first().heartbeat)
    }
    @Test fun restartAndClearExposeGapsWithoutInventingCounts() = isolated { s ->
        s.setConsent(true); s.setCapture(true); s.captureStarted(100)
        assertFalse(s.capture.first().restarted)
        s.captureIssue(CaptureIssue.STORAGE); s.captureStarted(200); s.usageRefreshed(300)
        assertTrue(s.capture.first().restarted)
        assertEquals(CaptureIssue.NONE,s.capture.first().issue)
        s.clearCaptureHistory()
        val prefs=s.capture.first()
        assertEquals(0L,prefs.heartbeat); assertEquals(0L,prefs.refreshedAt)
        assertFalse(prefs.restarted); assertTrue(prefs.requested)
    }
    @Test fun batterySettingsFallbackAndUnavailableHandlers() {
        val actions=mutableListOf<String?>()
        var rejectAll=false
        val context=object: ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
            override fun startActivity(intent: Intent) {
                actions.add(intent.action)
                if (rejectAll || intent.action==Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    throw ActivityNotFoundException()
                assertEquals("package:$packageName",intent.data.toString())
            }
        }
        assertTrue(BatterySettings.open(context,true))
        assertEquals(listOf(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS,Settings.ACTION_APPLICATION_DETAILS_SETTINGS),actions)
        rejectAll=true
        assertFalse(BatterySettings.open(context,false))
    }
}
