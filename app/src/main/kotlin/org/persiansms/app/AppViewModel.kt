package org.persiansms.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.persiansms.app.data.AppSettings
import org.persiansms.app.data.SettingsRepository
import org.persiansms.app.data.ThemeMode

internal data class AppUiState(
    val settings: AppSettings = AppSettings(),
    val loading: Boolean = true,
    val notice: Int? = null,
)

internal sealed interface AppAction {
    data object CompleteOnboarding : AppAction
    data class ChooseTheme(val theme: ThemeMode) : AppAction
    data class UseDynamicColor(val enabled: Boolean) : AppAction
    data object DismissNotice : AppAction
}

internal class AppViewModel(private val repository: SettingsRepository) : ViewModel() {
    private val mutableState = MutableStateFlow(AppUiState())
    private val settingsMutex = Mutex()
    val state = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            try {
                mutableState.value = AppUiState(settings = repository.load(), loading = false)
            } catch (_: IOException) {
                mutableState.value = AppUiState(loading = false, notice = R.string.settings_read_error)
            }
        }
    }

    fun onAction(action: AppAction) {
        when (action) {
            AppAction.CompleteOnboarding -> save(repository::completeOnboarding)
            is AppAction.ChooseTheme -> save { repository.setTheme(action.theme) }
            is AppAction.UseDynamicColor -> save { repository.setDynamicColor(action.enabled) }
            AppAction.DismissNotice -> mutableState.update { it.copy(notice = null) }
        }
    }

    private fun save(write: suspend () -> AppSettings) {
        viewModelScope.launch {
            settingsMutex.withLock {
                try {
                    val settings = write()
                    mutableState.update { it.copy(settings = settings) }
                } catch (_: IOException) {
                    mutableState.update { it.copy(notice = R.string.settings_write_error) }
                }
            }
        }
    }
}
