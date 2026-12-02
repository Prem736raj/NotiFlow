package com.premraj.notiflow.wellbeing

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.premraj.notiflow.MainActivity
import com.premraj.notiflow.wellbeing.capture.*
import com.premraj.notiflow.wellbeing.data.WellbeingEntryPoint
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Run on a disposable emulator: exercises real foreground-service lifecycle and AppOps. */
@RunWith(AndroidJUnit4::class)
class CaptureServiceTest {
    private val context=ApplicationProvider.getApplicationContext<Context>()
    private fun shell(command: String): String {
        val fd=InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return android.os.ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().use { it.readText() }
    }
    private suspend fun awaitState(message: String, check: suspend () -> Boolean) {
        withTimeout(10_000) { while (!check()) delay(100) }
        assertTrue(message,check())
    }
    private suspend fun dismissKeyguard(timeoutMs: Long = 10_000) {
        val keyguard = context.getSystemService(android.app.KeyguardManager::class.java)
        shell("input keyevent 224")
        shell("wm dismiss-keyguard")
        withTimeoutOrNull(timeoutMs) {
            while (keyguard.isKeyguardLocked) {
                shell("wm dismiss-keyguard")
                delay(150)
            }
        }
    }
    @Test fun serviceHonoursSavedIntentStopAndRevocationWithoutSyntheticEvents() = runBlocking {
        val graph=EntryPointAccessors.fromApplication(context,WellbeingEntryPoint::class.java)
        val settings=graph.settings()
        val consent=settings.consent(); val requested=settings.captureEnabled()
        val oldOp=shell("appops get ${context.packageName} GET_USAGE_STATS")
        val oldMode=Regex("GET_USAGE_STATS: (allow|ignore|deny|default|foreground)").find(oldOp)?.groupValues?.get(1) ?: "default"
        settings.setCapture(false)
        context.stopService(Intent(context,PickupService::class.java))
        shell("appops set ${context.packageName} GET_USAGE_STATS allow")
        dismissKeyguard()
        val scenario=ActivityScenario.launch(MainActivity::class.java)
        try {
            settings.setConsent(true)
            assertFalse(CaptureRecovery.start(context))
            assertFalse(settings.captureEnabled())
            val since=System.currentTimeMillis()
            assertTrue(CaptureRecovery.start(context,explicit=true))
            awaitState("receiver active") { PickupService.running.value }
            val initial=graph.database().dao().deviceEvents(since,System.currentTimeMillis()+1).size
            assertTrue(CaptureRecovery.start(context))
            delay(300)
            assertEquals("starting twice must not invent pickup events",initial,
                graph.database().dao().deviceEvents(since,System.currentTimeMillis()+1).size)
            context.stopService(Intent(context,PickupService::class.java))
            awaitState("destroyed without clearing intent") { !PickupService.running.value }
            delay(500)
            assertTrue(settings.captureEnabled())
            assertTrue(CaptureRecovery.start(context))
            awaitState("fresh instance restored") { PickupService.running.value }
            delay(300)
            assertEquals("recreation must not invent events",initial,
                graph.database().dao().deviceEvents(since,System.currentTimeMillis()+1).size)
            // Real system screen-on broadcast; never inject an unprotected synthetic broadcast.
            shell("input keyevent 223"); delay(300); shell("input keyevent 224")
            awaitState("screen-on persisted") {
                graph.database().dao().deviceEvents(since,System.currentTimeMillis()+1).count { it.kind=="PICKUP" }==1
            }
            dismissKeyguard()
            ContextCompat.startForegroundService(context,Intent(context,PickupService::class.java).setAction(PickupService.ACTION_STOP))
            awaitState("notification stop persisted") { !settings.captureEnabled() && !PickupService.running.value }
            assertFalse(CaptureRecovery.start(context))
            delay(500) // Allow stopSelf destruction to complete before a new foreground start.
            assertTrue(CaptureRecovery.start(context,explicit=true))
            awaitState("re-enabled") { PickupService.running.value }
            shell("appops set ${context.packageName} GET_USAGE_STATS ignore")
            awaitState("revocation stops capture") { !settings.captureEnabled() && !PickupService.running.value }
        } finally {
            settings.setCapture(false)
            context.stopService(Intent(context,PickupService::class.java))
            scenario.close()
            dismissKeyguard()
            shell("appops set ${context.packageName} GET_USAGE_STATS $oldMode")
            settings.setConsent(consent)
            if (requested && consent) settings.setCapture(true)
        }
    }
}
