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
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.launch

/**
 * 친구 트리를 구경하는 화면. 친구 목록에서 카드를 탭하면 들어오고,
 * [A] 카드 양옆 ← → 로 그 친구의 지난 단계 트리(그때 달린 편지 그대로)와 지금 트리를 넘겨 본다.
 * '← 뒤로가기'를 누르면 친구 목록으로 돌아간다(popBackStack). 담당: C
 *
 * 장식 중 내가 쓴 편지는 둘레에 불빛을 띄우고, 누르면 내가 쓴 편지를 다시 읽을 수 있다(로컬 사본).
 * 장식 아래에는 쓴 사람 닉네임을 작게 보여주고, 오늘 달린 장식은 위에 '새 편지' 뱃지를 띄운다.
 */
class FriendTreeFragment : Fragment() {
    private var _binding: FragmentFriendTreeBinding? = null
    private val binding get() = requireNotNull(_binding)
    private val app get() = requireActivity().application as MerryCriApp
    private val ownerUid get() = arguments?.getString(ARG_OWNER_UID).orEmpty()
    private val ownerNickname get() = arguments?.getString(ARG_OWNER_NICKNAME).orEmpty()
    /** [A] 이 친구 트리에 달린 편지 장식 전부(도착 순서), 지금 단계, 화살표로 보고 있는 단계 */
    private var ornaments: List<Ornament> = emptyList()
    private var stage = 0
    private var viewStage = 0
    /** uid -> 닉네임. 한 번 찾은 닉네임은 다시 안 물어본다. */
    private val nicknameCache = mutableMapOf<String, String>()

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
        viewStage = 0
        binding.buttonPrevStage.setOnClickListener { browseStage(-1) }
        binding.buttonNextStage.setOnClickListener { browseStage(+1) }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.repository.observeTreeOrnaments(ownerUid).collect { render(it) }
            }
        }
    }

    private suspend fun render(list: List<Ornament>) {
        ornaments = list.sortedBy(Ornament::slot)
        val newStage = TreeArt.stageOf(ornaments.size)
        // 지금 트리를 보고 있었으면(또는 처음) 트리가 자라도 지금 트리를 따라간다
        if (viewStage == 0 || viewStage == stage) viewStage = newStage
        stage = newStage
        showStage()
    }

    /** [A] ← → 화살표: 그동안의 트리(1단계 ~ 지금 단계)를 넘겨 본다. 각 트리에는 그 단계 때 달린 편지가 그대로 */
    private fun browseStage(step: Int) {
        if (stage == 0) return
        val next = (viewStage + step).coerceIn(1, stage)
        if (next == viewStage) return
        viewStage = next
        app.audio.playSfx(com.hambaksanta.merrycri.core.audio.Sfx.PAPER)
        viewLifecycleOwner.lifecycleScope.launch { showStage() }
        binding.friendTreeScene.alpha = 0.4f
        binding.friendTreeScene.animate().alpha(1f).setDuration(220).start()
    }

    private suspend fun showStage() {
        val b = _binding ?: return
        val shown = viewStage.coerceIn(1, maxOf(1, stage))
        // [A] 그 단계 트리에 달린 편지만 (단계마다 그때 도착한 편지들이 따로 달린다)
        val sorted = TreeArt.albumOf(shown, ornaments)
        val myUid = app.repository.uid
        val nicknames = sorted.map { resolveNickname(it.writerUid) }
        val isNew = sorted.map { isToday(it.createdAt) }
        if (_binding == null) return
        binding.friendTreeScene.setStage(shown)
        binding.friendTreeScene.setOrnaments(
            sorted.map(Ornament::type),
            onClick = { index -> onOrnamentTapped(sorted.getOrNull(index)) },
            highlighted = sorted.map { it.writerUid == myUid },
            nicknames = nicknames,
            isNew = isNew,
        )
        binding.friendTreeStageText.setText(TreeArt.nameRes(shown))
        val past = shown < stage
        b.friendTreeLetterCountText.visibility = if (past) View.VISIBLE else View.GONE
        b.friendTreeLetterCountText.text = getString(R.string.tree_album_past_progress, sorted.size)
        b.buttonPrevStage.visibility = if (shown > 1) View.VISIBLE else View.INVISIBLE
        b.buttonNextStage.visibility = if (shown < stage) View.VISIBLE else View.INVISIBLE
    }

    /** uid로 닉네임을 찾는다. 실패하면(오프라인 등) 빈 문자열 — 그러면 라벨을 안 그린다. */
    private suspend fun resolveNickname(uid: String): String {
        nicknameCache[uid]?.let { return it }
        val nickname = runCatching { app.repository.getUser(uid)?.nickname }.getOrNull().orEmpty()
        if (nickname.isNotBlank()) nicknameCache[uid] = nickname
        return nickname
    }

    /** 한국 시간 기준 오늘 달린 장식인지. */
    private fun isToday(createdAt: Long): Boolean {
        if (createdAt <= 0L) return false
        val zone = ZoneId.of("Asia/Seoul")
        val day = Instant.ofEpochMilli(createdAt).atZone(zone).toLocalDate()
        return day == LocalDate.now(zone)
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
