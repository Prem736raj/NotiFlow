package com.premraj.notiflow.wellbeing.shortvideo

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.*
import android.os.SystemClock
import android.view.*
import android.view.accessibility.*
import android.widget.TextView
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import com.premraj.notiflow.R
import com.premraj.notiflow.wellbeing.extras.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class DebugVideoEvent(val time: Long, val pkg: String, val type: Int, val ids: List<String>, val mode: String,
    val pageIndex: Int? = null, val shortCounted: Boolean = false, val longCounted: Boolean = false)
data class ActiveVideoSurface(val pkg: String, val mode: VideoMode, val sampledAt: Long,
    val hasLabel: Boolean = false, val hasIndex: Boolean = false, val sessionId: Long? = null)
@Suppress("DEPRECATION")
@AndroidEntryPoint
class ShortVideoAccessibilityService : AccessibilityService() {
    @Inject lateinit var repository: ShortVideoRepository
    @Inject lateinit var settings: ShortSettings
    @Inject lateinit var extras: ExtrasSettings
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var options = ShortOptions()
    private var engine = VideoCounterEngine()
    private val clock = VideoModeClock()
    private var observedPkg: String? = null
    private var persistedSequence: Long? = null
    private var persistedRow: Long? = null
    private var generation = 0L
    private var started = false
    private var pendingIndex: Int? = null
    private var indexedPkg: String? = null
    private var navigationPkg: String? = null
    private var navigationAt = 0L
    private var eventType = 0
    private var bubble: TextView? = null
    private val gate = VideoObservationGate()
    override fun onServiceConnected() {
        connected.value = true
        if (started) return
        started = true
        scope.launch {
            settings.options.collect {
                val enabling = it.enabled && !options.enabled
                options = it
                if (!it.enabled) {
                    closeTime(); engine.reset(); removeBubble(); debug.value = emptyList()
                    shortObservations.value = emptyMap()
                }
                if (enabling) runCatching { ContextCompat.startForegroundService(this@ShortVideoAccessibilityService,
                    Intent(this@ShortVideoAccessibilityService, LiveCounterService::class.java)) }
                if (!it.overlay) removeBubble()
                if (!it.debug) debug.value = emptyList()
            }
        }
        scope.launch {
            combine(repository.totals(), settings.options, extras.flow) { totals, flags, presentation -> Triple(totals, flags, presentation) }.collect { (totals, flags, presentation) ->
                val local = WellbeingLocales.context(this@ShortVideoAccessibilityService, presentation.language)
                if (flags.enabled && flags.overlay) {
                    if (bubble == null) {
                        val view = TextView(this@ShortVideoAccessibilityService).apply {
                            setTextColor(android.graphics.Color.WHITE); setBackgroundColor(0xDD202020.toInt())
                            setPadding(20, 12, 20, 12); textSize = 14f
                            contentDescription = local.getString(R.string.wb_counter_bubble)
                        }
                        val params = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,
                            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                            android.graphics.PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.END; y = 120 }
                        runCatching { getSystemService(WindowManager::class.java).addView(view, params); bubble = view }
                    }
                    bubble?.contentDescription = local.getString(R.string.wb_counter_bubble)
                    bubble?.text = local.getString(R.string.wb_counter_values, totals.getOrNull(0)?.today ?: 0, totals.getOrNull(1)?.today ?: 0, totals.getOrNull(2)?.today ?: 0)
                }
            }
        }
        scope.launch {
            while (isActive) {
                if (options.enabled) try { sample() }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { closeTime(leave = false) }
                delay(500)
            }
        }
    }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !options.enabled || VideoDetectors.all.none { it.packageName == event.packageName?.toString() }) return
        eventType = event.eventType
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED && event.fromIndex >= 0) {
            val source = event.source
            val id = source?.viewIdResourceName.orEmpty().substringAfter(":id/")
            val profile = VideoDetectors.all.firstOrNull { it.packageName == event.packageName?.toString() } as? ResourceDetector
            if (id in (profile?.playerIds ?: emptySet()) && (id.contains("pager") || id.contains("recycler"))) {
                pendingIndex = event.fromIndex; indexedPkg = event.packageName?.toString()
            }
            source?.recycle()
        }
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED && event.packageName?.toString() == ResourceDetector.YOUTUBE) {
            var node = event.source
            var navigation = false
            repeat(5) {
                val current = node ?: return@repeat
                if (current.viewIdResourceName.orEmpty().substringAfter(":id/") in YoutubeShortsDetector.watchNavigationIds)
                    navigation = true
                node = current.parent
                current.recycle()
            }
            node?.recycle()
            if (navigation) { navigationPkg = ResourceDetector.YOUTUBE; navigationAt = SystemClock.elapsedRealtime() }
        }
    }
    private suspend fun sample() {
        val now = SystemClock.elapsedRealtime()
        if (getSystemService(KeyguardManager::class.java).isKeyguardLocked ||
            !getSystemService(android.os.PowerManager::class.java).isInteractive) { closeTime(); return }
        val root = rootInActiveWindow ?: run { closeTime(leave = false); return }
        val pkg = root.packageName?.toString().orEmpty()
        val detector = VideoDetectors.all.firstOrNull { it.packageName == pkg }
        if (detector == null) { root.recycle(); closeTime(); return }
        if (observedPkg != null && observedPkg != pkg) {
            val nextIndex = pendingIndex.takeIf { indexedPkg == pkg }
            closeTime()
            pendingIndex = nextIndex; indexedPkg = pkg
        }
        observedPkg = pkg
        val nodes = mutableListOf<VisibleNode>()
        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (nodes.size >= 250 || depth > 24 || !node.isVisibleToUser) return
            val id = node.viewIdResourceName.orEmpty()
            val profile = detector as? ResourceDetector
            val allowedLabel = profile?.allowsText(id, node.isSelected) == true
            nodes += VisibleNode(id,
                if (!allowedLabel || node.isPassword || node.isEditable) "" else (node.text ?: node.contentDescription)?.toString().orEmpty().take(250),
                node.isSelected, visible = node.isVisibleToUser, editable = node.isEditable, password = node.isPassword)
            for (i in 0 until minOf(node.childCount, 80)) {
                val child = node.getChild(i) ?: continue
                visit(child, depth + 1)
                child.recycle()
            }
        }
        try { visit(root, 0) } finally { root.recycle() }
        val surface = detector.detect(nodes)
        val index = pendingIndex.takeIf { indexedPkg == pkg }
        val epoch = generation
        val trial = engine.copy()
        var decision = CounterDecision()
        // Require two stable samples; transient refresh/ad layouts do not count.
        if (gate.settled(pkg, surface, index, now)) {
            decision = trial.accept(pkg, surface, now, index,
                watchNavigation = navigationPkg == pkg && now - navigationAt in 0..10_000,
                watchNavigationAt = navigationAt)
            navigationPkg = null
        }
        val point = clock.sample(pkg, surface.mode, now, System.currentTimeMillis())
        val row = if (point?.sequence == persistedSequence) persistedRow else null
        val written = if (point != null || decision.short || decision.long)
            repository.record(pkg, System.currentTimeMillis(), decision, point, row) else null
        if (epoch != generation || !options.enabled) return
        engine = trial
        if (point != null) {
            persistedSequence = point.sequence
            persistedRow = written
        }
        // Publish only after durable event/checkpoint acceptance. A new run has a new Room ID.
        val active = ActiveVideoSurface(pkg, surface.mode, System.currentTimeMillis(),
            surface.identity != null, index != null, if (point != null) written else null)
        activeSurface.value = active
        if (surface.mode == VideoMode.SHORT) shortObservations.value = shortObservations.value + (pkg to active)
        if (options.debug) debug.value = (debug.value + DebugVideoEvent(System.currentTimeMillis(), pkg, eventType,
            nodes.map { it.id }.filter { it.isNotBlank() }.distinct().take(20), surface.mode.name,
            index, decision.short, decision.long)).takeLast(40)
    }
    private fun closeTime(leave: Boolean = true) {
        generation++
        clock.close(); persistedRow = null; persistedSequence = null
        if (leave) { observedPkg?.let { engine.leave(it) }; observedPkg = null; pendingIndex = null; indexedPkg = null }
        gate.reset(); navigationPkg = null; activeSurface.value = null
    }
    private fun removeBubble() { bubble?.let { runCatching { getSystemService(WindowManager::class.java).removeView(it) } }; bubble = null }
    override fun onInterrupt() { closeTime(); removeBubble() }
    override fun onDestroy() {
        closeTime(); removeBubble(); connected.value = false; debug.value = emptyList()
        shortObservations.value = emptyMap(); scope.cancel(); super.onDestroy()
    }
    companion object {
        val activeSurface = MutableStateFlow<ActiveVideoSurface?>(null)
        // Safe per-app diagnostics remain reviewable when NotiFlow becomes foreground again.
        val shortObservations = MutableStateFlow<Map<String, ActiveVideoSurface>>(emptyMap())
        val connected = MutableStateFlow(false)
        val debug = MutableStateFlow<List<DebugVideoEvent>>(emptyList())
    }
}

