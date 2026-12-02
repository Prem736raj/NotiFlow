package com.premraj.notiflow.wellbeing.extras

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.map

private val Context.extraPreferences by preferencesDataStore("wellbeing_presentation")
data class ExtraOptions(val language: String = "system", val habit: ReplacementHabit = ReplacementHabit.BREATHE)
@Singleton
class ExtrasSettings(private val store: DataStore<Preferences>) {
    @Inject constructor(@ApplicationContext context: Context) : this(context.extraPreferences)
    val flow = store.data.map { p -> ExtraOptions(p[stringPreferencesKey("language")]?.takeIf { it in setOf("system", "en", "hi") } ?: "system",
        runCatching { ReplacementHabit.valueOf(p[stringPreferencesKey("habit")].orEmpty()) }.getOrDefault(ReplacementHabit.BREATHE)) }
    suspend fun language(value: String) { require(value in setOf("system", "en", "hi")); store.edit { it[stringPreferencesKey("language")] = value } }
    suspend fun habit(value: ReplacementHabit) { store.edit { it[stringPreferencesKey("habit")] = value.name } }
}
