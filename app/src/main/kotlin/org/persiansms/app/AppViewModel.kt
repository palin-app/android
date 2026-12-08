package org.persiansms.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.persiansms.app.data.AppLanguage
import org.persiansms.app.data.AppSettings
import org.persiansms.app.data.CalendarMode
import org.persiansms.app.data.ConversationStyle
import org.persiansms.app.data.ConversationWallpapers
import org.persiansms.app.data.NotificationOption
import org.persiansms.app.data.SettingsRepository
import org.persiansms.app.diagnostics.DiagnosticComponent
import org.persiansms.app.diagnostics.DiagnosticKind
import org.persiansms.app.diagnostics.Diagnostics
import org.persiansms.app.data.ThemeMode

internal data class AppUiState(
    val settings: AppSettings = AppSettings(),
    val loading: Boolean = true,
    val notice: Int? = null,
    val language: AppLanguage = AppLanguage.Device,
    val conversationStyleSaving: Boolean = false,
    val conversationStyleSaveFailed: Boolean = false,
)

internal sealed interface AppAction {
    data class ChooseTheme(val theme: ThemeMode) : AppAction
    data class ChooseLanguage(val language: AppLanguage) : AppAction
    data class ChooseCalendar(val calendar: CalendarMode) : AppAction
    data class SaveConversationStyle(val style: ConversationStyle) : AppAction
    data class CloseConversationStyle(val draftPhoto: String?) : AppAction
    data class SetNotificationOption(val option: NotificationOption, val enabled: Boolean) : AppAction
    data object NotificationPermissionRequested : AppAction
    data object DismissNotice : AppAction
}

internal class AppViewModel(
    private val repository: SettingsRepository,
    private val wallpapers: ConversationWallpapers,
) : ViewModel() {
    private val mutableState = MutableStateFlow(AppUiState())
    private val settingsMutex = Mutex()
    val state = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            val settings = try {
                repository.load()
            } catch (error: IOException) {
                Diagnostics.record(DiagnosticKind.APP_ERROR, DiagnosticComponent.SETTINGS, error)
                mutableState.value = AppUiState(
                    loading = false,
                    notice = R.string.settings_read_error,
                    language = AppLanguage.current(),
                )
                return@launch
            }
            mutableState.value = initializeLanguage(settings)
        }
    }

    fun onAction(action: AppAction) {
        when (action) {
            is AppAction.ChooseTheme -> save { repository.setTheme(action.theme) }
            is AppAction.ChooseCalendar -> save { repository.setCalendar(action.calendar) }
            is AppAction.SaveConversationStyle -> saveConversationStyle(action.style)
            is AppAction.CloseConversationStyle -> {
                mutableState.update { it.copy(conversationStyleSaveFailed = false) }
                viewModelScope.launch { wallpapers.discardDraft(action.draftPhoto) }
            }
            is AppAction.ChooseLanguage -> {
                if (mutableState.value.settings.languageInitialized) {
                    setLanguage(action.language)
                } else {
                    save { repository.markLanguageInitialized().also { setLanguage(action.language) } }
                }
            }
            is AppAction.SetNotificationOption -> save { repository.setNotificationOption(action.option, action.enabled) }
            AppAction.NotificationPermissionRequested -> save(repository::markNotificationPermissionRequested)
            AppAction.DismissNotice -> mutableState.update { it.copy(notice = null) }
        }
    }

    fun refreshLanguage() {
        val language = AppLanguage.current()
        mutableState.update { it.copy(language = language) }
    }

    private suspend fun initializeLanguage(settings: AppSettings): AppUiState {
        if (settings.languageInitialized) {
            return AppUiState(settings = settings, loading = false, language = AppLanguage.current())
        }
        if (AppLanguage.current() == AppLanguage.Device) {
            AppLanguage.Persian.apply()
        }
        return try {
            AppUiState(
                settings = repository.markLanguageInitialized(),
                loading = false,
                language = AppLanguage.current(),
            )
        } catch (error: IOException) {
            Diagnostics.record(DiagnosticKind.APP_ERROR, DiagnosticComponent.SETTINGS, error)
            AppUiState(
                settings = settings,
                loading = false,
                notice = R.string.settings_write_error,
                language = AppLanguage.current(),
            )
        }
    }

    private fun setLanguage(language: AppLanguage) {
        language.apply()
        mutableState.update { it.copy(language = language) }
    }

    private fun save(write: suspend () -> AppSettings) {
        viewModelScope.launch { saveSettings(write) }
    }

    suspend fun completeOnboarding() = saveSettings(repository::completeOnboarding)

    private suspend fun saveSettings(write: suspend () -> AppSettings) {
        settingsMutex.withLock {
            try {
                val settings = write()
                mutableState.update { it.copy(settings = settings) }
            } catch (error: IOException) {
                Diagnostics.record(DiagnosticKind.APP_ERROR, DiagnosticComponent.SETTINGS, error)
                mutableState.update { it.copy(notice = R.string.settings_write_error) }
            }
        }
    }

    private fun saveConversationStyle(style: ConversationStyle) {
        if (mutableState.value.conversationStyleSaving) return
        mutableState.update { it.copy(conversationStyleSaving = true, conversationStyleSaveFailed = false) }
        viewModelScope.launch {
            settingsMutex.withLock {
                try {
                    val settings = wallpapers.saveGlobal(style, repository)
                    mutableState.update { it.copy(settings = settings, conversationStyleSaving = false) }
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    Diagnostics.record(DiagnosticKind.APP_ERROR, DiagnosticComponent.SETTINGS, error)
                    mutableState.update { it.copy(conversationStyleSaving = false, conversationStyleSaveFailed = true) }
                }
            }
        }
    }
}
