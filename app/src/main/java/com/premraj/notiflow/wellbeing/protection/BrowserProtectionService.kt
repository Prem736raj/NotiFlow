package com.premraj.notiflow.wellbeing.protection

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Intent
import android.os.*
import android.view.accessibility.*
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import com.premraj.notiflow.R
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

@Suppress("DEPRECATION")
@AndroidEntryPoint
class BrowserProtectionService : AccessibilityService() {
    @Inject lateinit var settings: ProtectionSettings
    @Inject lateinit var lists: DomainLists
    @Inject lateinit var blocks: BlockRepository
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var options = ProtectionOptions()
    private var cooldownUntil = 0L
    private var lastHeartbeat = 0L
    override fun onServiceConnected() {
        connected.value = true
        scope.launch {
            settings.rearmDisabled("browser")
            settings.flow.collect { options = it; if (!it.browser) status.value = R.string.wb_browser_status_0 }
        }
        scope.launch {
            while (isActive) {
                if (options.browser) try { sample() }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { status.value = R.string.wb_browser_status_1 }
                if (System.currentTimeMillis() - lastHeartbeat >= 30_000) { ProtectionHealth.heartbeat(settings); lastHeartbeat = System.currentTimeMillis() }
                delay(750)
            }
        }
        ProtectionMonitorWorker.schedule(this)
    }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    private suspend fun sample() {
        if (getSystemService(KeyguardManager::class.java).isKeyguardLocked || !getSystemService(PowerManager::class.java).isInteractive) return
        val root = rootInActiveWindow ?: return
        val rootPackage = root.packageName?.toString().orEmpty()
        if (BrowserProfiles.forPackage(rootPackage) == null) { root.recycle(); return }
        val fields = mutableListOf<BrowserField>(); var visits = 0
        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > 20 || visits++ >= 250 || !node.isVisibleToUser || node.isPassword) return
            val id = node.viewIdResourceName.orEmpty()
            fields += BrowserField(id, (node.text ?: node.contentDescription)?.toString().orEmpty().take(4096), node.isEditable, node.isFocused)
            if (Build.VERSION.SDK_INT >= 28 && (node.className?.contains("WebView") == true || node.isHeading) && !node.isEditable)
                fields += BrowserField("", (node.paneTitle ?: if (node.isHeading) node.text else null)?.toString().orEmpty().take(300), title = true)
            for (i in 0 until minOf(node.childCount, 60)) { val child = node.getChild(i) ?: continue; visit(child, depth + 1); child.recycle() }
        }
        try { visit(root, 0) } finally { root.recycle() }
        val snapshot = BrowserInspection.inspect(rootPackage, fields) ?: run { status.value = R.string.wb_browser_status_2; return }
        val domain = DomainPolicy.domain(snapshot.url)
        val keyword = options.keywords && DomainPolicy.keywordMatch(snapshot.url, snapshot.title, DomainPolicy.defaultKeywords)
        if (domain == null && !keyword) { status.value = R.string.wb_browser_status_2; return }
        val denied = domain != null && withContext(Dispatchers.IO) { lists.current().blocked(domain) }
        status.value = R.string.wb_browser_status_3 // No URL or title in status/debug/Room.
        if (!options.browser || !denied && !keyword) return
        val now = SystemClock.elapsedRealtime()
        cooldownUntil = maxOf(cooldownUntil, now + if (now >= cooldownUntil) 30_000 else 0)
        if (performGlobalAction(GLOBAL_ACTION_HOME)) {
            // HOME is asynchronous. Wait for the browser to leave before opening the pause;
            // otherwise a queued Home transition can immediately hide the new activity.
            withTimeoutOrNull(1500) {
                while (true) {
                    delay(50)
                    val active = rootInActiveWindow
                    val pkg = active?.packageName?.toString()
                    active?.recycle()
                    if (pkg != null && pkg !in BrowserProfiles.packages) break
                }
            }
        }
        // The event contains only a generic reason and monotonic cooldown time.
        runCatching { startActivity(Intent(this, ProtectionBlockedActivity::class.java)
            .putExtra("until", cooldownUntil).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)) }
            .onFailure { ProtectionAlerts.local(this, R.string.wb_block_notification) }
        blocks.record("BROWSER", domain ?: "keyword-match")
    }
    override fun onInterrupt() { status.value = R.string.wb_browser_status_4 }
    override fun onDestroy() {
        connected.value = false; status.value = R.string.wb_browser_status_5; scope.cancel()
        ProtectionAlerts.disabled(this, "browser"); super.onDestroy()
    }
    companion object { val connected = MutableStateFlow(false); val status = MutableStateFlow(R.string.wb_browser_status_5) }
}
