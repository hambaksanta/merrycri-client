// ui/settings/SettingsViewModel.kt
package com.hambaksanta.merrycri.ui.settings

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hambaksanta.merrycri.R
import com.hambaksanta.merrycri.data.FirebaseRepository
import com.hambaksanta.merrycri.data.SettingsStore
import com.hambaksanta.merrycri.data.TreeStageStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal class SettingsViewModel(
    private val repository: FirebaseRepository,
    private val settings: SettingsStore,
    private val treeStages: TreeStageStore,
) : ViewModel() {
    private val _state = MutableStateFlow(SettingsState())
    val state = _state.asStateFlow()

    // [A] 트리 삭제 진행 상태. 화면을 돌려도 이어지도록 ViewModel이 가진다
    private val _deleteState = MutableStateFlow(DeleteTreeState.IDLE)
    val deleteState = _deleteState.asStateFlow()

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

    /**
     * 서버에서 내 트리를 지우고, 기기에 남은 내 정보(닉네임·친구 코드·트리 단계 기억)도 지운다.
     * [C] 여기서 완전히 새 uid를 발급받아 '새 사람'이 된다 — 그 전에 친구 트리에 남긴 내 장식·편지는
     * 그대로 남고, 닉네임을 바꿔도 더 이상 그 편지들의 '나'와 연결되지 않는다.
     */
    fun deleteTree() {
        if (_deleteState.value == DeleteTreeState.DELETING || _deleteState.value == DeleteTreeState.DONE) return
        _deleteState.value = DeleteTreeState.DELETING
        viewModelScope.launch {
            try {
                val uid = repository.uid
                repository.deleteAccountAndStartFresh()
                if (uid != null) {
                    settings.clearUserProfile(uid)
                    treeStages.clear(uid)
                }
                _deleteState.value = DeleteTreeState.DONE
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _deleteState.value = DeleteTreeState.FAILED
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

/** [A] 트리 삭제: 대기 → 지우는 중 → 끝(온보딩으로) / 실패(다시 누를 수 있음) */
internal enum class DeleteTreeState { IDLE, DELETING, DONE, FAILED }
