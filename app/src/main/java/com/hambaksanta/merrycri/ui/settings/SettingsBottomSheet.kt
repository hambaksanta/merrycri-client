// ui/settings/SettingsBottomSheet.kt
package com.hambaksanta.merrycri.ui.settings

import android.content.Context
import android.widget.Toast
import androidx.core.view.isVisible
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.hambaksanta.merrycri.MerryCriApp
import com.hambaksanta.merrycri.R
import com.hambaksanta.merrycri.core.audio.Sfx
import com.hambaksanta.merrycri.databinding.SheetSettingsBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 트리 탭 왼쪽 위 톱니바퀴에서 여는 설정 시트. 담당: C
 * 닉네임 변경 + 배경음악 켜기/크기 조절.
 *
 * 화면(이 파일)은 C가 만들고, 아래 B 파일 3곳에 C가 직접 함수를 추가함 (PR에서 B에게 알리고 승인받을 것):
 *  - SettingsStore.bgmVolume: Flow<Float>, setBgmVolume(Float)
 *  - AudioManager.setBgmVolume(volume: Float) — 지속되는 배경음악 크기 (duck/fadeBgmTo와는 다른, 사용자가 고른 기준 볼륨)
 *  - FirebaseRepository.updateNickname(nickname: String) — 가입 후 닉네임 변경
 */
class SettingsBottomSheet(context: Context) : BottomSheetDialog(context) {

    private val binding = SheetSettingsBinding.inflate(android.view.LayoutInflater.from(context))
    private val app = context.applicationContext as MerryCriApp
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    init {
        setContentView(binding.root)
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
        behavior.skipCollapsed = true
        setOnDismissListener { scope.cancel() }

        loadInitialState()
        bindNickname()
        bindBgm()
    }

    private fun loadInitialState() {
        scope.launch {
            binding.nicknameInput.setText(app.settings.nickname.first().orEmpty())
        }
        scope.launch {
            binding.switchBgmOn.isChecked = app.settings.bgmOn.first()
        }
        scope.launch {
            binding.sliderBgmVolume.value = (app.settings.bgmVolume.first() * 100).coerceIn(0f, 100f)
        }
    }

    private fun bindNickname() = with(binding) {
        buttonSaveNickname.setOnClickListener {
            val name = nicknameInput.text?.toString()?.trim().orEmpty()
            if (name.isEmpty()) {
                textNicknameError.text = context.getString(R.string.settings_nickname_error_blank)
                textNicknameError.isVisible = true
                return@setOnClickListener
            }
            textNicknameError.isVisible = false
            scope.launch {
                runCatching {
                    app.repository.updateNickname(name)
                    val friendCode = app.settings.friendCode.first().orEmpty()
                    app.settings.saveUserProfile(name, friendCode)
                }.onSuccess {
                    app.audio.playSfx(Sfx.CHIME)
                    Toast.makeText(context, R.string.settings_nickname_saved, Toast.LENGTH_SHORT).show()
                }.onFailure {
                    textNicknameError.text = context.getString(R.string.settings_nickname_error_generic)
                    textNicknameError.isVisible = true
                }
            }
        }
    }

    private fun bindBgm() = with(binding) {
        switchBgmOn.setOnCheckedChangeListener { _, checked ->
            app.audio.setBgmEnabled(checked)
            scope.launch { app.settings.setBgmOn(checked) }
        }
        sliderBgmVolume.addOnChangeListener { _, value, fromUser ->
            if (!fromUser) return@addOnChangeListener
            val volume = value / 100f
            app.audio.setBgmVolume(volume)
            scope.launch { app.settings.setBgmVolume(volume) }
        }
    }
}
