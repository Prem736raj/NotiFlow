package com.premraj.notiflow.wellbeing.reduction

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.*
import org.json.*
import java.time.LocalDate

private val Context.reductionPrefs by preferencesDataStore("reduction")
object ReductionCodec {
    private fun schedule(s: FocusSchedule) = JSONObject().apply {
        put("name", s.name); put("enabled", s.enabled); put("start", s.startMinute); put("end", s.endMinute)
        put("days", JSONArray(s.days.toList())); put("apps", JSONArray(s.packages.toList()))
    }
    fun encode(o: ReductionOptions): String = JSONObject().apply {
        put("enabled", o.enabled); put("doom", o.doomThreshold); put("goal", o.weeklyReduction)
        put("focus", schedule(o.focus)); put("bedtime", schedule(o.bedtime))
        put("limits", JSONArray().apply { o.limits.forEach { l -> put(JSONObject().apply {
            put("pkg", l.pkg); put("minutes", l.minutes); put("shorts", l.shorts)
        }) } })
    }.toString()
    fun decode(text: String?): ReductionOptions = runCatching {
        val o = JSONObject(text ?: return ReductionOptions())
        fun read(key: String): FocusSchedule = o.getJSONObject(key).let { s ->
            val days = s.getJSONArray("days"); val apps = s.getJSONArray("apps")
            FocusSchedule(s.getString("name"), s.getBoolean("enabled"), s.getInt("start").coerceIn(0, 1439),
                s.getInt("end").coerceIn(0, 1439), List(days.length()) { days.getInt(it) }.filter { it in 1..7 }.toSet(),
                List(apps.length()) { apps.getString(it) }.toSet())
        }
        val a = o.getJSONArray("limits")
        ReductionOptions(o.getBoolean("enabled"), List(a.length()) { i -> a.getJSONObject(i).let {
            AppLimit(it.getString("pkg"), it.getInt("minutes").coerceIn(0, 1440), it.getInt("shorts").coerceIn(0, 10000))
        } }, read("focus"), read("bedtime"), o.getInt("doom").coerceIn(0, 500), o.getInt("goal").coerceIn(1, 90))
    }.getOrDefault(ReductionOptions())
}
@Singleton
class ReductionSettings(private val store: DataStore<Preferences>) {
    @Inject constructor(@ApplicationContext context: Context) : this(context.reductionPrefs)
    val options = store.data.map { ReductionCodec.decode(it[stringPreferencesKey("options")]) }
    suspend fun update(change: (ReductionOptions) -> ReductionOptions) {
        store.edit { p -> p[stringPreferencesKey("options")] = ReductionCodec.encode(change(ReductionCodec.decode(p[stringPreferencesKey("options")]))) }
    }
    suspend fun snoozeState(pkg: String): SnoozeState? = store.data.first()[stringPreferencesKey("snooze:$pkg")]?.let {
        runCatching { JSONObject(it).let { o -> SnoozeState(o.getString("day"), o.getInt("count"), o.getLong("until")) } }.getOrNull()
    }
    suspend fun claimDoomAlert(pkg: String, now: Long): Boolean {
        var claimed = false
        store.edit { p ->
            val key = longPreferencesKey("doomAlert:$pkg")
            if (ReductionEvidence.mayAlert(p[key], now)) { p[key] = now; claimed = true }
        }
        return claimed
    }
    suspend fun snooze(pkg: String, day: LocalDate, now: Long,
        decision: LimitDecision? = null, pausedMs: Long = 0): Boolean {
        var granted = false
        store.edit { p ->
            val key = stringPreferencesKey("snooze:$pkg")
            val old = p[key]?.let { runCatching { JSONObject(it).let { o -> SnoozeState(o.getString("day"), o.getInt("count"), o.getLong("until")) } }.getOrNull() }
            if (decision != null) {
                val options = ReductionCodec.decode(p[stringPreferencesKey("options")])
                val at = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
                if (!options.enabled || decision.pkg != pkg ||
                    options.focus.active(at) && pkg in options.focus.packages ||
                    options.bedtime.active(at) && pkg in options.bedtime.packages ||
                    !ReductionPolicy.canSnooze(decision, old, day, pausedMs)) return@edit
            }
            // Duplicate taps/concurrent callbacks cannot consume another still-active grant.
            if (old?.day == day.toString() && now < old.untilMs) return@edit
            ReductionPolicy.snooze(old, day, now)?.let { next ->
                p[key] = JSONObject().put("day", next.day).put("count", next.count).put("until", next.untilMs).toString(); granted = true
            }
        }
        return granted
    }
}
