// ui/letter/FriendTreeFragment.kt
package com.hambaksanta.merrycri.ui.letter

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.hambaksanta.merrycri.MainActivity
import com.hambaksanta.merrycri.MerryCriApp
import com.hambaksanta.merrycri.R
import com.hambaksanta.merrycri.data.model.Ornament
import com.hambaksanta.merrycri.data.room.SentLetterStore
import com.hambaksanta.merrycri.databinding.FragmentFriendTreeBinding
import com.hambaksanta.merrycri.ui.tree.TreeArt
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.launch

/**
 * 친구 트리를 구경하는 화면. 친구 목록에서 카드를 탭하면 들어오고,
 * [A] 트리 탭처럼 하늘이 화면을 꽉 채우고, 트리 양옆 ← → 로 그 친구의 지난 단계 트리(그때 달린 편지 그대로)와 지금 트리를 넘겨 본다.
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
        skyStage = 0
        binding.buttonPrevStage.setOnClickListener { browseStage(-1) }
        binding.buttonNextStage.setOnClickListener { browseStage(+1) }
        // [A] 하늘을 화면 가득: 트리 탭처럼 하늘·날씨는 따로 깔고, 트리 장면은 트리·장식만
        binding.friendTreeScene.setBackgroundVisible(false)
        applySky(1)

        // 하늘을 상태바 뒤까지 그리는 기기(안드로이드 15 이상)에서는 뒤로가기 버튼을 상태바 아래로 내린다
        val tabTop = resources.getDimensionPixelSize(R.dimen.tab_top_space)
        ViewCompat.setOnApplyWindowInsetsListener(binding.layoutFriendTree) { _, insets ->
            val top = tabTop + insets.getInsets(WindowInsetsCompat.Type.systemBars()).top
            binding.backButton.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = top }
            insets
        }
        binding.layoutFriendTree.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> alignToGround() }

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
        applySky(shown)
        binding.friendTreeScene.setOrnaments(
            sorted.map(Ornament::type),
            onClick = { index -> onOrnamentTapped(sorted.getOrNull(index)) },
            highlighted = sorted.map { it.writerUid == myUid },
            nicknames = nicknames,
            isNew = isNew,
        )
        binding.friendTreeStageText.setText(TreeArt.nameRes(shown))
        val past = shown < stage
        // 자리는 두고 숨긴다 (GONE이면 아래 글 높이가 바뀌어 넘길 때마다 트리 크기가 흔들림)
        b.friendTreeLetterCountText.visibility = if (past) View.VISIBLE else View.INVISIBLE
        b.friendTreeLetterCountText.setText(R.string.friend_tree_album_past)
        b.buttonPrevStage.visibility = if (shown > 1) View.VISIBLE else View.INVISIBLE
        b.buttonNextStage.visibility = if (shown < stage) View.VISIBLE else View.INVISIBLE
    }

    /** 보고 있는 단계가 바뀌면 하늘·날씨·트리 그림·눈밭 색·상태바를 그 단계로 */
    private var skyStage = 0

    private fun applySky(s: Int) {
        val b = _binding ?: return
        b.friendTreeScene.setStage(s)
        if (s == skyStage) return
        skyStage = s
        b.friendTreeSky.setImageResource(TreeArt.skyRes(s))
        b.layoutFriendTree.setBackgroundColor(TreeArt.skyTopColor(s))
        b.friendTreeAurora.isVisible = TreeArt.hasAurora(s)
        b.friendTreeWeather.setStage(s)
        b.friendTreeGround.background = TreeArt.groundFill(s)
        (activity as? MainActivity)?.setTreeBackdrop(TreeArt.groundFill(s))
        if (isResumed) applySystemBars()
    }

    override fun onResume() {
        super.onResume()
        applySystemBars()
    }

    override fun onPause() {
        // 친구 목록(크림색 바탕)으로 돌아갈 때 상태바를 앱 기본값으로 되돌린다 (TreeFragment와 같음)
        val window = requireActivity().window
        @Suppress("DEPRECATION")
        window.statusBarColor = ContextCompat.getColor(requireContext(), R.color.cream)
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = true
        super.onPause()
    }

    private fun applySystemBars() {
        if (skyStage == 0) return
        val window = requireActivity().window
        @Suppress("DEPRECATION")
        window.statusBarColor = TreeArt.skyTopColor(skyStage)
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = skyStage <= 3
    }

    /**
     * 화면 배치 (트리 탭 TreeFragment.alignToGround와 같은 방식 → 폰·태블릿이 같은 비율로 보인다)
     * 1) 아래 눈밭: 이름·단계 글. 이 글이 눈밭 위에 오도록 하늘 그림을 위로 올리고, 드러난 아래는 눈밭 색으로
     * 2) 트리: 뒤로가기 버튼 아래부터 땅까지 꽉 차게, 밑동은 하늘 그림의 땅(y=334/380)에
     * 3) 양옆 화살표: 트리 높이 가운데
     */
    private fun alignToGround() {
        val b = _binding ?: return
        val sky = b.friendTreeSky
        val scene = b.friendTreeScene
        val root = b.layoutFriendTree
        if (root.width == 0 || root.height == 0 || sky.width == 0 || sky.height == 0) return
        val density = resources.displayMetrics.density
        val headerH = b.layoutFriendHeader.height.toFloat()
        if (headerH <= 0f) return

        // 1) 하늘 그림(centerCrop)의 땅이 아래 글보다 아래면 그만큼 그림을 올린다
        val scale = max(sky.width / ART_W, sky.height / ART_H)
        val naturalGround = (sky.height - ART_H * scale) / 2f + GROUND_Y * scale
        val headerTop = root.height - BOTTOM_PAD_DP * density - headerH
        val groundY = min(naturalGround, headerTop - GROUND_GAP_DP * density)
        val shift = naturalGround - groundY
        sky.translationY = -shift
        val groundH = if (shift > 0f) shift.toInt() + (2 * density).toInt() else 0
        if (b.friendTreeGround.layoutParams.height != groundH) {
            b.friendTreeGround.updateLayoutParams<ViewGroup.LayoutParams> { height = groundH }
        }
        val headerLp = b.layoutFriendHeader.layoutParams as ViewGroup.MarginLayoutParams
        if (abs(headerLp.topMargin - headerTop.toInt()) > 1) {
            b.layoutFriendHeader.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = headerTop.toInt() }
            return // 다시 그려진 뒤 이어서
        }

        // 2) 트리를 크게: 뒤로가기 버튼 아래부터 땅까지. 너무 넓으면 화면 폭의 1.12배까지 (우체통은 보이게)
        val topLimit = b.backButton.bottom.toFloat()
        val maxH = (groundY - topLimit - TREE_TOP_GAP_DP * density) / (TreeArt.TREE_BASE_Y - TREE_TOP_FRACTION)
        val w = min(maxH * ART_W / ART_H, root.width * 1.12f).coerceAtLeast(MIN_SCENE_DP * density)
        val sceneW = w.toInt()
        val sceneH = (w * ART_H / ART_W).toInt()
        val lp = scene.layoutParams
        if (lp.width != sceneW || lp.height != sceneH) {
            scene.updateLayoutParams<ViewGroup.LayoutParams> {
                width = sceneW
                height = sceneH
            }
            return // 크기가 바뀐 뒤 다시 불린다
        }
        if (scene.height == 0) return
        scene.translationY = groundY - (scene.top + scene.height * TreeArt.TREE_BASE_Y)

        // 3) 양옆 화살표(트리 높이 가운데)
        val treeTop = groundY - sceneH * (TreeArt.TREE_BASE_Y - TREE_TOP_FRACTION)
        val arrowY = (treeTop + groundY) / 2f - 26 * density
        b.buttonPrevStage.translationY = arrowY
        b.buttonNextStage.translationY = arrowY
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

        // [A] 배치 기준 — 트리 탭(TreeFragment)과 같은 값
        private const val ART_W = 320f
        private const val ART_H = 380f
        private const val GROUND_Y = 334f
        /** 아래 이름·단계 글: 화면 아래(하단 탭 위)에서 띄우는 거리, 땅(트리 밑동)과의 거리 */
        private const val BOTTOM_PAD_DP = 44
        private const val GROUND_GAP_DP = 60
        /** 뒤로가기 버튼과 트리 꼭대기 사이 */
        private const val TREE_TOP_GAP_DP = 24
        /** 트리 그림에서 가장 높은 곳(별 끝)이 대략 위에서 이만큼 */
        private const val TREE_TOP_FRACTION = 36f / 380f
        private const val MIN_SCENE_DP = 240
    }
}
