// ui/leaderboard/LeaderboardFragment.kt
package com.hambaksanta.merrycri.ui.leaderboard

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.hambaksanta.merrycri.MerryCriApp
import com.hambaksanta.merrycri.R
import com.hambaksanta.merrycri.databinding.FragmentLeaderboardBinding
import com.hambaksanta.merrycri.ui.game.GameFragment
import kotlinx.coroutines.launch

/**
 * 친구 트리 하나의 미니게임 점수 순위 화면. 담당: C
 * [ARG_OWNER_UID]로 전달된 트리 주인의 리더보드를 보여주고, '미니게임으로 도전하기'를 누르면
 * 하단 '미니게임' 탭(navigation_game)으로 owner_uid를 같이 넘겨서 그 트리 경쟁 모드를 바로 시작한다
 * — 끝나면 이 화면 점수도 갱신된다.
 */
class LeaderboardFragment : Fragment() {
    private var _binding: FragmentLeaderboardBinding? = null
    private val binding get() = requireNotNull(_binding)
    private val app get() = requireActivity().application as MerryCriApp
    private val ownerUid get() = arguments?.getString(ARG_OWNER_UID).orEmpty()
    private val ownerNickname get() = arguments?.getString(ARG_OWNER_NICKNAME).orEmpty()
    private val viewModel by viewModels<LeaderboardViewModel> {
        LeaderboardViewModel.factory(app.repository, ownerUid)
    }
    private val adapter by lazy { ScoreAdapter(viewModel.myUid) }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentLeaderboardBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.leaderboardTitle.text = getString(R.string.leaderboard_title_format, ownerNickname)
        binding.scoreRecycler.layoutManager = LinearLayoutManager(requireContext())
        binding.scoreRecycler.adapter = adapter
        binding.playButton.setOnClickListener {
            findNavController().navigate(
                R.id.navigation_game,
                bundleOf(
                    GameFragment.ARG_OWNER_UID to ownerUid,
                    GameFragment.ARG_OWNER_NICKNAME to ownerNickname,
                ),
            )
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect(::render)
            }
        }
    }

    private fun render(state: LeaderboardUiState) {
        adapter.submitList(state.scores)
        binding.scoreRecycler.isVisible = state.scores.isNotEmpty()
        binding.leaderboardEmptyText.isVisible = !state.loading && state.scores.isEmpty()
        binding.leaderboardSubtitle.isVisible = state.scores.isNotEmpty()
        binding.leaderboardSubtitle.text =
            getString(R.string.leaderboard_subtitle_format, state.scores.size)
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    companion object {
        const val ARG_OWNER_UID = "owner_uid"
        const val ARG_OWNER_NICKNAME = "owner_nickname"
    }
}
