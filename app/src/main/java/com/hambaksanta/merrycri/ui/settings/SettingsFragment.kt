// ui/settings/SettingsFragment.kt
package com.hambaksanta.merrycri.ui.settings

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.core.app.ActivityOptionsCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.hambaksanta.merrycri.MainActivity
import com.hambaksanta.merrycri.MerryCriApp
import com.hambaksanta.merrycri.R
import com.hambaksanta.merrycri.data.TreeStageStore
import com.hambaksanta.merrycri.databinding.FragmentSettingsBinding
import com.hambaksanta.merrycri.notify.NotificationInbox
import com.hambaksanta.merrycri.ui.common.InputBoxAlign
import com.hambaksanta.merrycri.ui.tree.TreeTutorial
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class SettingsFragment : Fragment(R.layout.fragment_settings) {
    private var _binding: FragmentSettingsBinding? = null
    private val app get() = requireActivity().application as MerryCriApp
    private val viewModel by viewModels<SettingsViewModel> {
        viewModelFactory {
            initializer { SettingsViewModel(app.repository, app.settings, TreeStageStore(requireContext())) }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentSettingsBinding.bind(view)
        _binding = binding
        val topPadding = view.paddingTop
        ViewCompat.setOnApplyWindowInsetsListener(view) { root, insets ->
            root.updatePadding(top = topPadding + insets.getInsets(WindowInsetsCompat.Type.statusBars()).top)
            insets
        }
        binding.nicknameInput.isSaveEnabled = false
        binding.nicknameInput.doAfterTextChanged { viewModel.editNickname(it?.toString().orEmpty()) }
        binding.saveButton.setOnClickListener { viewModel.submit() }
        InputBoxAlign.match(binding.saveButton, binding.nicknameInputLayout) // [A] [저장]을 입력 상자와 위·아래 딱 맞게
        bindSound(binding)
        binding.buttonDeleteTree.setOnClickListener { confirmDeleteTree() }
        // [A] 튜토리얼 다시 보기: 본 기록을 지우고 트리 탭으로 (트리 탭이 안내를 띄움)
        binding.buttonTutorial.setOnClickListener {
            TreeTutorial.reset(requireContext())
            requireActivity().findViewById<com.google.android.material.bottomnavigation.BottomNavigationView>(R.id.bottom_navigation)
                ?.selectedItemId = R.id.navigation_tree
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.state.collect(::render) }
                launch { viewModel.deleteState.collect(::renderDelete) }
            }
        }
    }

    /**
     * 배경음악(담당: C)·효과음(A) 켜기/끄기·크기.
     * 저장(쓰기)은 화면(view)이 아니라 프래그먼트 자체 lifecycleScope에서 한다 —
     * 슬라이더 조작 직후 바로 다른 탭으로 나가도(viewLifecycleOwner가 먼저 끝나버려도) 저장이 끝까지 되게 하기 위함.
     * 초기값 읽어서 UI에 반영하는 건 view가 있을 때만 의미 있으니 viewLifecycleOwner를 그대로 쓴다.
     * [A] 켜기를 끄면 그 크기 막대·글자는 회색이 되고 움직일 수 없다. 저장된 값을 화면에 다 넣은 뒤에 리스너를 단다
     *   (값을 넣는 것 자체로 소리 설정이 다시 저장되지 않게).
     */
    private fun bindSound(binding: FragmentSettingsBinding) {
        setVolumeEnabled(binding, bgm = true, sfx = true) // 값을 읽기 전에도 손잡이는 종 모양
        viewLifecycleOwner.lifecycleScope.launch {
            val bgmOn = app.settings.bgmOn.first()
            val sfxOn = app.settings.sfxOn.first()
            binding.switchBgmOn.isChecked = bgmOn
            binding.switchSfxOn.isChecked = sfxOn
            binding.sliderBgmVolume.value = toSlider(app.settings.bgmVolume.first())
            binding.sliderSfxVolume.value = toSlider(app.settings.sfxVolume.first())
            setVolumeEnabled(binding, bgm = bgmOn, sfx = sfxOn)

            binding.switchBgmOn.setOnCheckedChangeListener { _, checked ->
                app.audio.setBgmEnabled(checked)
                setVolumeEnabled(binding, bgm = checked, sfx = binding.switchSfxOn.isChecked)
                lifecycleScope.launch { app.settings.setBgmOn(checked) }
            }
            binding.switchSfxOn.setOnCheckedChangeListener { _, checked ->
                app.audio.setSfxEnabled(checked)
                setVolumeEnabled(binding, bgm = binding.switchBgmOn.isChecked, sfx = checked)
                lifecycleScope.launch { app.settings.setSfxOn(checked) }
            }
            binding.sliderBgmVolume.addOnChangeListener { _, value, fromUser ->
                if (!fromUser) return@addOnChangeListener
                val volume = value / 100f
                app.audio.setBgmVolume(volume)
                lifecycleScope.launch { app.settings.setBgmVolume(volume) }
            }
            binding.sliderSfxVolume.addOnChangeListener { _, value, fromUser ->
                if (!fromUser) return@addOnChangeListener
                val volume = value / 100f
                app.audio.setSfxVolume(volume)
                lifecycleScope.launch { app.settings.setSfxVolume(volume) }
            }
        }
    }

    private fun toSlider(volume: Float): Float = (volume * 100).coerceIn(0f, 100f)

    private fun setVolumeEnabled(binding: FragmentSettingsBinding, bgm: Boolean, sfx: Boolean) {
        // [A] 크기 막대 손잡이 = 크리스마스 종. 꺼서 못 쓸 때는 회색 종
        binding.sliderBgmVolume.setCustomThumbDrawable(if (bgm) R.drawable.slider_bell_on else R.drawable.slider_bell_off)
        binding.sliderSfxVolume.setCustomThumbDrawable(if (sfx) R.drawable.slider_bell_on else R.drawable.slider_bell_off)
        binding.sliderBgmVolume.isEnabled = bgm
        binding.labelBgmVolume.isEnabled = bgm
        binding.sliderSfxVolume.isEnabled = sfx
        binding.labelSfxVolume.isEnabled = sfx
    }

    // ---------------------------------------------------------------- 트리 삭제 (A)

    /** 1) 정말 지울지 묻고 2) 받은 편지가 있으면 한 번 더 묻는다 */
    private fun confirmDeleteTree() {
        if (viewModel.deleteState.value == DeleteTreeState.DELETING) return
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.settings_delete_confirm_title)
            .setMessage(R.string.settings_delete_confirm_message)
            .setNegativeButton(R.string.settings_delete_cancel, null)
            .setPositiveButton(R.string.settings_delete_action) { _, _ -> checkLettersThenDelete() }
            .show()
    }

    private fun checkLettersThenDelete() {
        viewLifecycleOwner.lifecycleScope.launch {
            val uid = app.repository.uid
            // 개수를 못 읽었으면(네트워크 등) 편지가 있다고 보고 한 번 더 묻는다
            val count = if (uid == null) null else runCatching { app.repository.observeTreeOrnaments(uid).first().size }.getOrNull()
            if (_binding == null) return@launch
            if (count == 0) {
                viewModel.deleteTree()
                return@launch
            }
            val message = buildString {
                append(getString(R.string.settings_delete_letters_message))
                if (count != null) append("\n").append(getString(R.string.settings_delete_letters_count, count))
            }
            MaterialAlertDialogBuilder(requireContext())
                .setMessage(message)
                .setNegativeButton(R.string.settings_delete_cancel, null)
                .setPositiveButton(R.string.settings_delete_action) { _, _ -> viewModel.deleteTree() }
                .show()
        }
    }

    private fun renderDelete(state: DeleteTreeState) {
        val binding = _binding ?: return
        val deleting = state == DeleteTreeState.DELETING || state == DeleteTreeState.DONE
        binding.buttonDeleteTree.isEnabled = !deleting
        binding.progressDelete.isVisible = deleting
        binding.textDeleteSub.setText(
            when (state) {
                DeleteTreeState.DELETING, DeleteTreeState.DONE -> R.string.settings_deleting
                DeleteTreeState.FAILED -> R.string.settings_delete_failed
                DeleteTreeState.IDLE -> R.string.settings_delete_tree_sub
            },
        )
        if (state == DeleteTreeState.DONE) restartApp()
    }

    /**
     * 트리를 지운 뒤 앱을 처음부터 다시 시작한다: 시작 연출(편지 트리 인트로) → 닉네임 입력으로 새 트리 만들기.
     * 화면을 전부 비우고 MainActivity를 새로 띄우므로 뒤로 가기로 예전 화면에 돌아오지 않는다.
     */
    private fun restartApp() {
        val activity = activity ?: return
        if (activity.isFinishing) return
        NotificationInbox.clear(activity) // 예전 트리의 알림함도 비운다
        val intent = Intent(activity, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val fade = ActivityOptionsCompat.makeCustomAnimation(activity, android.R.anim.fade_in, android.R.anim.fade_out)
        activity.startActivity(intent, fade.toBundle())
        activity.finish()
    }

    private fun render(state: SettingsState) {
        val binding = _binding ?: return
        val input = binding.nicknameInput
        if (input.text?.toString() != state.draft) {
            input.setText(state.draft)
            input.setSelection(input.length())
        }
        input.isEnabled = !state.busy && state.original != null
        binding.progress.isVisible = state.busy
        binding.saveButton.isEnabled = state.canSubmit
        binding.saveButton.setText(
            if (state.original == null && !state.busy) R.string.onboarding_retry
            else R.string.settings_nickname_save,
        )
        binding.status.text = state.message?.let(::getString).orEmpty()
        binding.status.isVisible = state.message != null
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}
