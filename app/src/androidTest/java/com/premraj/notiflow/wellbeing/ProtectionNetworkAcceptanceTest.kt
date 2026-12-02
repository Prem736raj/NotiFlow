package com.premraj.notiflow.wellbeing

import android.content.Context
import android.content.ContextWrapper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.premraj.notiflow.OptInInstrumentationTest
import com.premraj.notiflow.wellbeing.protection.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@OptInInstrumentationTest
@RunWith(AndroidJUnit4::class)
class ProtectionNetworkAcceptanceTest {
    @Test fun realAuthenticatedResolverReturnsBothAddressFamiliesWithoutChangingVpnSettings() = runBlocking {
        assumeTrue("Explicit live network opt-in", InstrumentationRegistry.getArguments().getString("protectionNetworkProbe") == "true")
        withContext(Dispatchers.IO) {
            // Does not establish a VPN or grant any permission; tests the production TLS client directly.
            val resolver = TlsDnsResolver(protectSocket = { true })
            try {
                for (type in listOf(1, 28)) {
                    val query = DnsProtocol.query("example.com", type, 0x2300 + type)
                    val response = resolver.exchange(query)
                    assertTrue(DnsProtocol.matchesResponse(query, response))
                    assertEquals(0, DnsProtocol.u16(response, 2) and 15)
                    assertTrue(DnsProtocol.addresses(response).any { it.size == if (type == 1) 4 else 16 })
                }
            } finally { resolver.close() }
        }
    }
    @Test fun realAnonymousUpdateValidatesAtomicallyAndReloadsWithoutChangingUserList() = runBlocking {
        assumeTrue("Explicit public list download opt-in", InstrumentationRegistry.getArguments().getString("protectionUpdateProbe") == "true")
        val base = ApplicationProvider.getApplicationContext<Context>()
        val directory = File(base.cacheDir, "network-list-${UUID.randomUUID()}").apply { check(mkdirs()) }
        val context = object : ContextWrapper(base) { override fun getFilesDir() = directory }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val file = File(directory, "test.preferences_pb")
        val settings = ProtectionSettings(PreferenceDataStoreFactory.create(scope = scope, produceFile = { file }))
        try {
            val lists = DomainLists(context, settings)
            val bundled = lists.current()
            assertTrue(bundled.size >= 1000)
            assertThrows(IllegalStateException::class.java) { runBlocking { lists.update() } }
            settings.set("updates", true)
            lists.update()
            assertTrue(settings.flow.first().listUpdatedAt > 0)
            val updated = lists.current()
            assertTrue(updated.size >= 1000)
            assertTrue(updated.blocked("pornhub.com")) // local membership only; no request to this domain
            assertFalse(updated.blocked("example.com"))
            val reloaded = DomainLists(context, settings).current()
            assertEquals(updated.size, reloaded.size)
            assertTrue(reloaded.blocked("pornhub.com"))
            settings.set("updates", false)
            assertThrows(IllegalStateException::class.java) { runBlocking { lists.update() } }
            assertEquals(updated.size, lists.current().size)
        } finally {
            scope.coroutineContext[Job]!!.cancelAndJoin()
            check(directory.parentFile?.canonicalFile == base.cacheDir.canonicalFile)
            directory.deleteRecursively()
        }
    }
}
