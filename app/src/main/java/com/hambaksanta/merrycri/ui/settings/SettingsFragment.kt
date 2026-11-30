// ui/settings/SettingsFragment.kt
package com.hambaksanta.merrycri.ui.settings

import android.os.Bundle
import android.view.View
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
import com.hambaksanta.merrycri.MerryCriApp
import com.hambaksanta.merrycri.R
import com.hambaksanta.merrycri.databinding.FragmentSettingsBinding
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class SettingsFragment : Fragment(R.layout.fragment_settings) {
    private var _binding: FragmentSettingsBinding? = null
    private val app get() = requireActivity().application as MerryCriApp
    private val viewModel by viewModels<SettingsViewModel> {
        viewModelFactory {
            initializer { SettingsViewModel(app.repository, app.settings) }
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
        bindBgm(binding)

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.state.collect(::render)
            }
        }
    }

    /**
     * 배경음악 켜기/끄기·크기. 담당: C
     * 저장(쓰기)은 화면(view)이 아니라 프래그먼트 자체 lifecycleScope에서 한다 —
     * 슬라이더 조작 직후 바로 다른 탭으로 나가도(viewLifecycleOwner가 먼저 끝나버려도) 저장이 끝까지 되게 하기 위함.
     * 초기값 읽어서 UI에 반영하는 건 view가 있을 때만 의미 있으니 viewLifecycleOwner를 그대로 쓴다.
     */
    private fun bindBgm(binding: FragmentSettingsBinding) {
        viewLifecycleOwner.lifecycleScope.launch {
            binding.switchBgmOn.isChecked = app.settings.bgmOn.first()
        }
        viewLifecycleOwner.lifecycleScope.launch {
            binding.sliderBgmVolume.value = (app.settings.bgmVolume.first() * 100).coerceIn(0f, 100f)
        }
        binding.switchBgmOn.setOnCheckedChangeListener { _, checked ->
            app.audio.setBgmEnabled(checked)
            lifecycleScope.launch { app.settings.setBgmOn(checked) }
        }
        binding.sliderBgmVolume.addOnChangeListener { _, value, fromUser ->
            if (!fromUser) return@addOnChangeListener
            val volume = value / 100f
            app.audio.setBgmVolume(volume)
            lifecycleScope.launch { app.settings.setBgmVolume(volume) }
        }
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
