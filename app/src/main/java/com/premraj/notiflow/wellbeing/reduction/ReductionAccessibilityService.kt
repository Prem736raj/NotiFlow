package com.premraj.notiflow.wellbeing.reduction

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.*
import androidx.core.content.ContextCompat
import android.graphics.Color
import android.os.*
import android.view.*
import android.view.accessibility.AccessibilityEvent
import android.widget.*
import com.premraj.notiflow.MainActivity
import com.premraj.notiflow.wellbeing.data.*
import com.premraj.notiflow.wellbeing.shortvideo.*
import com.premraj.notiflow.wellbeing.extras.*
import com.premraj.notiflow.R
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.*

/** Only package transitions: this service cannot retrieve window content or perform gestures. */
@AndroidEntryPoint
class ReductionAccessibilityService : AccessibilityService() {
    @Inject lateinit var settings: ReductionSettings
    @Inject lateinit var usage: WellbeingRepository
    @Inject lateinit var db: WellbeingDatabase
    @Inject lateinit var extras: ExtrasSettings
    @Inject lateinit var shortSettings: ShortSettings
    @Inject lateinit var shortRepository: ShortVideoRepository
    private var shortsEnabled = false
    private var interruptedAt = System.currentTimeMillis()
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            interruptedAt = System.currentTimeMillis()
            foreground = null
            removeOverlay()
        }
    }
    private var presentation = ExtraOptions()
    private val local get() = WellbeingLocales.context(this, presentation.language)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var options = ReductionOptions()
    private var foreground: String? = null
    private var overlay: LinearLayout? = null
    private var overlayWindow: View? = null
    private var overlayJob: Job? = null
    private var shown: LimitDecision? = null
    private var doomShown = false
    private val exempt = mutableSetOf<String>()
    override fun onServiceConnected() {
        ContextCompat.registerReceiver(this, screenReceiver,
            IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_USER_PRESENT) },
            ContextCompat.RECEIVER_NOT_EXPORTED)
        scope.launch { shortSettings.options.collect { shortsEnabled = it.enabled } }
        scope.launch { extras.flow.collect { presentation = it } }
        exempt += setOf(packageName, "android", "com.android.systemui", "com.android.settings",
            "com.android.permissioncontroller", "com.google.android.permissioncontroller")
        @Suppress("DEPRECATION")
        listOf(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), Intent(Intent.ACTION_DIAL)).forEach {
            packageManager.resolveActivity(it, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName?.let(exempt::add)
        }
        scope.launch { settings.options.collect { options = it; connected.value = true; if (!it.enabled) { removeOverlay(); foreground = null } } }
        scope.launch {
            while (isActive) {
                try { evaluate() }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { status.value = R.string.wb_limit_check_error }
                delay(2000)
            }
        }
    }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || !options.enabled) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName && overlay != null) return // Events from our own overlay.
        if (pkg == "android" || pkg == "com.android.systemui") return
        if (pkg != foreground) { interruptedAt = System.currentTimeMillis(); foreground = pkg; removeOverlay() }
    }
    private suspend fun evaluate() {
        if (!options.enabled || getSystemService(KeyguardManager::class.java).isKeyguardLocked ||
            !getSystemService(PowerManager::class.java).isInteractive) { interruptedAt = System.currentTimeMillis(); foreground = null; removeOverlay(); return }
        val pkg = foreground ?: return
        if (pkg in exempt) { removeOverlay(); return }
        val now = System.currentTimeMillis(); val at = LocalDateTime.now()
        val dayStart = at.toLocalDate().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val evaluatedOptions = options
        val boundary = interruptedAt
        val active = ShortVideoAccessibilityService.activeSurface.value
        val healthy = ReductionEvidence.healthy(shortsEnabled, ShortVideoAccessibilityService.connected.value, shortRepository.error.value)
        // Our own full-screen panel prevents fresh underlying-window samples. Preserve the
        // confirmed cap until dismissal, but release it on detector/storage loss or history clear.
        val latched = overlay != null && shown == LimitDecision(pkg, LimitReason.DAILY_SHORTS)
        val inShort = ReductionEvidence.inShort(pkg, active, now, healthy) || healthy && latched
        val shorts = if (inShort) withContext(Dispatchers.IO) { db.shortVideoDao().reportEvents(minOf(dayStart, now - 600_000), now + 1) } else emptyList()
        val shortCount = ReductionEvidence.shortCount(shorts, pkg, dayStart, now)
        val rule = options.limits.firstOrNull { it.pkg == pkg }
        var used = 0L
        if ((rule?.minutes ?: 0) > 0) {
            if (!usage.hasAccess() || !usage.settings.consent()) {
                status.value = R.string.wb_time_limits_paused
            } else {
                used = usage.refresh().apps.firstOrNull { it.packageName == pkg }?.durationMs ?: 0L
                status.value = null
            }
        }
        if (foreground != pkg || interruptedAt != boundary || options != evaluatedOptions || !options.enabled) return
        val snooze = settings.snoozeState(pkg)
        if (foreground != pkg || interruptedAt != boundary || options != evaluatedOptions) return
        val detectorStillHealthy = ReductionEvidence.healthy(shortsEnabled, ShortVideoAccessibilityService.connected.value, shortRepository.error.value)
        val modeStillShort = ReductionEvidence.inShort(pkg, ShortVideoAccessibilityService.activeSurface.value,
            System.currentTimeMillis(), detectorStillHealthy) || latched && detectorStillHealthy
        val decision = ReductionPolicy.decide(options, pkg, at, now, used, shortCount, modeStillShort, snooze)
        if (decision != null) {
            if (shown != decision) showLimit(decision, snooze)
            return
        }
        if (shown != null) removeOverlay()
        val session = active?.sessionId?.let { db.shortVideoDao().sessionById(it) }
        val count = ReductionEvidence.doomCount(shorts, pkg, active, session, now, interruptedAt, healthy)
        if (!doomShown && options.doomThreshold > 0 && count >= options.doomThreshold &&
            foreground == pkg && interruptedAt == boundary && options == evaluatedOptions &&
            detectorStillHealthy && settings.claimDoomAlert(pkg, now)) {
            if (foreground == pkg && interruptedAt == boundary && options == evaluatedOptions && options.enabled) showDoom(pkg, count)
        }
    }

    private fun panel(title: String, description: String): LinearLayout {
        removeOverlay()
        val density = resources.displayMetrics.density
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding((24 * density).toInt(), (32 * density).toInt(), (24 * density).toInt(), (32 * density).toInt())
            setBackgroundColor(Color.rgb(20, 28, 36)); isFocusableInTouchMode = true
            addView(TextView(context).apply { text = title; textSize = 28f; setTextColor(Color.WHITE) })
            addView(TextView(context).apply { text = description; textSize = 18f; setTextColor(Color.WHITE); setPadding(0, 24, 0, 24) })
            setOnKeyListener { _, key, e ->
                if (key == KeyEvent.KEYCODE_BACK && e.action == KeyEvent.ACTION_UP) { goHome(); true } else false
            }
        }
        val params = WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            android.graphics.PixelFormat.TRANSLUCENT)
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(box) }
        try { getSystemService(WindowManager::class.java).addView(scroll, params); overlay = box; overlayWindow = scroll; box.requestFocus() }
        catch (_: Exception) { performGlobalAction(GLOBAL_ACTION_HOME); status.value = R.string.wb_pause_unavailable }
        return box
    }
    private fun LinearLayout.button(label: String, action: () -> Unit): Button = Button(context).also {
        it.text = label; it.setOnClickListener { action() }; addView(it)
    }
    private fun LinearLayout.habitButton() {
        val localized = WellbeingLocales.context(this@ReductionAccessibilityService, presentation.language)
        button(localized.getString(R.string.wb_habit_action, localized.getString(presentation.habit.label()))) {
            removeOverlay(); foreground = null
            startActivity(Intent(this@ReductionAccessibilityService, HabitActivity::class.java)
                .putExtra("returnHome", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
    private fun showLimit(decision: LimitDecision, snooze: SnoozeState?) {
        val title = when (decision.reason) {
            LimitReason.DAILY_TIME -> local.getString(R.string.wb_time_limit_hit)
            LimitReason.DAILY_SHORTS -> local.getString(R.string.wb_short_limit_hit)
            LimitReason.FOCUS -> local.getString(R.string.wb_focus_time)
            LimitReason.BEDTIME -> local.getString(R.string.wb_wind_down)
        }
        val box = panel(title, local.getString(R.string.wb_limit_pause))
        shown = decision
        val started = SystemClock.elapsedRealtime()
        val countdown = TextView(this).apply { setTextColor(Color.WHITE); textSize = 20f }; box.addView(countdown)
        box.button(local.getString(R.string.wb_break_home), ::goHome)
        box.habitButton()
        var granting = false
        val snoozeButton = box.button(local.getString(R.string.wb_snooze)) {
            if (!granting && overlay === box && shown == decision &&
                ReductionPolicy.canSnooze(decision, snooze, LocalDate.now(), SystemClock.elapsedRealtime() - started)) {
                granting = true
                scope.launch {
                    try {
                        if (settings.snooze(decision.pkg, LocalDate.now(), System.currentTimeMillis(),
                            decision, SystemClock.elapsedRealtime() - started) && overlay === box) removeOverlay()
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { status.value = R.string.wb_save_limits_error }
                    finally { granting = false }
                }
            }
        }.apply { isEnabled = false }
        val settingsButton = box.button(local.getString(R.string.wb_review_limits)) { removeOverlay(); foreground = null; startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.apply { isEnabled = false }
        overlayJob = scope.launch {
            while (overlay === box) {
                val elapsed = SystemClock.elapsedRealtime() - started
                countdown.text = if (elapsed < 10_000) local.getString(R.string.wb_pause_seconds, (10_000 - elapsed + 999) / 1000) else local.getString(R.string.wb_pause_complete)
                snoozeButton.isEnabled = !granting && ReductionPolicy.canSnooze(decision, snooze, LocalDate.now(), elapsed)
                if (elapsed >= 10_000 && !snoozeButton.isEnabled) snoozeButton.text = local.getString(R.string.wb_snooze_unavailable)
                settingsButton.isEnabled = elapsed >= 10_000
                delay(200)
            }
        }
    }
    private fun showDoom(pkg: String, count: Int) {
        val box = panel(local.getString(R.string.wb_take_break), local.getString(R.string.wb_doom_message, count))
        doomShown = true
        box.button(local.getString(R.string.wb_break_home), ::goHome)
        box.habitButton()
        box.button(local.getString(R.string.wb_continue_now)) { if (foreground == pkg) removeOverlay() }
    }
    private fun goHome() { performGlobalAction(GLOBAL_ACTION_HOME); foreground = null; removeOverlay() }
    private fun removeOverlay() {
        overlayJob?.cancel(); overlayJob = null
        overlayWindow?.let { runCatching { getSystemService(WindowManager::class.java).removeView(it) } }
        overlay = null; overlayWindow = null; shown = null; doomShown = false
    }
    override fun onInterrupt() { interruptedAt = System.currentTimeMillis(); foreground = null; removeOverlay() }
    override fun onDestroy() { runCatching { unregisterReceiver(screenReceiver) }; connected.value = false; status.value = null; foreground = null; removeOverlay(); scope.cancel(); super.onDestroy() }
    companion object { val connected = MutableStateFlow(false); val status = MutableStateFlow<Int?>(null) }
}
