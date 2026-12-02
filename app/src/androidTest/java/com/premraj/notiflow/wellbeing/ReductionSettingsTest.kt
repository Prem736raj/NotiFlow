package com.premraj.notiflow.wellbeing

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.premraj.notiflow.wellbeing.reduction.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.*
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ReductionSettingsTest {
    private fun isolated(test: suspend (ReductionSettings, ReductionSettings) -> Unit) = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.cacheDir, "reduction-${UUID.randomUUID()}.preferences_pb")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })
        try { test(ReductionSettings(store), ReductionSettings(store)) }
        finally { scope.cancel(); scope.coroutineContext[Job]!!.join(); file.delete() }
    }
    @Test fun concurrentTapsGrantOnceAndStateSurvivesNewSettingsInstance() = isolated { s, reopened ->
        val day = LocalDate.now()
        val granted = coroutineScope { (1..8).map { async { s.snooze("a", day, 1000) } }.awaitAll() }
        assertEquals(1, granted.count { it })
        assertEquals(1, reopened.snoozeState("a")!!.count)
        assertTrue(reopened.snooze("a", day, 301_000))
        assertFalse(s.snooze("a", day, 601_000))
        assertTrue(s.snooze("b", day, 1000))
        assertTrue(s.snooze("a", day.plusDays(1), 601_000))
    }
    @Test fun snoozeAndAlertCooldownSurviveClosingAndReopeningDiskStore() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.cacheDir, "reduction-disk-${UUID.randomUUID()}.preferences_pb")
        var scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        fun open() = ReductionSettings(PreferenceDataStoreFactory.create(scope = scope, produceFile = { file }))
        try {
            val day = LocalDate.now()
            val first = open()
            assertTrue(first.snooze("a", day, 1000))
            assertTrue(first.claimDoomAlert("a", 1_000_000))
            scope.cancel(); scope.coroutineContext[Job]!!.join()
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val reopened = open()
            assertEquals(SnoozeState(day.toString(), 1, 301_000), reopened.snoozeState("a"))
            assertFalse(reopened.claimDoomAlert("a", 1_599_999))
            assertTrue(reopened.claimDoomAlert("a", 1_600_000))
        } finally { scope.cancel(); scope.coroutineContext[Job]!!.join(); file.delete() }
    }
    @Test fun staleDailyPanelCannotGrantDuringNewFocusOrDisabledRules() = isolated { s, _ ->
        val now = System.currentTimeMillis(); val at = LocalDateTime.now()
        val d = LimitDecision("a", LimitReason.DAILY_SHORTS)
        s.update { ReductionOptions(enabled = true, limits = listOf(AppLimit("a", shorts = 1))) }
        assertFalse(s.snooze("a", at.toLocalDate(), now, d, 9999))
        val minute = at.hour * 60 + at.minute
        s.update { it.copy(focus = FocusSchedule("Focus", true, (minute + 1439) % 1440,
            (minute + 2) % 1440, (1..7).toSet(), setOf("a"))) }
        assertFalse(s.snooze("a", at.toLocalDate(), now, d, 10_000))
        s.update { it.copy(enabled = false) }
        assertFalse(s.snooze("a", at.toLocalDate(), now, d, 10_000))
        assertNull(s.snoozeState("a"))
    }
    @Test fun alertCooldownIsAtomicPersistedPerAppAndConservativeOnClockRollback() = isolated { s, reopened ->
        val granted = coroutineScope { (1..8).map { async { s.claimDoomAlert("a", 1_000_000) } }.awaitAll() }
        assertEquals(1, granted.count { it })
        assertFalse(reopened.claimDoomAlert("a", 1_599_999))
        assertFalse(reopened.claimDoomAlert("a", 999_999))
        assertTrue(reopened.claimDoomAlert("b", 1_000_000))
        assertTrue(reopened.claimDoomAlert("a", 1_600_000))
    }
}
