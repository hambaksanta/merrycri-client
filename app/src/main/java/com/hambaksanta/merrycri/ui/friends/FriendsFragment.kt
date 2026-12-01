// ui/friends/FriendsFragment.kt
package com.hambaksanta.merrycri.ui.friends

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.getSystemService
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.google.android.material.snackbar.Snackbar
import com.hambaksanta.merrycri.MerryCriApp
import com.hambaksanta.merrycri.R
import com.hambaksanta.merrycri.databinding.FragmentFriendsBinding
import com.hambaksanta.merrycri.ui.common.InputBoxAlign
import com.hambaksanta.merrycri.ui.common.TabTop
import com.hambaksanta.merrycri.ui.game.GameFragment
import com.hambaksanta.merrycri.ui.letter.FriendTreeFragment
import com.hambaksanta.merrycri.ui.letter.WriteFragment
import kotlinx.coroutines.launch

/**
 * 친구 목록. 담당: B (위쪽 '내 친구 코드' 카드만 A, #45)
 * 각 친구 트리에서 지금까지 나온 미니게임 1등 점수를 같이 보여주고(담당: C),
 * 카드를 탭하면 그 친구 트리를 구경하러 가고(onFriendTreeClicked),
 * "게임하러 가기" 칩을 누르면 그 친구 트리 경쟁 모드로 하단 '미니게임' 탭(navigation_game)을 띄운다
 * (상단 큰 시작 버튼 + 하단 전체 순위) — 약간의 경쟁심리 자극용.
 */
class FriendsFragment : Fragment() {
    private var _binding: FragmentFriendsBinding? = null
    private val binding get() = requireNotNull(_binding)
    private val app get() = requireActivity().application as MerryCriApp
    private val viewModel by viewModels<FriendsViewModel> {
        FriendsViewModel.factory(app.repository)
    }
    private val friendAdapter = FriendAdapter(
        onTreeClick = ::onFriendTreeClicked,
        onWriteLetterClick = ::onWriteLetterClicked,
        onPlayGameClick = ::onPlayGameClicked,
    )

    /** 가입할 때 저장된 내 친구 코드. 가입 전이면 null (카드 숨김) */
    private var myCode: String? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentFriendsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.friendList.adapter = friendAdapter
        TabTop.apply(binding.root, 0) // [A] 맨 위 여백을 트리 탭과 같게 (상태 표시줄 + 제목 위 tab_top_space)
        InputBoxAlign.match(binding.addFriendButton, binding.friendCodeInputLayout) // [A] [추가]를 입력 상자와 위·아래 딱 맞게
        binding.addFriendButton.setOnClickListener {
            binding.friendCodeInputLayout.error = null
            viewModel.addFriend(binding.friendCodeInput.text?.toString().orEmpty())
        }

        binding.myCodeArea.setOnClickListener { copyMyCode() }
        binding.buttonCopyCode.setOnClickListener { copyMyCode() }
        binding.buttonShareCode.setOnClickListener { shareMyCode() }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.uiState.collect(::render) }
                launch { viewModel.events.collect(::handleEvent) }
                launch {
                    app.settings.friendCode.collect { code ->
                        myCode = code?.takeIf { it.isNotBlank() }
                        binding.cardMyCode.isVisible = myCode != null
                        binding.textMyCode.text = myCode.orEmpty()
                    }
                }
            }
        }
    }

    /** 내 친구 코드를 클립보드에 복사 (담당: A, #45) */
    private fun copyMyCode() {
        val code = myCode ?: return
        val clipboard = requireContext().getSystemService<ClipboardManager>() ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.my_code_clip_label), code))
        // Android 13부터는 시스템이 "복사됨" 알림을 직접 띄우므로 겹치지 않게 그 아래 버전에서만 알린다
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Snackbar.make(binding.root, R.string.my_code_copied, Snackbar.LENGTH_SHORT).show()
        }
    }

    /** 공유 시트로 친구 코드 안내 문구를 보낸다 (카카오톡·문자 등 사용자가 고름) */
    private fun shareMyCode() {
        val code = myCode ?: return
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, getString(R.string.my_code_share_text, code))
        }
        startActivity(Intent.createChooser(send, getString(R.string.my_code_share_title)))
    }

    private fun render(state: FriendsUiState) = with(binding) {
        // [A] 처음 불러올 때, 친구를 추가하는 중, 추가한 뒤 목록을 새로 불러오는 동안 로딩을 띄운다
        loadingIndicator.isVisible = state.isLoading || state.isAdding || state.isRefreshing
        textRefreshing.isVisible = !state.isLoading && (state.isAdding || state.isRefreshing)
        addFriendButton.isEnabled = !state.isAdding && !state.isRefreshing
        friendCodeInput.isEnabled = !state.isAdding
        friendList.isVisible = !state.isLoading && state.friends.isNotEmpty()
        emptyText.isVisible = !state.isLoading && state.friends.isEmpty() && state.error == null
        connectionErrorText.isVisible = state.error == FriendsError.CONNECTION
        friendAdapter.submitList(state.friends)
    }

    private fun handleEvent(event: FriendsEvent) {
        when (event) {
            is FriendsEvent.Added -> {
                binding.friendCodeInput.text?.clear()
                Snackbar.make(
                    binding.root,
                    getString(R.string.friends_add_success, event.nickname),
                    Snackbar.LENGTH_SHORT,
                ).show()
            }
            is FriendsEvent.Error -> {
                val message = when (event.reason) {
                    FriendsError.INVALID_CODE -> R.string.friends_error_invalid_code
                    FriendsError.NOT_FOUND -> R.string.friends_error_not_found
                    FriendsError.SELF -> R.string.friends_error_self
                    FriendsError.ALREADY_ADDED -> R.string.friends_error_already_added
                    FriendsError.CONNECTION -> R.string.friends_error_connection
                }
                binding.friendCodeInputLayout.error = getString(message)
            }
        }
    }

    /** 카드(root)를 눌렀을 때: 그 친구 트리를 구경하는 화면으로 이동한다. */
    private fun onFriendTreeClicked(item: FriendListItem) {
        findNavController().navigate(
            R.id.action_friends_to_friend_tree,
            bundleOf(
                FriendTreeFragment.ARG_OWNER_UID to item.uid,
                FriendTreeFragment.ARG_OWNER_NICKNAME to item.nickname,
            ),
        )
    }

    /** "게임하러 가기" 칩을 눌렀을 때: 하단 '미니게임' 탭(navigation_game)으로 owner_uid를 같이 넘겨서
     * 그 트리 경쟁 모드 시작 화면(상단 큰 버튼 + 하단 전체 순위)으로 이동한다. */
    private fun onPlayGameClicked(item: FriendListItem) {
        findNavController().navigate(
            R.id.navigation_game,
            bundleOf(
                GameFragment.ARG_OWNER_UID to item.uid,
                GameFragment.ARG_OWNER_NICKNAME to item.nickname,
            ),
        )
    }

    /** "편지 쓰기" 칩을 눌렀을 때: 그 친구 코드를 미리 채운 편지 쓰기 화면으로 이동한다. */
    private fun onWriteLetterClicked(item: FriendListItem) {
        findNavController().navigate(
            R.id.action_friends_to_write,
            bundleOf(WriteFragment.ARG_RECIPIENT_CODE to item.friendCode),
        )
    }

    override fun onDestroyView() {
        binding.friendList.adapter = null
        _binding = null
        super.onDestroyView()
    }
}
