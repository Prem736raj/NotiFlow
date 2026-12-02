package com.premraj.notiflow.wellbeing.extras

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import java.util.Locale
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

object WellbeingLocales {
    suspend fun saved(base: Context): Context = context(base,
        dagger.hilt.android.EntryPointAccessors.fromApplication(base.applicationContext,
            com.premraj.notiflow.wellbeing.data.WellbeingEntryPoint::class.java).extras().flow.first().language)
    fun context(base: Context, language: String): Context {
        if (language !in setOf("en", "hi")) return base
        val config = Configuration(base.resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) }
        val localized = base.createConfigurationContext(config).resources
        // Preserve Activity.startActivity and the original wrapper chain for permissions/Hilt.
        return object : ContextWrapper(base) {
            override fun getResources(): Resources = localized
            override fun getAssets() = localized.assets
        }
    }
}
@Composable
fun WellbeingLocale(language: String, content: @Composable () -> Unit) {
    val base = LocalContext.current
    val configuration = LocalConfiguration.current
    val context = remember(base, language, configuration) { WellbeingLocales.context(base, language) }
    CompositionLocalProvider(LocalContext provides context, LocalConfiguration provides context.resources.configuration, content = content)
}
@HiltViewModel
class WellbeingPresentationViewModel @Inject constructor(private val settings: ExtrasSettings,
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: Context) : ViewModel() {
    val options = settings.flow.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ExtraOptions())
    // Policy text waits for saved language rather than flashing an unrelated default.
    val loadedLanguage = settings.flow.map<ExtraOptions, String?> { it.language }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    fun language(value: String) { viewModelScope.launch {
        settings.language(value)
        com.premraj.notiflow.wellbeing.reduction.WellbeingWidget.update(
            context, force = true)
    } }
    fun habit(value: ReplacementHabit) { viewModelScope.launch { settings.habit(value) } }
}
