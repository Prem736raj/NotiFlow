package com.premraj.notiflow.data

import com.premraj.notiflow.testutil.FakeSharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class AutomationEngineTest {

    @Test
    fun matchesKeywordAcrossTitleBodyAndSenderIgnoringCaseAndSpacing() {
        val rule = rule(keyword = "  urgent   payment  ")

        assertTrue(
            AutomationEngine.matches(
                rule,
                packageName = "com.bank.app",
                haystack = "URGENT payment received"
            )
        )
        assertTrue(
            AutomationEngine.matches(
                rule,
                packageName = "com.chat.app",
                haystack = "Alex: urgent payment reminder"
            )
        )
        assertFalse(
            AutomationEngine.matches(
                rule,
                packageName = "com.chat.app",
                haystack = "weekly newsletter"
            )
        )
    }

    @Test
    fun packageFilterLimitsRuleToSourceApp() {
        val rule = rule(keyword = "invoice", packageName = "com.work.app")

        assertTrue(AutomationEngine.matches(rule, "com.work.app", "New invoice"))
        assertFalse(AutomationEngine.matches(rule, "com.other.app", "New invoice"))
    }

    @Test
    fun disabledOrBlankRulesNeverMatch() {
        val disabled = rule(keyword = "invoice", enabled = false)
        val blank = rule(keyword = "   ")

        assertFalse(AutomationEngine.matches(disabled, "com.work.app", "New invoice"))
        assertFalse(AutomationEngine.matches(blank, "com.work.app", "New invoice"))
        assertFalse(
            AutomationEngine.evaluate(
                rules = listOf(disabled, blank),
                packageName = "com.work.app",
                title = "New invoice",
                body = null,
                sender = null
            ).matched
        )
    }

    @Test
    fun evaluateCombinesMatchingActionsAndArchiveSuppressesPin() {
        val rules = listOf(
            rule(id = "pin", keyword = "server", action = AutomationAction.PIN),
            rule(id = "high", keyword = "down", action = AutomationAction.HIGH_PRIORITY),
            rule(id = "archive", keyword = "server", action = AutomationAction.ARCHIVE)
        )

        val outcome = AutomationEngine.evaluate(
            rules = rules,
            packageName = "com.status.app",
            title = "Server down",
            body = "Production is down",
            sender = null
        )

        assertTrue(outcome.matched)
        assertEquals(setOf("pin", "high", "archive"), outcome.matchedRuleIds)
        assertTrue(outcome.highPriority)
        assertTrue(outcome.archive)
        assertFalse(outcome.pin)
    }

    @Test
    fun pinnedRuleWinsWhenNoArchiveRuleMatches() {
        val outcome = AutomationEngine.evaluate(
            rules = listOf(rule(keyword = "invoice", action = AutomationAction.PIN)),
            packageName = "com.work.app",
            title = "Invoice ready",
            body = "Tap to review",
            sender = null
        )

        assertTrue(outcome.pin)
        assertFalse(outcome.archive)
        assertFalse(outcome.highPriority)
    }

    @Test
    fun preferencesRoundTripAndMutationsPersistRules() {
        val prefs = UserPreferences(FakeSharedPreferences())
        val first = rule(id = "first", keyword = "invoice")
        val second = rule(id = "second", keyword = "delivery", action = AutomationAction.ARCHIVE)

        prefs.addAutomationRule(first)
        prefs.addAutomationRule(second)
        assertEquals(listOf(first, second), prefs.automationRules())

        prefs.setAutomationRuleEnabled("first", false)
        assertFalse(prefs.automationRules().first { it.id == "first" }.enabled)

        prefs.removeAutomationRule("second")
        assertEquals(listOf("first"), prefs.automationRules().map { it.id })
    }

    @Test
    fun malformedStoredRulesAreIgnoredInsteadOfCrashingCapture() {
        val fake = FakeSharedPreferences()
        fake.edit().putString("automation_rules", "{not-json").apply()
        val prefs = UserPreferences(fake)

        assertTrue(prefs.automationRules().isEmpty())

        prefs.addAutomationRule(rule(id = "valid", keyword = "invoice"))
        assertEquals(listOf("valid"), prefs.automationRules().map { it.id })
    }

    @Test
    fun restoreKeepsCurrentRulesAndCountsEachNewIdOnce() {
        val prefs = UserPreferences(FakeSharedPreferences())
        val current = rule(id = "existing", keyword = "updated", enabled = false)
        val archived = rule(id = "existing", keyword = "old", action = AutomationAction.ARCHIVE)
        val newRule = rule(id = "new", keyword = "invoice", action = AutomationAction.PIN)
        prefs.addAutomationRule(current)

        assertEquals(1, prefs.addAutomationRules(listOf(archived, newRule, newRule)))
        assertEquals(listOf(current, newRule), prefs.automationRules())
        assertEquals(0, prefs.addAutomationRules(listOf(archived, newRule)))
        assertEquals(listOf(current, newRule), prefs.automationRules())
    }

    @Test
    fun concurrentRestoreAndEditsKeepBothSetsOfRules() {
        val storage = FakeSharedPreferences()
        val editing = UserPreferences(storage)
        val restoring = UserPreferences(storage)
        val start = CountDownLatch(1)
        val workers = Executors.newFixedThreadPool(2)
        try {
            val edits = workers.submit {
                start.await()
                repeat(80) { index ->
                    editing.upsertAutomationRule(rule(id = "edit-$index", keyword = "edit"))
                    editing.setVip("edit.$index", null, true)
                }
            }
            val imports = workers.submit {
                start.await()
                repeat(80) { index ->
                    restoring.addAutomationRules(listOf(rule(id = "archive-$index", keyword = "archive")))
                    restoring.addVipRules(setOf("archive.$index|Sender"))
                }
            }
            start.countDown()
            edits.get(20, TimeUnit.SECONDS)
            imports.get(20, TimeUnit.SECONDS)
            assertEquals(160, editing.automationRules().size)
            assertEquals(160, editing.vipRules().size)
            assertTrue(editing.isVip("archive.0", "sender"))
            assertEquals(0, restoring.addVipRules(setOf("archive.0|SENDER")))
        } finally {
            workers.shutdownNow()
        }
    }

    private fun rule(
        id: String = "rule",
        keyword: String,
        packageName: String? = null,
        action: AutomationAction = AutomationAction.HIGH_PRIORITY,
        enabled: Boolean = true
    ) = AutomationRule(
        id = id,
        keyword = keyword,
        packageName = packageName,
        action = action,
        enabled = enabled
    )
}
