package com.premraj.notiflow.wellbeing.protection

import android.content.Context
import android.security.keystore.*
import android.util.Base64
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.URI
import java.security.*
import javax.crypto.*
import javax.crypto.spec.*

private val Context.protectionPrefs by preferencesDataStore("protection")
data class ProtectionOptions(val vpn: Boolean = false, val browser: Boolean = false,
    val safeSearch: Boolean = true, val keywords: Boolean = true, val updates: Boolean = false,
    val pinSet: Boolean = false, val stopReadyAt: Long = 0, val partner: Boolean = false,
    val webhookSet: Boolean = false, val listUpdatedAt: Long = 0, val cleanSince: Long = 0,
    val heartbeat: Long = 0, val delivery: String = "No partner event sent")
object PinHash {
    private const val ITERATIONS = 210_000
    fun create(pin: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin, salt, ITERATIONS, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() }
    }
    fun matches(pin: CharArray, salt: ByteArray, expected: ByteArray) = MessageDigest.isEqual(create(pin, salt), expected)
}
object WebhookPolicy {
    fun valid(url: String): Boolean = runCatching { URI(url).let {
        it.scheme == "https" && !it.host.isNullOrBlank() && it.userInfo == null && it.fragment == null && url.length <= 4096
    } }.getOrDefault(false)
    // No component, timestamp, identity or correlation identifier leaves the device.
    fun payload(): String = "{\"event\":\"protection_disabled\"}"
    fun eligible(createdAt: Long, now: Long, attempts: Int) =
        createdAt > 0 && now - createdAt in 0 until 86_400_000L && attempts in 0..4
    fun retryable(code: Int) = code == 408 || code == 429 || code in 500..599
}
/** Only the user-supplied endpoint is encrypted; no browsing data enters these preferences. */
object EndpointVault {
    private fun key(): javax.crypto.SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey("protection_webhook", null) as? javax.crypto.SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("protection_webhook", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    @Synchronized fun encrypt(value: String): String = Cipher.getInstance("AES/GCM/NoPadding").run {
        init(Cipher.ENCRYPT_MODE, key()); Base64.encodeToString(iv + doFinal(value.toByteArray()), Base64.NO_WRAP)
    }
    @Synchronized fun decrypt(value: String): String = Cipher.getInstance("AES/GCM/NoPadding").run {
        val bytes = Base64.decode(value, Base64.NO_WRAP); require(bytes.size > 28)
        init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        String(doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8)
    }
}
@Singleton
class ProtectionSettings(private val store: androidx.datastore.core.DataStore<Preferences>) {
    private val partnerGate = Mutex()
    @Inject constructor(@ApplicationContext context: Context) : this(context.protectionPrefs)
    private fun b(key: String) = booleanPreferencesKey(key)
    private fun l(key: String) = longPreferencesKey(key)
    private fun s(key: String) = stringPreferencesKey(key)
    val flow = store.data.map { p -> ProtectionOptions(p[b("vpn")] == true, p[b("browser")] == true,
        p[b("safeSearch")] != false, p[b("keywords")] != false, p[b("updates")] == true, p[s("pinHash")] != null,
        p[l("stopReady")] ?: 0, p[b("partner")] == true && p[s("partnerGeneration")] != null, p[s("endpoint")] != null, p[l("listUpdated")] ?: 0,
        p[l("cleanSince")] ?: 0, p[l("heartbeat")] ?: 0, p[s("delivery")] ?: "No partner event sent") }
    suspend fun set(key: String, value: Boolean) { store.edit { it[b(key)] = value } }
    suspend fun setLong(key: String, value: Long) { store.edit { it[l(key)] = value } }
    suspend fun delivery(value: String) { store.edit { it[s("delivery")] = value } }
    suspend fun markDisabled(component: String): Boolean {
        var changed = false
        store.edit { p -> if (p[b("alerted:$component")] != true) { p[b("alerted:$component")] = true; changed = true } }
        return changed
    }
    suspend fun rearmDisabled(component: String) { set("alerted:$component", false) }
    suspend fun heartbeat(healthy: Boolean, now: Long) {
        store.edit { p ->
            val last = p[l("heartbeat")] ?: 0
            if (!healthy) p[l("cleanSince")] = 0
            else if ((p[l("cleanSince")] ?: 0) == 0L || now - last !in 0..90_000) p[l("cleanSince")] = now
            p[l("heartbeat")] = now
        }
    }
    suspend fun setEndpoint(url: String) = withContext(Dispatchers.IO) { partnerGate.withLock {
        require(WebhookPolicy.valid(url))
        val encrypted = EndpointVault.encrypt(url)
        store.edit { it[s("endpoint")] = encrypted; it[b("partner")] = true
            it[s("partnerGeneration")] = java.util.UUID.randomUUID().toString() }
    } }
    suspend fun removeEndpoint() = partnerGate.withLock {
        store.edit { it.remove(s("endpoint")); it.remove(s("partnerGeneration")); it[b("partner")] = false }
    }
    suspend fun partnerGeneration(): String? = store.data.first().let {
        if (it[b("partner")] == true) it[s("partnerGeneration")] else null
    }
    /** Opt-out/reconfiguration waits for an already-started send; no later send uses old consent. */
    suspend fun <T> withPartnerEndpoint(generation: String?, send: suspend (String) -> T): T? = partnerGate.withLock {
        val p = store.data.first()
        if (generation == null || p[b("partner")] != true || p[s("partnerGeneration")] != generation) return@withLock null
        val endpoint = p[s("endpoint")]?.let { EndpointVault.decrypt(it) } ?: return@withLock null
        check(WebhookPolicy.valid(endpoint))
        send(endpoint)
    }
    suspend fun endpoint(): String? = withContext(Dispatchers.IO) {
        store.data.first()[s("endpoint")]?.let { EndpointVault.decrypt(it) }
    }
    suspend fun setInitialPin(pin: CharArray) = withContext(Dispatchers.Default) {
        try {
            require(pin.size in 6..12 && pin.all(Char::isDigit))
            val salt = ByteArray(32).also { SecureRandom().nextBytes(it) }; val hash = PinHash.create(pin, salt)
            store.edit { p ->
                check(p[s("pinHash")] == null) { "PIN already configured" }
                p[s("salt")] = Base64.encodeToString(salt, Base64.NO_WRAP); p[s("pinHash")] = Base64.encodeToString(hash, Base64.NO_WRAP)
            }
        } finally { pin.fill('\u0000') }
    }
    suspend fun requestStop(now: Long = System.currentTimeMillis()) {
        store.edit { p -> if ((p[l("stopReady")] ?: 0) == 0L) p[l("stopReady")] = now + 60_000 }
    }
    /** Timer and PIN checked in the same edit; failed guesses lock for 30 seconds. */
    suspend fun authorizeStop(pin: CharArray, now: Long = System.currentTimeMillis()): Boolean = withContext(Dispatchers.Default) {
        var allowed = false
        try { store.edit { p ->
            val ready = p[l("stopReady")] ?: 0
            if (ready == 0L || now < ready || now < (p[l("lockedUntil")] ?: 0)) return@edit
            val expected = p[s("pinHash")]
            val correct = expected == null || PinHash.matches(pin, Base64.decode(p[s("salt")], Base64.NO_WRAP), Base64.decode(expected, Base64.NO_WRAP))
            if (correct) {
                p[b("vpn")] = false; p[b("browser")] = false; p[l("stopReady")] = 0; p[l("cleanSince")] = 0
                p[intPreferencesKey("failures")] = 0; allowed = true
            } else {
                val failures = (p[intPreferencesKey("failures")] ?: 0) + 1
                p[intPreferencesKey("failures")] = failures % 5
                if (failures >= 5) p[l("lockedUntil")] = now + 30_000
            }
        }; allowed } finally { pin.fill('\u0000') }
    }
}
