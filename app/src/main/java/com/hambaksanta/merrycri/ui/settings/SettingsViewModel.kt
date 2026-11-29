// ui/settings/SettingsViewModel.kt
package com.hambaksanta.merrycri.ui.settings

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hambaksanta.merrycri.R
import com.hambaksanta.merrycri.data.FirebaseRepository
import com.hambaksanta.merrycri.data.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal class SettingsViewModel(
    private val repository: FirebaseRepository,
    private val settings: SettingsStore,
) : ViewModel() {
    private val _state = MutableStateFlow(SettingsState())
    val state = _state.asStateFlow()

    init {
        loadNickname()
    }

    fun editNickname(value: String) {
        val current = _state.value
        if (!current.busy && current.original != null && value != current.draft) {
            _state.value = current.copy(draft = value, message = null)
        }
    }

    fun submit() {
        val current = _state.value
        if (current.busy) return
        if (current.original == null) {
            loadNickname()
            return
        }
        if (!current.canSubmit) return

        _state.value = current.copy(busy = true, message = null)
        viewModelScope.launch {
            try {
                val nickname = repository.updateNickname(current.draft)
                settings.setNickname(nickname)
                _state.value = SettingsState(
                    original = nickname,
                    draft = nickname,
                    message = R.string.settings_nickname_saved,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _state.value = current.copy(message = R.string.settings_nickname_save_failed)
            }
        }
    }

    private fun loadNickname() {
        _state.value = SettingsState(busy = true)
        viewModelScope.launch {
            try {
                val nickname = checkNotNull(repository.getCurrentUser()).nickname
                _state.value = SettingsState(original = nickname, draft = nickname)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _state.value = SettingsState(message = R.string.settings_nickname_load_failed)
            }
        }
    }
}

internal data class SettingsState(
    val original: String? = null,
    val draft: String = "",
    val busy: Boolean = false,
    @get:StringRes val message: Int? = null,
) {
    val canSubmit: Boolean
        get() = !busy && (original == null || (draft.length <= 12 && draft.isNotBlank() && draft.trim() != original))
}
