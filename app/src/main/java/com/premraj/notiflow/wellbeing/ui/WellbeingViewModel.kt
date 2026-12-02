package com.premraj.notiflow.wellbeing.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.premraj.notiflow.wellbeing.data.*
import com.premraj.notiflow.wellbeing.domain.AppCategory
import com.premraj.notiflow.wellbeing.capture.*
import android.content.Context
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class WellbeingUiState(val consent: Boolean = false, val access: Boolean = false,
    val loading: Boolean = true, val snapshot: WellbeingSnapshot = WellbeingSnapshot(), val error: String? = null)
@HiltViewModel
class WellbeingViewModel @Inject constructor(private val repository: WellbeingRepository) : ViewModel() {
    private val mutable = MutableStateFlow(WellbeingUiState())
    val state = mutable.asStateFlow()
    val capture = repository.settings.capture.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CapturePreferences())
    private var refreshJob: Job? = null
    fun refresh() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            val consent = repository.settings.consent()
            val access = repository.hasAccess()
            mutable.value = WellbeingUiState(consent, access, consent && access)
            if (!consent || !access) return@launch
            try { mutable.value = WellbeingUiState(consent, access, loading = false, snapshot = repository.refresh()) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { mutable.update { it.copy(loading = false, error = error.message ?: "Usage unavailable. Try again.") } }
        }
    }
    fun accept(onDone: () -> Unit) = viewModelScope.launch {
        repository.settings.setConsent(true)
        refresh()
        onDone()
    }
    fun startCapture(context: Context, explicit: Boolean, result: (Boolean) -> Unit) = viewModelScope.launch {
        try { result(CaptureRecovery.start(context, explicit, resetError = true)) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { result(false) }
    }
    fun stopCapture(context: Context) = viewModelScope.launch {
        try { CaptureRecovery.stop(context) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { PickupService.issue.value = CaptureIssue.STORAGE }
    }
    fun disable(clear: Boolean, onDone: () -> Unit) = viewModelScope.launch {
        refreshJob?.cancelAndJoin()
        repository.settings.setConsent(false)
        repository.settings.setCapture(false)
        if (clear) repository.clear()
        repository.updateWidget()
        mutable.value = WellbeingUiState(loading = false)
        onDone()
    }
    fun category(pkg: String, category: AppCategory) = viewModelScope.launch {
        repository.settings.setCategory(pkg, category); refresh()
    }
    fun productive(category: AppCategory, value: Boolean) = viewModelScope.launch {
        repository.settings.setProductive(category, value); refresh()
    }
}
