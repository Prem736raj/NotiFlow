package com.premraj.notiflow.wellbeing

import android.content.*
import android.app.UiAutomation
import android.os.ParcelFileDescriptor
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.premraj.notiflow.MainActivity
import com.premraj.notiflow.wellbeing.data.*
import com.premraj.notiflow.wellbeing.protection.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.*
import java.net.*
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProtectionInstrumentedTest {
    @Test fun disableAlertsRearmForEveryEnabledSession() = runBlocking {
        isolated { settings, _ ->
            for (component in listOf("vpn", "browser", "admin")) {
                repeat(2) {
                    settings.rearmDisabled(component)
                    assertTrue(settings.markDisabled(component))
                    assertFalse(settings.markDisabled(component))
                }
            }
        }
    }
    @Test fun blockedCountSurvivesDatabaseReopenWithoutStoringAddress() = runBlocking {
        isolated { settings, _ ->
            val name = "protection-count-${UUID.randomUUID()}.db"
            var db = Room.databaseBuilder(context, WellbeingDatabase::class.java, name).build()
            try {
                BlockRepository(db, settings).record("DNS", "private-address.example", 1000)
                db.close()
                db = Room.databaseBuilder(context, WellbeingDatabase::class.java, name).build()
                assertEquals(1L, db.blocks().history().first().sumOf { it.count })
                db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(FULL)").close()
                assertFalse(String(context.getDatabasePath(name).readBytes(), Charsets.ISO_8859_1).contains("private-address.example"))
            } finally { db.close(); context.deleteDatabase(name) }
        }
    }
    @Test fun partnerConsentGenerationInvalidatesReplacementAndRemovalWithoutSending() = runBlocking {
        isolated { settings, _ ->
            var sends = 0
            assertNull(settings.partnerGeneration())
            settings.setEndpoint("https://partner.example/first")
            val first = settings.partnerGeneration()!!
            settings.setEndpoint("https://partner.example/second")
            assertNotEquals(first, settings.partnerGeneration())
            assertNull(settings.withPartnerEndpoint(first) { sends++ })
            assertNull(settings.withPartnerEndpoint(null) { sends++ }) // Old-version queued work.
            val second = settings.partnerGeneration()!!
            assertEquals("https://partner.example/second", settings.withPartnerEndpoint(second) { it })
            settings.removeEndpoint()
            assertNull(settings.withPartnerEndpoint(second) { sends++ })
            assertEquals(0, sends)
        }
    }
    @Test fun removingConsentWaitsForStartedDeliveryAndPreventsLaterSends() = runBlocking {
        isolated { settings, _ ->
            settings.setEndpoint("https://partner.example/fixture")
            val generation = settings.partnerGeneration()!!
            val started = CompletableDeferred<Unit>(); val finish = CompletableDeferred<Unit>()
            val sending = launch { settings.withPartnerEndpoint(generation) { started.complete(Unit); finish.await() } }
            started.await()
            val removing = launch { settings.removeEndpoint() }
            yield(); assertFalse(removing.isCompleted)
            finish.complete(Unit); sending.join(); removing.join()
            assertNull(settings.withPartnerEndpoint(generation) { fail("Consent removed") })
        }
    }
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private suspend fun isolated(body: suspend (ProtectionSettings, File) -> Unit) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val file = File(context.cacheDir, "protection-${UUID.randomUUID()}.preferences_pb")
        val store = PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })
        try { body(ProtectionSettings(store), file) } finally { scope.coroutineContext[Job]!!.cancelAndJoin(); file.delete() }
    }
    @Test fun countSchemaNeverStoresAddressesAndDeduplicatesAcrossLayers() = runBlocking {
        isolated { settings, _ ->
            val db = Room.inMemoryDatabaseBuilder(context, WellbeingDatabase::class.java).build()
            try {
                val repo = BlockRepository(db, settings)
                repo.record("DNS", "blocked.private.example", 1000)
                repo.record("BROWSER", "blocked.private.example", 2000)
                repo.record("DNS", "other.private.example", 3000)
                repo.record("BROWSER", "blocked.private.example", 12_001)
                assertEquals(3L, db.blocks().history().first().sumOf { it.count })
                db.openHelper.readableDatabase.query("PRAGMA table_info(blocks)").use { cursor ->
                    val columns = mutableSetOf<String>(); while (cursor.moveToNext()) columns += cursor.getString(1)
                    assertEquals(setOf("day", "reason", "count"), columns)
                }
                repo.clear(); assertTrue(db.blocks().history().first().isEmpty())
            } finally { db.close() }
        }
    }
    @Test fun pinDelayLockoutAndEncryptedEndpointPersistWithoutPlaintext() = runBlocking {
        isolated { settings, file ->
            settings.setInitialPin("739204".toCharArray()); settings.set("vpn", true)
            settings.requestStop(1000)
            assertFalse(settings.authorizeStop("739204".toCharArray(), 60_999))
            repeat(5) { assertFalse(settings.authorizeStop("111111".toCharArray(), 61_000)) }
            assertFalse(settings.authorizeStop("739204".toCharArray(), 90_999))
            assertTrue(settings.authorizeStop("739204".toCharArray(), 91_000))
            assertFalse(settings.flow.first().vpn)
            val endpoint = "https://partner.example/hooks/private-secret"
            settings.setEndpoint(endpoint); assertEquals(endpoint, settings.endpoint())
            assertFalse(String(file.readBytes(), Charsets.ISO_8859_1).contains("private-secret"))
            assertFalse(String(file.readBytes(), Charsets.ISO_8859_1).contains("739204"))
            assertTrue(settings.markDisabled("vpn")); assertFalse(settings.markDisabled("vpn"))
            settings.removeEndpoint(); assertNull(settings.endpoint()); assertFalse(settings.flow.first().partner)
        }
    }
    @Test fun actualVpnReturnsBlockedDnsForUdpAndTcpWithoutOpeningAdultContent() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).bufferedReader().use { it.readText().trim() }
        val settings = ProtectionSettings(context); val old = settings.flow.first()
        val graph = dagger.hilt.android.EntryPointAccessors.fromApplication(context, WellbeingEntryPoint::class.java)
        val domain = "pornhub.com" // DNS only: NXDOMAIN is expected; no adult page/content is requested.
        assertTrue(graph.domainLists().current().blocked(domain))
        val mode = shell("appops get ${context.packageName} ACTIVATE_VPN")
        val restore = when { mode.contains("allow") -> "allow"; mode.contains("ignore") -> "ignore"; mode.contains("deny") -> "deny"; else -> "default" }
        val activity = ActivityScenario.launch(MainActivity::class.java)
        try {
            shell("appops set ${context.packageName} ACTIVATE_VPN allow")
            settings.set("vpn", true)
            ContextCompat.startForegroundService(context, Intent(context, LocalDnsVpnService::class.java))
            withTimeout(45_000) { while (!LocalDnsVpnService.running.value) delay(100) }
            // establish() returns before ConnectivityService has published the VPN as this UID's network.
            val connectivity = context.getSystemService(android.net.ConnectivityManager::class.java)
            withTimeout(10_000) {
                while (connectivity.getNetworkCapabilities(connectivity.activeNetwork)
                        ?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) != true) delay(100)
            }
            val vpnNetwork = requireNotNull(connectivity.activeNetwork)
            withContext(Dispatchers.IO) {
                val query = DnsProtocol.query(domain, 1, 0x1234)
                DatagramSocket().use { socket ->
                    // Pin test sockets to the published VPN; Android may still cache the old default
                    // for newly created raw sockets immediately after a network transition.
                    vpnNetwork.bindSocket(socket)
                    socket.soTimeout = 2000
                    val response = DatagramPacket(ByteArray(4096), 4096)
                    var received = false
                    // UDP is lossy, particularly while Android finishes installing VPN routing rules.
                    // Retry as a system resolver does; every received reply must still be a local denial.
                    for (attempt in 1..5) {
                        socket.send(DatagramPacket(query, query.size, InetAddress.getByName("10.111.0.2"), 53))
                        try { socket.receive(response); received = true; break }
                        catch (_: SocketTimeoutException) { }
                    }
                    assertTrue("UDP denial timed out: received=${LocalDnsVpnService.receivedDns.get()}, blocked=${LocalDnsVpnService.blockedDns.get()}, status=${LocalDnsVpnService.status.value}", received)
                    assertEquals(3, DnsProtocol.u16(response.data, 2) and 15)
                    assertEquals(0x1234, DnsProtocol.u16(response.data, 0))
                }
                Socket().use { socket ->
                    vpnNetwork.bindSocket(socket)
                    socket.connect(InetSocketAddress("10.111.0.2", 53), 10_000); socket.soTimeout = 10_000
                    val output = DataOutputStream(socket.getOutputStream()); output.writeShort(query.size); output.write(query); output.flush()
                    val input = DataInputStream(socket.getInputStream()); val length = input.readUnsignedShort()
                    val response = ByteArray(length); input.readFully(response)
                    assertEquals(3, DnsProtocol.u16(response, 2) and 15)
                    assertEquals(0x1234, DnsProtocol.u16(response, 0))
                }
                val beforeSystemQuery = LocalDnsVpnService.blockedDns.get()
                assertThrows(UnknownHostException::class.java) {
                    // Exercise ordinary Android system DNS as well as the explicitly bound wire sockets.
                    InetAddress.getAllByName("system-probe-${System.nanoTime()}.$domain")
                }
                withTimeout(10_000) { while (LocalDnsVpnService.blockedDns.get() <= beforeSystemQuery) delay(100) }
                if (InstrumentationRegistry.getArguments().getString("protectionNetworkProbe") == "true") {
                    val failures = mutableListOf<String>()
                    for (type in listOf(1, 28)) for (transport in listOf("UDP", "TCP")) {
                        val allowed = DnsProtocol.query("example.com", type, 0x1235 + type)
                        runCatching {
                            val response = if (transport == "UDP") DatagramSocket().use { socket ->
                                vpnNetwork.bindSocket(socket); socket.soTimeout = 15_000
                                socket.send(DatagramPacket(allowed, allowed.size, InetAddress.getByName("10.111.0.2"), 53))
                                val packet = DatagramPacket(ByteArray(4096), 4096); socket.receive(packet)
                                packet.data.copyOf(packet.length)
                            } else Socket().use { socket ->
                                vpnNetwork.bindSocket(socket); socket.soTimeout = 15_000
                                socket.connect(InetSocketAddress("10.111.0.2", 53), 5000)
                                DataOutputStream(socket.getOutputStream()).apply { writeShort(allowed.size); write(allowed); flush() }
                                val input = DataInputStream(socket.getInputStream())
                                val length = input.readUnsignedShort(); assertTrue(length in 12..65535)
                                ByteArray(length).also { input.readFully(it) }
                            }
                            assertTrue("Question/transaction must match", DnsProtocol.matchesResponse(allowed, response))
                            assertEquals("Allowed DNS must resolve through authenticated TLS", 0, DnsProtocol.u16(response, 2) and 15)
                            assertTrue("Address family must match", DnsProtocol.addresses(response).any { it.size == if (type == 1) 4 else 16 })
                        }.onFailure { failures += "$transport type=$type: ${it.javaClass.simpleName}: ${it.message}; status=${LocalDnsVpnService.status.value}" }
                    }
                    assertTrue("Authenticated live resolver failures: ${failures.joinToString(" | ")}", failures.isEmpty())
                }
            }
        } finally {
            settings.set("vpn", false); context.stopService(Intent(context, LocalDnsVpnService::class.java))
            withTimeout(10_000) { while (LocalDnsVpnService.running.value) delay(100) }
            settings.set("vpn", old.vpn); shell("appops set ${context.packageName} ACTIVATE_VPN $restore"); activity.close()
        }
    }
    @Test fun browserKeywordOnReservedExampleHostReturnsHomeAndShowsCooldown() = runBlocking {
        val automation = InstrumentationRegistry.getInstrumentation().getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val oldAutomationFlags = automation.serviceInfo.flags
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        }
        val local = com.premraj.notiflow.wellbeing.extras.WellbeingLocales.saved(context)
        val cooldownPrefix = local.getString(com.premraj.notiflow.R.string.wb_cooldown).substringBefore('%').trim()
        fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).bufferedReader().use { it.readText().trim() }
        val settings = ProtectionSettings(context); val old = settings.flow.first()
        val prior = shell("settings get secure enabled_accessibility_services").takeUnless { it == "null" }.orEmpty()
        val priorEnabled = shell("settings get secure accessibility_enabled").takeIf { it == "1" } ?: "0"
        val component = "${context.packageName}/com.premraj.notiflow.wellbeing.protection.BrowserProtectionService"
        @Suppress("DEPRECATION")
        fun dismissSetup(root: android.view.accessibility.AccessibilityNodeInfo): Boolean {
            for (label in listOf("Use without an account", "Accept & continue", "No thanks", "No, thanks", "Got it", "Don't allow", "Allow")) {
                val nodes = root.findAccessibilityNodeInfosByText(label)
                try {
                    val button = nodes.firstOrNull { it.isVisibleToUser && it.isClickable && it.isEnabled }
                    if (button != null) return button.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
                } finally { nodes.forEach { it.recycle() } }
            }
            return false
        }
        val browser = (listOf("com.android.chrome") + BrowserProfiles.packages).distinct().firstNotNullOfOrNull { pkg ->
            context.packageManager.getLaunchIntentForPackage(pkg)?.let { pkg to it }
        }
        assertNotNull("Browser protection runtime test requires an installed browser from BrowserProfiles", browser)
        val (browserPackage, browserLaunch) = browser!!
        runCatching { shell("pm grant $browserPackage android.permission.POST_NOTIFICATIONS") }
        val urlBarIds = BrowserProfiles.forPackage(browserPackage)?.urls.orEmpty() + setOf("search_box_text", "menu_button")
        try {
            // Complete first-run setup before sending the test navigation. Chrome can
            // discard its initial VIEW intent while onboarding, making the old test flaky.
            context.startActivity(browserLaunch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            withTimeout(45_000) {
                var ready = false
                while (!ready) {
                    val root = automation.rootInActiveWindow
                    if (root != null) try {
                        val pkg = root.packageName?.toString()
                        val isPermissionPrompt = pkg in setOf("com.android.permissioncontroller", "com.google.android.permissioncontroller")
                        if ((pkg == browserPackage || isPermissionPrompt) && !dismissSetup(root) && pkg == browserPackage) {
                            ready = urlBarIds.any { id ->
                                val nodes = root.findAccessibilityNodeInfosByViewId("$browserPackage:id/$id")
                                try { nodes.any { it.isVisibleToUser } }
                                finally { @Suppress("DEPRECATION") nodes.forEach { it.recycle() } }
                            }
                        }
                    } finally { @Suppress("DEPRECATION") root.recycle() }
                    delay(200)
                }
            }
            settings.set("keywords", true); settings.set("browser", true)
            val activeServices = (prior.split(':').filter { it.isNotBlank() && it != component } + component).joinToString(":")
            if (component in prior.split(':') && !BrowserProtectionService.connected.value) {
                val withoutComponent = prior.split(':').filter { it.isNotBlank() && it != component }.joinToString(":")
                if (withoutComponent.isEmpty()) shell("settings delete secure enabled_accessibility_services")
                else shell("settings put secure enabled_accessibility_services $withoutComponent")
                delay(200)
            }
            shell("settings put secure enabled_accessibility_services $activeServices")
            shell("settings put secure accessibility_enabled 1")
            withTimeout(20_000) { while (!BrowserProtectionService.connected.value) delay(100) }
            // IANA example site; the synthetic keyword fragment is never sent to the server.
            context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://example.com/#xxx"))
                .setPackage(browserPackage).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            var blocked = false
            withTimeout(45_000) {
                while (!blocked) {
                    val root = automation.rootInActiveWindow
                    if (root != null) {
                        try {
                            fun containsCooldown(node: android.view.accessibility.AccessibilityNodeInfo, depth: Int = 0): Boolean {
                                if (depth > 20) return false
                                if (node.text?.contains(cooldownPrefix) == true) return true
                                for (i in 0 until minOf(node.childCount, 60)) {
                                    val child = node.getChild(i) ?: continue
                                    val found = containsCooldown(child, depth + 1)
                                    @Suppress("DEPRECATION") child.recycle()
                                    if (found) return true
                                }
                                return false
                            }
                            blocked = root.packageName?.toString() == context.packageName && containsCooldown(root)
                        } finally { @Suppress("DEPRECATION") root.recycle() }
                    }
                    delay(200)
                }
            }
            assertTrue(blocked)
            val graph = dagger.hilt.android.EntryPointAccessors.fromApplication(context, WellbeingEntryPoint::class.java)
            withTimeout(5000) { while (graph.database().blocks().history().first().none { it.reason == "BROWSER" && it.count > 0 }) delay(100) }
        } finally {
            settings.set("browser", old.browser); settings.set("keywords", old.keywords)
            if (prior.isEmpty()) shell("settings delete secure enabled_accessibility_services") else shell("settings put secure enabled_accessibility_services $prior")
            shell("settings put secure accessibility_enabled $priorEnabled")
            automation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
            automation.serviceInfo = automation.serviceInfo.apply { flags = oldAutomationFlags }
        }
    }
}
