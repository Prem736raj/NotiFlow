package com.premraj.notiflow.wellbeing.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import com.premraj.notiflow.wellbeing.capture.*
import com.premraj.notiflow.wellbeing.domain.AppCategory

private val Context.wellbeingPreferences by preferencesDataStore("wellbeing")
@Singleton
class WellbeingSettings(private val store: androidx.datastore.core.DataStore<Preferences>) {
    @Inject constructor(@ApplicationContext context: Context) : this(context.wellbeingPreferences)
    val flow get() = store.data
    val capture = flow.map { p -> CapturePreferences(p[booleanPreferencesKey("capture")] == true,
        p[longPreferencesKey("pickupHeartbeat")] ?: 0,
        runCatching { CaptureIssue.valueOf(p[stringPreferencesKey("pickupIssue")] ?: "NONE") }.getOrDefault(CaptureIssue.START),
        p[longPreferencesKey("usageRefreshedAt")] ?: 0, p[booleanPreferencesKey("pickupRestarted")] == true) }
    suspend fun consent() = flow.first()[booleanPreferencesKey("usageConsent")] == true
    suspend fun setConsent(value: Boolean) { store.edit {
        it[booleanPreferencesKey("usageConsent")] = value
        if (!value) it[booleanPreferencesKey("capture")] = false
    } }
    suspend fun category(pkg: String, fallback: AppCategory): AppCategory =
        flow.first()[stringPreferencesKey("category:$pkg")]?.let { runCatching { AppCategory.valueOf(it) }.getOrNull() } ?: fallback
    suspend fun setCategory(pkg: String, value: AppCategory) { store.edit { it[stringPreferencesKey("category:$pkg")] = value.name } }
    suspend fun productive(category: AppCategory) = flow.first()[booleanPreferencesKey("productive:${category.name}")]
        ?: (category == AppCategory.PRODUCTIVE || category == AppCategory.EDUCATION)
    suspend fun setProductive(category: AppCategory, value: Boolean) { store.edit { it[booleanPreferencesKey("productive:${category.name}")] = value } }
    suspend fun setCapture(value: Boolean) { store.edit {
        check(!value || it[booleanPreferencesKey("usageConsent")] == true) { "Usage consent required" }
        it[booleanPreferencesKey("capture")] = value
    } }
    suspend fun pickupHeartbeat(at: Long) { store.edit { it[longPreferencesKey("pickupHeartbeat")] = at } }
    suspend fun captureStarted(at: Long) { store.edit {
        it[booleanPreferencesKey("pickupRestarted")] = (it[longPreferencesKey("pickupHeartbeat")] ?: 0) > 0
        it[longPreferencesKey("pickupHeartbeat")] = at
        it[stringPreferencesKey("pickupIssue")] = CaptureIssue.NONE.name
    } }
    suspend fun clearCaptureHistory() { store.edit {
        it.remove(longPreferencesKey("pickupHeartbeat")); it.remove(longPreferencesKey("usageRefreshedAt"))
        it.remove(booleanPreferencesKey("pickupRestarted")); it.remove(stringPreferencesKey("pickupIssue"))
    } }
    suspend fun captureIssue(issue: CaptureIssue) { store.edit { it[stringPreferencesKey("pickupIssue")] = issue.name } }
    suspend fun usageRefreshed(at: Long) { store.edit { it[longPreferencesKey("usageRefreshedAt")] = at } }
    suspend fun captureEnabled() = flow.first()[booleanPreferencesKey("capture")] == true
    suspend fun reportNotifications() = flow.first()[booleanPreferencesKey("reportNotifications")] == true
    suspend fun setReportNotifications(value: Boolean) { store.edit { it[booleanPreferencesKey("reportNotifications")] = value } }
    suspend fun reportNotified(key: String) = flow.first()[booleanPreferencesKey("reportSent:$key")] == true
    suspend fun markReportNotified(key: String) { store.edit { it[booleanPreferencesKey("reportSent:$key")] = true } }
}
