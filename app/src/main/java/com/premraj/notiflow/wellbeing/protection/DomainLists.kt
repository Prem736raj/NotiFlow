package com.premraj.notiflow.wellbeing.protection

import android.content.Context
import android.util.AtomicFile
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import javax.net.ssl.HttpsURLConnection
import java.io.ByteArrayOutputStream

/** Sorted UTF-8 bytes plus line offsets: avoids retaining a million String objects. */
class DomainIndex private constructor(private val bytes: ByteArray, private val offsets: IntArray) {
    val size get() = offsets.size
    fun contains(domain: String): Boolean {
        val needle = domain.toByteArray(Charsets.US_ASCII)
        var low = 0; var high = offsets.lastIndex
        while (low <= high) {
            val middle = (low + high) ushr 1
            var at = offsets[middle]; var i = 0; var comparison = 0
            while (at < bytes.size && bytes[at] != 10.toByte() && bytes[at] != 13.toByte() && i < needle.size) {
                comparison = (bytes[at].toInt() and 255) - (needle[i].toInt() and 255)
                if (comparison != 0) break
                at++; i++
            }
            if (comparison == 0) {
                val ended = at == bytes.size || bytes[at] == 10.toByte() || bytes[at] == 13.toByte()
                comparison = when { ended && i == needle.size -> 0; ended -> -1; else -> 1 }
            }
            if (comparison == 0) return true
            if (comparison < 0) low = middle + 1 else high = middle - 1
        }; return false
    }
    fun blocked(domain: String) = DomainPolicy.blocked(domain, ::contains)
    companion object {
        const val MAX_BYTES = 32 * 1024 * 1024
        fun load(bytes: ByteArray): DomainIndex {
            require(bytes.size in 1..MAX_BYTES)
            var starts = IntArray(131072); var count = 0; var invalid = 0; var start = 0; var previous = ""
            for (i in 0..bytes.size) if (i == bytes.size || bytes[i] == 10.toByte()) {
                var end = i
                if (end > start && bytes[end - 1] == 13.toByte()) end--
                if (end > start && bytes[start] != '#'.code.toByte()) {
                    val value = String(bytes, start, end - start, Charsets.UTF_8)
                    if (DomainPolicy.ascii(value) != value) invalid++
                    else {
                        require(value > previous) { "Domain list must be sorted and unique" }; require(count < 1_500_000)
                        if (count == starts.size) starts = starts.copyOf(starts.size * 2)
                        starts[count++] = start; previous = value
                    }
                }; start = i + 1
            }
            require(count > 0 && invalid <= count / 100)
            return DomainIndex(bytes, starts.copyOf(count))
        }
    }
}
data class DomainListStatus(val count: Int? = null)
@Singleton
class DomainLists @Inject constructor(@ApplicationContext private val context: Context, private val settings: ProtectionSettings) {
    private val mutex = Mutex()
    @Volatile private var index: DomainIndex? = null
    val status = MutableStateFlow(DomainListStatus())
    private val file get() = AtomicFile(File(context.filesDir, "adult-domain-list.txt"))
    suspend fun current(): DomainIndex = withContext(Dispatchers.IO) {
        index?.let { return@withContext it }
        mutex.withLock {
        index ?: run {
            val cached = runCatching { file.openRead().use { input -> DomainIndex.load(readBounded(input)) } }.getOrNull()
            (cached ?: context.assets.open("protection/adult-domains.txt").use { DomainIndex.load(readBounded(it)) }).also {
                index = it; status.value = DomainListStatus(it.size)
            }
        }
    } }
    suspend fun update() = withContext(Dispatchers.IO) { mutex.withLock {
        check(settings.flow.first().updates) { "List updates are not enabled" }
        val connection = java.net.URL(UPDATE_URL).openConnection() as HttpsURLConnection
        connection.instanceFollowRedirects = false; connection.connectTimeout = 15_000; connection.readTimeout = 20_000
        try {
            check(connection.responseCode == 200)
            check(connection.contentLengthLong <= DomainIndex.MAX_BYTES)
            val bytes = connection.inputStream.use { readBounded(it) }
            check(bytes.size <= DomainIndex.MAX_BYTES)
            val next = DomainIndex.load(bytes)
            check(next.size >= 1000)
            currentCoroutineContext().ensureActive()
            check(settings.flow.first().updates) { "List update consent removed" }
            val output = file.startWrite()
            try { output.write(bytes); file.finishWrite(output) } catch (error: Exception) { file.failWrite(output); throw error }
            index = next; settings.setLong("listUpdated", System.currentTimeMillis()); status.value = DomainListStatus(next.size)
        } finally { connection.disconnect() }
    } }
    companion object {
        internal fun readBounded(input: java.io.InputStream): ByteArray {
            val output = ByteArrayOutputStream(); val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer); if (count < 0) break
                require(output.size() + count <= DomainIndex.MAX_BYTES)
                output.write(buffer, 0, count)
            }
            return output.toByteArray()
        }
        const val UPDATE_URL = "https://raw.githubusercontent.com/blocklistproject/Lists/main/alt-version/porn-nl.txt" }
}
