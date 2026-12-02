package com.premraj.notiflow.wellbeing

import com.premraj.notiflow.wellbeing.capture.*
import org.junit.Assert.*
import org.junit.Test

class CapturePolicyTest {
    @Test fun observationRequiresAllThreeIndependentGates() {
        for (consent in listOf(false,true)) for (access in listOf(false,true)) for (requested in listOf(false,true))
            assertEquals(consent && access && requested, CapturePolicy.mayObserve(consent,access,requested))
    }
    @Test fun permissionRevocationOverridesSavedRunningState() {
        val prefs = CapturePreferences(true,100)
        assertEquals(CaptureHealth.PERMISSION,CapturePolicy.health(false,true,prefs,true,101))
        assertEquals(CaptureHealth.PERMISSION,CapturePolicy.health(true,false,prefs,true,101))
    }
    @Test fun explicitStopOverridesStaleErrors() {
        assertEquals(CaptureHealth.OFF,CapturePolicy.health(true,true,CapturePreferences(issue=CaptureIssue.STORAGE),true,100))
    }
    @Test fun savedIntentDoesNotProveObservation() {
        assertEquals(CaptureHealth.INTERRUPTED,CapturePolicy.health(true,true,CapturePreferences(true,100),false,101))
        assertEquals(CaptureHealth.INTERRUPTED,CapturePolicy.health(true,true,CapturePreferences(true),true,101))
    }
    @Test fun staleOrFutureHeartbeatDoesNotClaimHealthy() {
        for (heartbeat in listOf(1L,100_001L))
            assertEquals(CaptureHealth.INTERRUPTED,CapturePolicy.health(true,true,CapturePreferences(true,heartbeat),true,100_000))
    }
    @Test fun liveObserverHasBoundedHeartbeatWindow() {
        assertEquals(CaptureHealth.OBSERVING,CapturePolicy.health(true,true,CapturePreferences(true,10_000),true,100_000))
        assertEquals(CaptureHealth.INTERRUPTED,CapturePolicy.health(true,true,CapturePreferences(true,9_999),true,100_000))
    }
    @Test fun reportedFailuresRemainVisibleDespiteHeartbeat() {
        for (issue in CaptureIssue.entries.filter { it != CaptureIssue.NONE })
            assertEquals(CaptureHealth.ERROR,CapturePolicy.health(true,true,CapturePreferences(true,100,issue),true,101))
    }
}
