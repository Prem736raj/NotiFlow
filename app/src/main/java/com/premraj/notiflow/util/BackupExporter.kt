package com.premraj.notiflow.util

import android.content.Context
import com.premraj.notiflow.data.AutomationAction
import com.premraj.notiflow.data.AutomationRule
import com.premraj.notiflow.data.ExpenseTransaction
import com.premraj.notiflow.data.NotificationCategory
import com.premraj.notiflow.data.NotificationItem
import com.premraj.notiflow.data.NotificationPriority
import com.premraj.notiflow.data.NotificationState
import com.premraj.notiflow.data.UserPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.BufferedOutputStream
import java.util.Base64
import javax.crypto.CipherOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class PreparedArchive internal constructor(
    internal val root: JSONObject,
    val version: Int,
    val createdAt: Long?,
    val notificationCount: Int,
    val vipRuleCount: Int,
    val automationRuleCount: Int
)

object BackupExporter {

    private const val GCM_TAG_LENGTH = 128
    private const val IV_LENGTH = 12
    private const val SALT_LENGTH = 16
    private const val LEGACY_ITERATIONS = 10_000
    private const val ITERATIONS = 600_000
    private const val MAX_ITERATIONS = 1_000_000
    private const val KEY_LENGTH = 256
    private const val HEADER_LENGTH = 8
    // Base64 archive size, including the encrypted envelope. Limit both creation and
    // restore so this version never creates an archive it cannot read back.
    internal const val MAX_ARCHIVE_BYTES = 32 * 1024 * 1024
    private val HEADER_MAGIC = byteArrayOf('N'.code.toByte(), 'F'.code.toByte(), 'B'.code.toByte(), 2)

    fun exportExpensesToCsv(transactions: List<ExpenseTransaction>): String {
        val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val sb = StringBuilder()
        sb.append("ID,Timestamp,Type,Amount,MerchantOrParty,Category,AccountRef,BalanceAfter\n")
        transactions.forEach { t ->
            val dateStr = dateFormat.format(Date(t.timestamp))
            val safeMerchant = sanitizeCsvText(t.merchantOrParty ?: "Unknown")
            val safeAccount = sanitizeCsvText(t.accountRef ?: "")
            val balanceStr = t.balanceAfter?.toString() ?: ""
            sb.append("${t.id},\"$dateStr\",${t.transactionType.name},${t.amount},\"$safeMerchant\",${t.expenseCategory.name},\"$safeAccount\",\"$balanceStr\"\n")
        }
        return sb.toString()
    }

    private fun sanitizeCsvText(value: String): String {
        val trimmedLeading = value.dropWhile { it.isWhitespace() }
        val formulaSafe = if (
            trimmedLeading.startsWith("=") ||
            trimmedLeading.startsWith("+") ||
            trimmedLeading.startsWith("-") ||
            trimmedLeading.startsWith("@")
        ) {
            "'$value"
        } else {
            value
        }
        return formulaSafe.replace("\"", "\"\"")
    }

    const val MIN_PASSWORD_LENGTH = 12

    class WeakPasswordException(message: String = "Passphrase must be at least 12 characters long") : IllegalArgumentException(message)
    class CorruptArchiveException(message: String, cause: Throwable? = null) : IllegalArgumentException(message, cause)
    class InvalidPasswordException(message: String = "Incorrect passphrase for encrypted archive", cause: Throwable? = null) : SecurityException(message, cause)
    class ArchiveTooLargeException : IllegalArgumentException("Archive exceeds the 32 MiB limit. To create a smaller archive, reduce stored history.")

    internal fun readArchive(input: InputStream, maxBytes: Int = MAX_ARCHIVE_BYTES): String {
        require(maxBytes >= 0)
        val output = ByteArrayOutputStream(minOf(maxBytes, 8192))
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val count = input.read(buffer, 0, minOf(buffer.size.toLong(), maxBytes.toLong() - total + 1).toInt())
            if (count == -1) break
            if (count == 0) continue
            if (count > maxBytes - total) throw ArchiveTooLargeException()
            output.write(buffer, 0, count)
            total += count
        }
        return output.toString(Charsets.UTF_8.name())
    }

    fun createEncryptedBackup(
        notifications: List<NotificationItem>,
        preferences: UserPreferences,
        password: String
    ): String = createEncryptedBackup(
        notifications = notifications,
        vipRules = preferences.vipRules(),
        automationRules = preferences.automationRules(),
        password = password
    )

    fun createEncryptedBackup(
        notifications: List<NotificationItem>,
        vipRules: Set<String>,
        password: String
    ): String = createEncryptedBackup(notifications, vipRules, emptyList(), password)

    fun createEncryptedBackup(
        notifications: List<NotificationItem>,
        vipRules: Set<String>,
        automationRules: List<AutomationRule>,
        password: String
    ): String {
        if (password.length < MIN_PASSWORD_LENGTH) {
            throw WeakPasswordException("Passphrase must be at least $MIN_PASSWORD_LENGTH characters long")
        }

        val root = JSONObject()
        root.put("version", 3)
        root.put("format", "notiflow-archive-v3")
        root.put("app_version", "0.1.0")
        root.put("item_count", notifications.size)
        root.put("created_at", System.currentTimeMillis())

        val notifArray = JSONArray()
        notifications.forEach { item ->
            notifArray.put(notificationJson(item))
        }
        root.put("notifications", notifArray)

        val vipArray = JSONArray()
        vipRules.forEach { vipArray.put(it) }
        root.put("vip_rules", vipArray)

        val ruleArray = JSONArray()
        automationRules.forEach { rule ->
            ruleArray.put(JSONObject().apply {
                put("id", rule.id)
                put("keyword", rule.keyword)
                put("package", rule.packageName.orEmpty())
                put("action", rule.action.name)
                put("enabled", rule.enabled)
            })
        }
        root.put("automation_rules", ruleArray)

        val jsonString = root.toString()
        return encrypt(jsonString, password)
    }

    private fun notificationJson(item: NotificationItem) = JSONObject().apply {
        put("id", item.id)
        put("notification_key", item.notificationKey)
        put("package", item.packageName)
        put("app_name", item.appName)
        put("title", item.title.orEmpty())
        put("body", item.body.orEmpty())
        put("sender", item.sender.orEmpty())
        put("posted_at", item.postedAt)
        put("updated_at", item.updatedAt)
        put("removed_at", item.removedAt ?: JSONObject.NULL)
        put("is_active", item.isActiveOnSystem)
        put("category", item.category.name)
        put("priority", item.priority.name)
        put("confidence", item.confidence)
        put("category_overridden", item.categoryOverridden)
        put("priority_overridden", item.priorityOverridden)
        put("state", item.state.name)
        put("remind_at", item.remindAt ?: JSONObject.NULL)
        put("pinned", item.pinned)
        put("is_vip", item.isVip)
        put("read", item.read)
        put("amount_hint", item.amountHint ?: JSONObject.NULL)
        put("is_removed_by_source", item.isRemovedBySource)
    }

    fun decryptBackup(encryptedPayload: String, password: String): Result<JSONObject> = runCatching {
        if (password.isBlank()) throw WeakPasswordException("Passphrase cannot be blank")
        if (encryptedPayload.length > MAX_ARCHIVE_BYTES) throw ArchiveTooLargeException()
        val jsonString = try {
            decrypt(encryptedPayload, password)
        } catch (e: javax.crypto.AEADBadTagException) {
            throw InvalidPasswordException("Incorrect passphrase", e)
        } catch (e: javax.crypto.BadPaddingException) {
            throw InvalidPasswordException("Incorrect passphrase", e)
        } catch (e: IllegalArgumentException) {
            throw CorruptArchiveException("Invalid or malformed archive payload", e)
        } catch (t: Throwable) {
            throw CorruptArchiveException("Failed to decrypt archive", t)
        }

        try {
            val root = JSONObject(jsonString)
            validateArchive(root)
            root
        } catch (e: org.json.JSONException) {
            throw CorruptArchiveException("Malformed JSON in decrypted archive", e)
        }
    }

    /** Decrypt and validate once; the confirmed restore uses these exact contents. */
    fun prepareArchive(encryptedPayload: String, password: String): PreparedArchive {
        val root = decryptBackup(encryptedPayload, password).getOrThrow()
        return PreparedArchive(
            root = root,
            version = root.optInt("version", 1),
            createdAt = (root.opt("created_at") as? Number)?.toLong()?.takeIf { it > 0L },
            notificationCount = root.getJSONArray("notifications").length(),
            vipRuleCount = root.optJSONArray("vip_rules")?.length() ?: 0,
            automationRuleCount = root.optJSONArray("automation_rules")?.length() ?: 0
        )
    }

    private fun validateArchive(root: JSONObject) {
        fun invalid(): Nothing = throw CorruptArchiveException("Archive contents are invalid or incomplete")
        fun optionalTimestamp(item: JSONObject, key: String) {
            if (!item.has(key) || item.isNull(key)) return
            val value = item.opt(key) as? Number ?: invalid()
            val number = value.toDouble()
            if (!number.isFinite() || number < 1.0 || number >= Long.MAX_VALUE.toDouble() ||
                number != value.toLong().toDouble()
            ) invalid()
        }
        fun optionalBoolean(item: JSONObject, key: String) {
            if (item.has(key) && !item.isNull(key) && item.opt(key) !is Boolean) invalid()
        }
        fun optionalString(item: JSONObject, key: String) {
            if (item.has(key) && !item.isNull(key) && item.opt(key) !is String) invalid()
        }
        fun optionalNumber(item: JSONObject, key: String, fitsFloat: Boolean = false) {
            if (!item.has(key) || item.isNull(key)) return
            val value = (item.opt(key) as? Number)?.toDouble() ?: invalid()
            if (!value.isFinite() || (fitsFloat && !value.toFloat().isFinite())) invalid()
        }
        val versionValue = if (root.has("version")) root.opt("version") else 1
        val version = (versionValue as? Number)?.toDouble() ?: invalid()
        if (version !in 1.0..3.0 || version % 1.0 != 0.0) invalid()
        if (version == 3.0 && root.has("format") && root.opt("format") != "notiflow-archive-v3") invalid()

        val notifications = root.optJSONArray("notifications") ?: invalid()
        if (root.has("item_count")) {
            val count = (root.opt("item_count") as? Number)?.toDouble() ?: invalid()
            if (count != notifications.length().toDouble()) invalid()
        }
        for (index in 0 until notifications.length()) {
            val item = notifications.optJSONObject(index) ?: invalid()
            val posted = item.opt("posted_at") as? Number ?: invalid()
            if (!posted.toDouble().isFinite() || posted.toDouble() >= Long.MAX_VALUE.toDouble() ||
                posted.toLong() <= 0 || posted.toDouble() != posted.toLong().toDouble()
            ) invalid()
            listOf("updated_at", "removed_at", "remind_at").forEach { optionalTimestamp(item, it) }
            listOf("notification_key", "package", "app_name", "title", "body", "sender")
                .forEach { optionalString(item, it) }
            optionalNumber(item, "confidence", fitsFloat = true)
            optionalNumber(item, "amount_hint")
            listOf("category_overridden", "priority_overridden", "pinned", "is_vip", "read", "is_removed_by_source")
                .forEach { optionalBoolean(item, it) }
            if (item.has("state") && !item.isNull("state") &&
                enumOrNull<NotificationState>(item.opt("state") as? String) == null) invalid()
            if (item.has("priority") && !item.isNull("priority") &&
                enumOrNull<NotificationPriority>(item.opt("priority") as? String) == null) invalid()
            if (item.has("category") && !item.isNull("category") &&
                enumOrNull<NotificationCategory>(item.opt("category") as? String) == null) invalid()
        }
        if (root.has("vip_rules")) {
            val rules = root.optJSONArray("vip_rules") ?: invalid()
            for (index in 0 until rules.length()) {
                if ((rules.opt(index) as? String).isNullOrBlank()) invalid()
            }
        }
        if (root.has("automation_rules")) {
            val rules = root.optJSONArray("automation_rules") ?: invalid()
            for (index in 0 until rules.length()) {
                val rule = rules.optJSONObject(index) ?: invalid()
                if ((rule.opt("keyword") as? String).isNullOrBlank() ||
                    enumOrNull<AutomationAction>(rule.opt("action") as? String) == null
                ) invalid()
                optionalBoolean(rule, "enabled")
                listOf("id", "package").forEach { optionalString(rule, it) }
            }
        }
    }

    fun notificationItemsFromArchive(root: JSONObject): List<NotificationItem> {
        val array = root.optJSONArray("notifications") ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val obj = array.optJSONObject(index) ?: continue
                val packageName = obj.optionalText("package") ?: "unknown"
                val postedAt = obj.optLong("posted_at", 0L).takeIf { it > 0L } ?: continue
                val key = obj.optionalText("notification_key") ?: run {
                    "restored:$packageName:$postedAt:$index"
                }
                add(
                    NotificationItem(
                        id = 0L,
                        notificationKey = key,
                        packageName = packageName,
                        appName = obj.optionalText("app_name") ?: packageName,
                        title = obj.optionalText("title"),
                        body = obj.optionalText("body"),
                        sender = obj.optionalText("sender"),
                        postedAt = postedAt,
                        updatedAt = obj.optLong("updated_at", postedAt),
                        removedAt = obj.nullableLong("removed_at"),
                        isActiveOnSystem = false,
                        category = enumOrNull<NotificationCategory>(obj.optString("category"))
                            ?: NotificationCategory.OTHER,
                        priority = enumOrNull<NotificationPriority>(obj.optString("priority"))
                            ?: NotificationPriority.NORMAL,
                        confidence = obj.optDouble("confidence", 0.0).toFloat(),
                        categoryOverridden = obj.optBoolean("category_overridden", false),
                        priorityOverridden = obj.optBoolean("priority_overridden", false),
                        state = enumOrNull<NotificationState>(obj.optString("state"))
                            ?: NotificationState.ARCHIVED,
                        remindAt = obj.nullableLong("remind_at"),
                        pinned = obj.optBoolean("pinned", false),
                        isVip = obj.optBoolean("is_vip", false),
                        read = obj.optBoolean("read", true),
                        amountHint = obj.nullableDouble("amount_hint"),
                        isRemovedBySource = obj.optBoolean("is_removed_by_source", false)
                    )
                )
            }
        }
    }

    fun vipRulesFromArchive(root: JSONObject): Set<String> {
        val array = root.optJSONArray("vip_rules") ?: return emptySet()
        return buildSet {
            for (index in 0 until array.length()) {
                array.optString(index).takeIf { it.isNotBlank() }?.let(::add)
            }
        }
    }

    fun automationRulesFromArchive(root: JSONObject): List<AutomationRule> {
        val array = root.optJSONArray("automation_rules") ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val obj = array.optJSONObject(index) ?: continue
                val keyword = obj.optString("keyword").trim().takeIf { it.isNotBlank() } ?: continue
                val action = runCatching {
                    AutomationAction.valueOf(obj.optString("action"))
                }.getOrNull() ?: continue
                add(
                    AutomationRule(
                        id = obj.optionalText("id")
                            ?: "restored-rule-$index",
                        keyword = keyword,
                        packageName = obj.optionalText("package"),
                        action = action,
                        enabled = obj.optBoolean("enabled", true)
                    )
                )
            }
        }
    }

    private inline fun <reified T : Enum<T>> enumOrNull(value: String?): T? =
        value?.takeIf { it.isNotBlank() }?.let { runCatching { enumValueOf<T>(it) }.getOrNull() }

    private fun JSONObject.optionalText(key: String): String? =
        (opt(key) as? String)?.takeIf { it.isNotBlank() }

    private fun JSONObject.nullableLong(key: String): Long? =
        if (isNull(key)) null else optLong(key)

    private fun JSONObject.nullableDouble(key: String): Double? =
        if (isNull(key)) null else optDouble(key)

    fun writeEncryptedBackupToFile(
        context: Context,
        encryptedPayload: String,
        fileName: String = "notiflow-backup-${System.currentTimeMillis()}.enc"
    ): File {
        val backupsDir = File(context.cacheDir, "backups").apply { mkdirs() }
        val backupFile = File(backupsDir, fileName)
        backupFile.writeText(encryptedPayload, Charsets.UTF_8)
        return backupFile
    }

    fun createEncryptedBackupFile(
        context: Context,
        notifications: List<NotificationItem>,
        preferences: UserPreferences,
        password: String,
        fileName: String = "notiflow-backup-${System.currentTimeMillis()}.enc"
    ): File {
        val encrypted = createEncryptedBackup(notifications, preferences, password)
        return writeEncryptedBackupToFile(context, encrypted, fileName)
    }

    /** Write the v3 JSON directly through AES-GCM and Base64; never stage plaintext on disk. */
    internal fun writeStreamingBackup(
        file: File,
        notifications: Sequence<NotificationItem>,
        notificationCount: Int,
        vipRules: Set<String>,
        automationRules: List<AutomationRule>,
        password: String,
        maxBytes: Int = MAX_ARCHIVE_BYTES
    ) {
        try {
            if (password.length < MIN_PASSWORD_LENGTH) throw WeakPasswordException()
            require(notificationCount >= 0 && maxBytes >= 0)
            val salt = ByteArray(SALT_LENGTH).also { SecureRandom().nextBytes(it) }
            val iv = ByteArray(IV_LENGTH).also { SecureRandom().nextBytes(it) }
            val keySpec = PBEKeySpec(password.toCharArray(), salt, ITERATIONS, KEY_LENGTH)
            val key = try {
                SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(keySpec).encoded, "AES")
            } finally {
                keySpec.clearPassword()
            }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH, iv))
            }
            BufferedOutputStream(file.outputStream()).use { raw ->
                val limited = object : OutputStream() {
                    private var written = 0L
                    override fun write(value: Int) {
                        if (written + 1 > maxBytes) throw ArchiveTooLargeException()
                        raw.write(value)
                        written++
                    }
                    override fun write(bytes: ByteArray, offset: Int, length: Int) {
                        if (written + length > maxBytes) throw ArchiveTooLargeException()
                        raw.write(bytes, offset, length)
                        written += length
                    }
                    override fun flush() = raw.flush()
                }
                Base64.getEncoder().wrap(limited).use { encoded ->
                    encoded.write(HEADER_MAGIC)
                    encoded.write(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(ITERATIONS).array())
                    encoded.write(salt)
                    encoded.write(iv)
                    CipherOutputStream(encoded, cipher).bufferedWriter(Charsets.UTF_8).use { writer ->
                        writer.write("{\"version\":3,\"format\":\"notiflow-archive-v3\",\"app_version\":\"0.1.0\",\"item_count\":$notificationCount,\"created_at\":${System.currentTimeMillis()},\"notifications\":[")
                        var count = 0
                        for (item in notifications) {
                            if (count++ > 0) writer.write(",")
                            writer.write(notificationJson(item).toString())
                        }
                        check(count == notificationCount) { "Notification snapshot changed during export" }
                        writer.write("],\"vip_rules\":")
                        writer.write(JSONArray(vipRules.toList()).toString())
                        writer.write(",\"automation_rules\":")
                        val rules = JSONArray()
                        automationRules.forEach { rule ->
                            rules.put(JSONObject().apply {
                                put("id", rule.id)
                                put("keyword", rule.keyword)
                                put("package", rule.packageName.orEmpty())
                                put("action", rule.action.name)
                                put("enabled", rule.enabled)
                            })
                        }
                        writer.write(rules.toString())
                        writer.write("}")
                    }
                }
            }
        } catch (failure: Throwable) {
            file.delete()
            throw failure
        }
    }

    private fun encrypt(plainText: String, password: String): String {
        val plainBytes = plainText.toByteArray(Charsets.UTF_8)
        val envelopeBytes = HEADER_LENGTH.toLong() + SALT_LENGTH + IV_LENGTH + plainBytes.size + GCM_TAG_LENGTH / 8
        if (((envelopeBytes + 2) / 3) * 4 > MAX_ARCHIVE_BYTES) throw ArchiveTooLargeException()
        val salt = ByteArray(SALT_LENGTH).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(IV_LENGTH).also { SecureRandom().nextBytes(it) }

        val keySpec = PBEKeySpec(password.toCharArray(), salt, ITERATIONS, KEY_LENGTH)
        val keyFactory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val secretKey = SecretKeySpec(keyFactory.generateSecret(keySpec).encoded, "AES")

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH, iv))
        val cipherText = cipher.doFinal(plainBytes)

        val combined = ByteArray(HEADER_LENGTH + salt.size + iv.size + cipherText.size)
        System.arraycopy(HEADER_MAGIC, 0, combined, 0, HEADER_MAGIC.size)
        ByteBuffer.wrap(combined, HEADER_MAGIC.size, 4)
            .order(ByteOrder.BIG_ENDIAN)
            .putInt(ITERATIONS)
        val offset = HEADER_LENGTH
        System.arraycopy(salt, 0, combined, offset, salt.size)
        System.arraycopy(iv, 0, combined, offset + salt.size, iv.size)
        System.arraycopy(cipherText, 0, combined, offset + salt.size + iv.size, cipherText.size)

        return Base64Compat.encodeToString(combined)
    }

    private fun decrypt(encryptedBase64: String, password: String): String {
        val combined = Base64Compat.decode(encryptedBase64)
        val hasHeader = combined.size >= HEADER_LENGTH &&
            HEADER_MAGIC.indices.all { combined[it] == HEADER_MAGIC[it] }
        val iterations = if (hasHeader) {
            ByteBuffer.wrap(combined, HEADER_MAGIC.size, 4).order(ByteOrder.BIG_ENDIAN).int
                .also { require(it in LEGACY_ITERATIONS..MAX_ITERATIONS) { "Invalid key derivation cost" } }
        } else {
            LEGACY_ITERATIONS
        }
        val offset = if (hasHeader) HEADER_LENGTH else 0
        if (combined.size < offset + SALT_LENGTH + IV_LENGTH) {
            throw IllegalArgumentException("Invalid payload length")
        }

        val salt = ByteArray(SALT_LENGTH)
        val iv = ByteArray(IV_LENGTH)
        val cipherText = ByteArray(combined.size - offset - SALT_LENGTH - IV_LENGTH)

        System.arraycopy(combined, offset, salt, 0, SALT_LENGTH)
        System.arraycopy(combined, offset + SALT_LENGTH, iv, 0, IV_LENGTH)
        System.arraycopy(combined, offset + SALT_LENGTH + IV_LENGTH, cipherText, 0, cipherText.size)

        val keySpec = PBEKeySpec(password.toCharArray(), salt, iterations, KEY_LENGTH)
        val keyFactory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val secretKey = SecretKeySpec(keyFactory.generateSecret(keySpec).encoded, "AES")

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH, iv))
        val decrypted = cipher.doFinal(cipherText)

        return String(decrypted, Charsets.UTF_8)
    }
}

