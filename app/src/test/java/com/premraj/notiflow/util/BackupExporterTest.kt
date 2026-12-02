package com.premraj.notiflow.util

import com.premraj.notiflow.data.ExpenseCategory
import com.premraj.notiflow.data.ExpenseTransaction
import com.premraj.notiflow.data.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class BackupExporterTest {

    @Test
    fun archiveReaderAcceptsTheLimitAndRejectsTheNextByte() {
        val contents = "0123456789".toByteArray()
        assertEquals("0123456789", BackupExporter.readArchive(ByteArrayInputStream(contents), 10))
        val failure = runCatching { BackupExporter.readArchive(ByteArrayInputStream(contents), 9) }
        assertTrue(failure.exceptionOrNull() is BackupExporter.ArchiveTooLargeException)
        assertEquals("", BackupExporter.readArchive(ByteArrayInputStream(byteArrayOf()), 0))
    }

    @Test
    fun testExportExpensesToCsv() {
        val transactions = listOf(
            ExpenseTransaction(
                id = 1L,
                notificationId = 101L,
                amount = 450.50,
                transactionType = TransactionType.DEBIT,
                merchantOrParty = "Swiggy",
                accountRef = "XX1234",
                balanceAfter = 12000.0,
                expenseCategory = ExpenseCategory.FOOD,
                timestamp = 1727300000000L
            ),
            ExpenseTransaction(
                id = 2L,
                notificationId = 102L,
                amount = 25000.0,
                transactionType = TransactionType.CREDIT,
                merchantOrParty = "Salary",
                accountRef = "XX5678",
                balanceAfter = 37000.0,
                expenseCategory = ExpenseCategory.TRANSFER,
                timestamp = 1727310000000L
            )
        )

        val csv = BackupExporter.exportExpensesToCsv(transactions)
        assertTrue(csv.contains("ID,Timestamp,Type,Amount,MerchantOrParty,Category,AccountRef,BalanceAfter"))
        assertTrue(csv.contains("Swiggy"))
        assertTrue(csv.contains("450.5"))
        assertTrue(csv.contains("Salary"))
    }

    @Test
    fun testExportExpensesNeutralizesSpreadsheetFormulas() {
        val transactions = listOf(
            ExpenseTransaction(
                id = 3L,
                notificationId = 103L,
                amount = 1.0,
                transactionType = TransactionType.DEBIT,
                merchantOrParty = "=HYPERLINK(\"https://example.invalid\",\"click\")",
                accountRef = "+1234",
                balanceAfter = null,
                expenseCategory = ExpenseCategory.GENERAL,
                timestamp = 1727320000000L
            )
        )

        val csv = BackupExporter.exportExpensesToCsv(transactions)

        assertTrue(csv.contains("\"'=HYPERLINK("))
        assertTrue(csv.contains("\"'+1234\""))
    }

    @Test
    fun testCreateAndDecryptEncryptedBackup() {
        val item = com.premraj.notiflow.data.NotificationItem(
            id = 42L,
            notificationKey = "test_key",
            packageName = "com.test.app",
            appName = "Test App",
            title = "Secret Alert",
            body = "Verification code is 9876",
            sender = "AuthService",
            postedAt = 1727300000000L,
            updatedAt = 1727300000000L,
            removedAt = null,
            isActiveOnSystem = true,
            category = com.premraj.notiflow.data.NotificationCategory.OTP,
            priority = com.premraj.notiflow.data.NotificationPriority.HIGH,
            confidence = 0.99f,
            categoryOverridden = false,
            priorityOverridden = false,
            state = com.premraj.notiflow.data.NotificationState.ACTIVE,
            remindAt = null,
            pinned = true,
            isVip = false,
            read = true,
            amountHint = null
        )
        val vipRules = setOf("com.important.app|", "com.chat.app|Mom")
        val automationRules = listOf(
            com.premraj.notiflow.data.AutomationRule(
                id = "rule-1",
                keyword = "invoice",
                packageName = "com.important.app",
                action = com.premraj.notiflow.data.AutomationAction.PIN
            )
        )
        val password = "StrongUserPassphrase#2026"

        val streamed = java.io.File.createTempFile("notiflow-stream-test-", ".enc")
        try {
            BackupExporter.writeStreamingBackup(streamed, sequenceOf(item), 1, vipRules, automationRules, password)
            val streamedPayload = streamed.readText()
            assertFalse(streamedPayload.contains("Secret Alert"))
            val streamedArchive = BackupExporter.prepareArchive(streamedPayload, password)
            assertEquals(1, streamedArchive.notificationCount)
            assertEquals(2, streamedArchive.vipRuleCount)
            assertEquals(1, streamedArchive.automationRuleCount)
            assertEquals("Secret Alert", BackupExporter.notificationItemsFromArchive(streamedArchive.root).single().title)
            assertTrue(BackupExporter.decryptBackup(streamedPayload, "WrongPassword123").exceptionOrNull() is BackupExporter.InvalidPasswordException)
        } finally { streamed.delete() }

        val tooSmall = java.io.File.createTempFile("notiflow-stream-limit-", ".enc")
        val failure = runCatching {
            BackupExporter.writeStreamingBackup(tooSmall, sequenceOf(item), 1, vipRules, automationRules, password, maxBytes = 64)
        }
        assertTrue(failure.exceptionOrNull() is BackupExporter.ArchiveTooLargeException)
        assertFalse(tooSmall.exists())

        val mismatch = java.io.File.createTempFile("notiflow-stream-count-", ".enc")
        assertTrue(runCatching {
            BackupExporter.writeStreamingBackup(mismatch, sequenceOf(item), 2, vipRules, automationRules, password)
        }.isFailure)
        assertFalse(mismatch.exists())

        val encryptedPayload = BackupExporter.createEncryptedBackup(
            notifications = listOf(item),
            vipRules = vipRules,
            automationRules = automationRules,
            password = password
        )

        assertTrue(encryptedPayload.isNotBlank())

        val preview = BackupExporter.prepareArchive(encryptedPayload, password)
        org.junit.Assert.assertEquals(3, preview.version)
        org.junit.Assert.assertEquals(1, preview.notificationCount)
        org.junit.Assert.assertEquals(2, preview.vipRuleCount)
        org.junit.Assert.assertEquals(1, preview.automationRuleCount)
        org.junit.Assert.assertNotNull(preview.createdAt)
        org.junit.Assert.assertEquals("test_key", BackupExporter.notificationItemsFromArchive(preview.root).single().notificationKey)

        val result = BackupExporter.decryptBackup(encryptedPayload, password)
        assertTrue(result.isSuccess)
        val json = result.getOrThrow()
        org.junit.Assert.assertEquals(3, json.getInt("version"))
        org.junit.Assert.assertEquals("notiflow-archive-v3", json.getString("format"))

        val notifs = json.getJSONArray("notifications")
        org.junit.Assert.assertEquals(1, notifs.length())
        val notifObj = notifs.getJSONObject(0)
        org.junit.Assert.assertEquals(42L, notifObj.getLong("id"))
        org.junit.Assert.assertEquals("test_key", notifObj.getString("notification_key"))
        org.junit.Assert.assertEquals("Secret Alert", notifObj.getString("title"))
        org.junit.Assert.assertEquals("OTP", notifObj.getString("category"))
        org.junit.Assert.assertTrue(notifObj.getBoolean("is_active"))

        val restored = BackupExporter.notificationItemsFromArchive(json)
        org.junit.Assert.assertEquals(1, restored.size)
        org.junit.Assert.assertEquals("test_key", restored.single().notificationKey)
        org.junit.Assert.assertEquals(true, restored.single().read)
        org.junit.Assert.assertFalse(restored.single().isActiveOnSystem)
        org.junit.Assert.assertTrue(BackupExporter.vipRulesFromArchive(json).contains("com.important.app|"))

        val vips = json.getJSONArray("vip_rules")
        org.junit.Assert.assertEquals(2, vips.length())

        val restoredRules = BackupExporter.automationRulesFromArchive(json)
        org.junit.Assert.assertEquals(1, restoredRules.size)
        org.junit.Assert.assertEquals("invoice", restoredRules.single().keyword)
        org.junit.Assert.assertEquals(
            com.premraj.notiflow.data.AutomationAction.PIN,
            restoredRules.single().action
        )
    }

    @Test
    fun testWeakPasswordIsRejected() {
        var thrown = false
        try {
            BackupExporter.createEncryptedBackup(
                notifications = emptyList(),
                vipRules = emptySet(),
                password = "short"
            )
        } catch (_: BackupExporter.WeakPasswordException) {
            thrown = true
        }
        assertTrue("Short passphrase must be rejected", thrown)
    }

    @Test
    fun testDecryptsLegacyEnvelopeWithoutHeader() {
        val plainText = """{"version":3,"format":"notiflow-archive-v3","notifications":[],"vip_rules":[]}"""
        val payload = legacyPayload(plainText)

        val result = BackupExporter.decryptBackup(payload, "LegacyPassword123")
        assertTrue(result.isSuccess)
        assertEquals(3, result.getOrThrow().getInt("version"))
    }

    @Test
    fun malformedArchiveContentsAreRejectedBeforeRestore() {
        val malformed = listOf(
            """{}""",
            """{"version":4,"notifications":[]}""",
            """{"version":"bad","notifications":[]}""",
            """{"version":3,"format":"other","notifications":[]}""",
            """{"notifications":{},"vip_rules":[]}""",
            """{"notifications":[null]}""",
            """{"notifications":[{"posted_at":0}]}""",
            """{"notifications":[{"posted_at":1,"remind_at":"tomorrow"}]}""",
            """{"notifications":[{"posted_at":1,"remind_at":1.5}]}""",
            """{"notifications":[{"posted_at":1,"updated_at":-1}]}""",
            """{"notifications":[{"posted_at":1,"state":"UNKNOWN"}]}""",
            """{"notifications":[{"posted_at":1,"priority":42}]}""",
            """{"notifications":[{"posted_at":1,"category":"UNKNOWN"}]}""",
            """{"notifications":[{"posted_at":1,"pinned":"true"}]}""",
            """{"notifications":[{"posted_at":1,"title":{"text":"hello"}}]}""",
            """{"notifications":[{"posted_at":1,"package":42}]}""",
            """{"notifications":[{"posted_at":1,"confidence":"0.9"}]}""",
            """{"notifications":[{"posted_at":1,"confidence":1e100}]}""",
            """{"notifications":[{"posted_at":1,"amount_hint":"100"}]}""",
            """{"notifications":[],"item_count":1}""",
            """{"notifications":[],"vip_rules":[null]}""",
            """{"notifications":[],"automation_rules":[{"keyword":"x","action":"UNKNOWN"}]}""",
            """{"notifications":[],"automation_rules":[{"keyword":"x","action":"HIGH_PRIORITY","enabled":"false"}]}""",
            """{"notifications":[],"automation_rules":[{"keyword":"x","action":"HIGH_PRIORITY","package":42}]}"""
        )
        malformed.forEach { json ->
            val result = BackupExporter.decryptBackup(legacyPayload(json), "LegacyPassword123")
            assertTrue("Expected rejection for $json", result.exceptionOrNull() is BackupExporter.CorruptArchiveException)
        }
    }

    @Test
    fun legacyNullTextFieldsUseDefaultsInsteadOfLiteralNull() {
        val json = """{"notifications":[{"posted_at":1,"notification_key":null,"package":null,"app_name":null,"title":null,"body":null,"sender":null}],"automation_rules":[{"id":null,"keyword":"invoice","package":null,"action":"PIN"}]}"""
        val root = BackupExporter.decryptBackup(legacyPayload(json), "LegacyPassword123").getOrThrow()
        val item = BackupExporter.notificationItemsFromArchive(root).single()
        assertEquals("unknown", item.packageName)
        assertEquals("unknown", item.appName)
        assertEquals("restored:unknown:1:0", item.notificationKey)
        assertEquals(null, item.title)
        assertEquals(null, item.body)
        assertEquals(null, item.sender)
        val rule = BackupExporter.automationRulesFromArchive(root).single()
        assertEquals("restored-rule-0", rule.id)
        assertEquals(null, rule.packageName)
    }

    private fun legacyPayload(plainText: String): String {
        val salt = ByteArray(16) { it.toByte() }
        val iv = ByteArray(12) { it.toByte() }
        val keySpec = PBEKeySpec("LegacyPassword123".toCharArray(), salt, 10_000, 256)
        val secretKey = SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(keySpec).encoded, "AES")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
        return Base64Compat.encodeToString(salt + iv + cipher.doFinal(plainText.toByteArray(Charsets.UTF_8)))
    }

    @Test
    fun testDecryptWithWrongPasswordFails() {
        val encryptedPayload = BackupExporter.createEncryptedBackup(
            notifications = emptyList(),
            vipRules = emptySet(),
            password = "CorrectPassword123"
        )

        val result = BackupExporter.decryptBackup(encryptedPayload, "WrongPassword123")
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is BackupExporter.InvalidPasswordException)
    }

    @Test
    fun testDecryptWithCorruptedPayloadFails() {
        val result = BackupExporter.decryptBackup("not-a-valid-base64-payload!!!", "anyPassword123")
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is BackupExporter.CorruptArchiveException)
    }
}

