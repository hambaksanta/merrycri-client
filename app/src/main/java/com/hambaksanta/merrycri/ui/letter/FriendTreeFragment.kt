// ui/letter/FriendTreeFragment.kt
package com.hambaksanta.merrycri.ui.letter

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.hambaksanta.merrycri.MerryCriApp
import com.hambaksanta.merrycri.R
import com.hambaksanta.merrycri.data.model.Ornament
import com.hambaksanta.merrycri.data.room.SentLetterStore
import com.hambaksanta.merrycri.databinding.FragmentFriendTreeBinding
import com.hambaksanta.merrycri.ui.tree.TreeArt
import kotlinx.coroutines.launch

/**
 * 친구 트리를 구경하는 화면. 친구 목록에서 카드를 탭하면 들어오고,
 * '← 뒤로가기'를 누르면 친구 목록으로 돌아간다(popBackStack). 담당: C
 *
 * 장식 중 내가 쓴 편지는 둘레에 불빛을 띄우고, 누르면 내가 쓴 편지를 다시 읽을 수 있다(로컬 사본).
 */
class FriendTreeFragment : Fragment() {
    private var _binding: FragmentFriendTreeBinding? = null
    private val binding get() = requireNotNull(_binding)
    private val app get() = requireActivity().application as MerryCriApp
    private val ownerUid get() = arguments?.getString(ARG_OWNER_UID).orEmpty()
    private val ownerNickname get() = arguments?.getString(ARG_OWNER_NICKNAME).orEmpty()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentFriendTreeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.backButton.setOnClickListener { findNavController().popBackStack() }
        binding.friendTreeTitle.text = getString(R.string.friend_tree_title_format, ownerNickname)

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.repository.observeOrnaments(ownerUid).collect(::render)
            }
        }
    }

    private fun render(ornaments: List<Ornament>) {
        val letterCount = ornaments.size
        val stage = TreeArt.stageOf(letterCount)
        val sorted = ornaments.sortedBy(Ornament::slot)
        val myUid = app.repository.uid
        binding.friendTreeScene.setStage(stage)
        binding.friendTreeScene.setOrnaments(
            sorted.map(Ornament::type),
            onClick = { index -> onOrnamentTapped(sorted.getOrNull(index)) },
            highlighted = sorted.map { it.writerUid == myUid },
        )
        binding.friendTreeStageText.setText(TreeArt.nameRes(stage))
        binding.friendTreeLetterCountText.text = getString(R.string.friends_letter_count, letterCount)
    }

    /** 불빛이 있는(=내가 쓴) 장식만 반응한다. 다른 친구가 쓴 장식은 눌러도 아무 일도 없다. */
    private fun onOrnamentTapped(ornament: Ornament?) {
        val myUid = app.repository.uid ?: return
        if (ornament == null || ornament.writerUid != myUid) return
        viewLifecycleOwner.lifecycleScope.launch {
            val letter = SentLetterStore.find(requireContext(), ownerUid)
            if (letter == null) {
                // 이 기능이 생기기 전에 보낸 편지는 로컬 사본이 없어서 못 보여준다(그 이후에 보낸 편지부터 됨).
                Toast.makeText(requireContext(), R.string.sent_letter_not_found, Toast.LENGTH_SHORT).show()
                return@launch
            }
            SentLetterSheet(requireContext(), ownerNickname, letter).show()
        }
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
