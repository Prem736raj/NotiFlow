package com.premraj.notiflow.wellbeing.protection

import android.app.*
import android.content.Intent
import android.net.VpnService
import android.os.*
import android.system.OsConstants
import android.system.Os
import android.system.StructPollfd
import androidx.core.app.NotificationCompat
import com.premraj.notiflow.MainActivity
import com.premraj.notiflow.R
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import com.premraj.notiflow.wellbeing.extras.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import java.io.*
import java.net.*
import javax.net.ssl.*

/** DNS only. Other IP traffic keeps its normal route; there is no remote VPN gateway. */
@AndroidEntryPoint
class LocalDnsVpnService : VpnService() {
    @Inject lateinit var settings: ProtectionSettings
    @Inject lateinit var lists: DomainLists
    @Inject lateinit var blocks: BlockRepository
    @Inject lateinit var extras: ExtrasSettings
    @Volatile private var language = "system"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tunnel: ParcelFileDescriptor? = null
    private var job: Job? = null
    @Volatile private var options = ProtectionOptions()
    private val resolver = TlsDnsResolver(protectSocket = { protect(it) })
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Sticky recovery rechecks persisted opt-in and Android permission; never grants either.
        if (prepare(this) != null) {
            status.value = R.string.wb_dns_status_0; stopSelf(); return START_NOT_STICKY
        }
        try { startForeground(6810, notification(R.string.wb_dns_start)) }
        catch (_: Exception) {
            status.value = R.string.wb_dns_status_1; stopSelf(); return START_NOT_STICKY
        }
        if (job?.isActive != true) job = scope.launch {
            try {
                launch { extras.flow.collect { language = it.language
                    getSystemService(NotificationManager::class.java).notify(6810, notification(if (running.value) status.value else R.string.wb_dns_start))
                } }
                options = settings.flow.first()
                if (!options.vpn || prepare(this@LocalDnsVpnService) != null) { stopSelf(); return@launch }
                lists.current()
                tunnel = Builder().setSession("NotiFlow local DNS filter").setMtu(32767)
                    .addAddress("10.111.0.1", 32).addDnsServer("10.111.0.2").addRoute("10.111.0.2", 32)
                    .allowFamily(OsConstants.AF_INET).allowFamily(OsConstants.AF_INET6)
                    .setBlocking(true).setConfigureIntent(openIntent()).establish() ?: error("VPN unavailable")
                running.value = true; upstreamReady.value = false; status.value = R.string.wb_dns_status_9
                settings.rearmDisabled("vpn")
                getSystemService(NotificationManager::class.java).notify(6810, notification(R.string.wb_dns_status_9))
                ProtectionMonitorWorker.schedule(this@LocalDnsVpnService)
                launch { settings.flow.collect { options = it; if (!it.vpn) disconnect() } }
                launch { while (isActive) { ProtectionHealth.heartbeat(settings); delay(30_000) } }
                val fd = tunnel!!.fileDescriptor
                val input = FileInputStream(fd); val output = FileOutputStream(fd)
                val buffer = ByteArray(32767)
                val writes = Mutex()
                suspend fun send(bytes: ByteArray) = writes.withLock { output.write(bytes) }
                val datagrams = Semaphore(32)
                val segments = Channel<TcpDnsSegment>(64)
                val tcp = TcpDnsBridge(::respond)
                launch {
                    try {
                        while (isActive) {
                            withTimeoutOrNull(1000) { segments.receive() }?.let { segment ->
                                tcp.accept(segment, SystemClock.elapsedRealtime()).forEach { send(it) }
                            }
                            tcp.retries(SystemClock.elapsedRealtime()).forEach { send(it) }
                        }
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { status.value = R.string.wb_dns_status_3; disconnect() }
                }
                val poll = StructPollfd().apply { this.fd = fd; events = OsConstants.POLLIN.toShort() }
                while (isActive) {
                    if (Os.poll(arrayOf(poll), 1000) <= 0) continue
                    val length = input.read(buffer)
                    if (length <= 0) continue
                    val bytes = buffer.copyOf(length)
                    val segment = TcpDnsPacket.parse(bytes)
                    if (segment != null) { segments.trySend(segment); continue }
                    val packet = IpDnsPacket.parse(bytes) ?: continue
                    receivedDns.incrementAndGet()
                    // A slow upstream handshake must not stop the TUN reader or local denials.
                    // Bound in-flight allowed queries; UDP clients retry if the queue is full.
                    val question = DnsProtocol.question(packet.payload) ?: continue
                    if (lists.current().blocked(question.domain)) {
                        respond(packet.payload)?.let { send(IpDnsPacket.response(packet, it)) }
                    } else if (datagrams.tryAcquire()) launch {
                        try { respond(packet.payload)?.let { send(IpDnsPacket.response(packet, it)) } }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { status.value = R.string.wb_dns_status_3; disconnect() }
                        finally { datagrams.release() }
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { status.value = R.string.wb_dns_status_4; stopSelf() }
            finally { running.value = false; upstreamReady.value = false; runCatching { tunnel?.close() }; tunnel = null; resolver.close() }
        }
        return START_STICKY
    }
    private suspend fun respond(query: ByteArray): ByteArray? {
        val question = DnsProtocol.question(query) ?: return null
        if (lists.current().blocked(question.domain)) {
            blockedDns.incrementAndGet()
            try { blocks.record("DNS", question.domain) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { status.value = R.string.wb_dns_status_5 }
            return DnsProtocol.error(query, 3)
        }
        return try {
            val safe = if (options.safeSearch) DomainPolicy.safeSearchHost(question.domain) else null
            if (safe != null) {
                if (question.type !in setOf(1, 28)) DnsProtocol.addressAnswer(query, emptyList())
                else {
                    val reply = exchange(DnsProtocol.query(safe, question.type, question.id))
                    val rcode = DnsProtocol.u16(reply, 2) and 15
                    if (rcode != 0) DnsProtocol.error(query, rcode)
                    else { check(DnsProtocol.u16(reply, 2) and 0x0200 == 0); DnsProtocol.addressAnswer(query, DnsProtocol.addresses(reply)) }
                }
            } else exchange(query)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) {
            upstreamReady.value = false
            status.value = R.string.wb_dns_status_6
            getSystemService(NotificationManager::class.java).notify(6810, notification(R.string.wb_dns_status_6))
            DnsProtocol.error(query, 2) // Never silently fall back to unfiltered/plaintext DNS.
        }
    }
    private suspend fun exchange(query: ByteArray): ByteArray {
        val reply = resolver.exchange(query)
        val healthy = DnsProtocol.u16(reply, 2) and 15 !in setOf(2, 5)
        upstreamReady.value = healthy
        status.value = if (healthy) R.string.wb_dns_status_2 else R.string.wb_dns_status_6
        getSystemService(NotificationManager::class.java).notify(6810, notification(status.value))
        return reply
    }
    private fun openIntent() = PendingIntent.getActivity(this, 6810, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun notification(text: Int): Notification {
        val local = WellbeingLocales.context(this, language)
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("protection", local.getString(R.string.wb_protection_channel), NotificationManager.IMPORTANCE_LOW))
        return NotificationCompat.Builder(this, "protection").setSmallIcon(R.drawable.ic_notiflow).setContentTitle(local.getString(R.string.wb_protection_notification))
            .setContentText(local.getString(text)).setContentIntent(openIntent()).setOngoing(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build()
    }
    private fun disconnect() {
        // The system keeps a VPN binding until its interface closes; stopSelf alone can leave it alive.
        running.value = false; upstreamReady.value = false
        runCatching { tunnel?.close() }; resolver.close(); job?.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
    }
    override fun onRevoke() { status.value = R.string.wb_dns_status_7; disconnect(); super.onRevoke() }
    override fun onDestroy() {
        running.value = false; upstreamReady.value = false; runCatching { tunnel?.close() }; resolver.close(); scope.cancel()
        ProtectionAlerts.disabled(this, "vpn")
        super.onDestroy()
    }
    companion object {
        val running = MutableStateFlow(false)
        val upstreamReady = MutableStateFlow(false)
        val status = MutableStateFlow(R.string.wb_dns_status_8)
        // Transient totals only, useful for device diagnostics; no domains or packet payloads.
        val receivedDns = java.util.concurrent.atomic.AtomicLong()
        val blockedDns = java.util.concurrent.atomic.AtomicLong()
    }
}
