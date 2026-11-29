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
import kotlinx.coroutines.launch

class SettingsFragment : Fragment(R.layout.fragment_settings) {
    private var _binding: FragmentSettingsBinding? = null
    private val viewModel by viewModels<SettingsViewModel> {
        viewModelFactory {
            initializer {
                val app = requireActivity().application as MerryCriApp
                SettingsViewModel(app.repository, app.settings)
            }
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

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.state.collect(::render)
            }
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
