// ui/tree/TreeFragment.kt
package com.hambaksanta.merrycri.ui.tree

import android.animation.ValueAnimator
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.forEach
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import androidx.activity.addCallback
import androidx.core.animation.doOnEnd
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.firebase.auth.FirebaseAuth
import androidx.navigation.fragment.findNavController
import androidx.navigation.navOptions
import com.hambaksanta.merrycri.BuildConfig
import com.hambaksanta.merrycri.MerryCriApp
import com.hambaksanta.merrycri.R
import com.hambaksanta.merrycri.data.AuthState
import com.hambaksanta.merrycri.data.TreeStageStore
import com.hambaksanta.merrycri.notify.NotificationInbox
import com.hambaksanta.merrycri.data.model.Letter
import com.hambaksanta.merrycri.data.model.Ornament
import com.hambaksanta.merrycri.databinding.DialogTreeRankingBinding
import com.hambaksanta.merrycri.databinding.FragmentTreeBinding
import com.hambaksanta.merrycri.ui.intro.IntroFragment
import com.hambaksanta.merrycri.ui.intro.IntroHandoff
import com.hambaksanta.merrycri.ui.leaderboard.ScoreAdapter
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.max
import kotlin.math.min

/**
 * 내 트리 홈. 담당: A
 *
 * 첫 화면처럼 단계별 하늘이 화면을 꽉 채우고, 트리 밑동이 하늘 그림의 땅에 닿게 놓는다.
 * - 내가 받은 장식(ornaments/{내 uid})을 실시간으로 받아 트리 단계·장식·진행바를 바꾼다
 * - [받은 편지] 버튼, 우체통, 트리의 장식을 누르면 편지 시트(TreeLettersSheet)가 열린다
 *   12/25(config/openAt) 전에는 서버가 읽기를 막으므로 잠금 안내를, 그 뒤에는 편지 목록을 보여준다
 * - 오른쪽 위 [순위]: 친구들이 내 트리에서 낸 미니게임 최고점 팝업 (#50)
 * - 상태바 색도 하늘 맨 위 색에 맞춘다 (다른 탭으로 가면 원래대로)
 * - 마지막으로 본 단계보다 트리가 자랐으면 첫 화면 성장 연출(눈보라 → 편지를 맞고 커짐)을 띄운다
 * - 첫 화면에서 눈보라가 덮인 채로 넘어오면(IntroHandoff) 그대로 덮고 있다가, 내 트리를 불러오면 걷어 낸다
 *   덮여 있는 동안은 화면·하단 탭·뒤로 가기 모두 막는다
 */
class TreeFragment : Fragment() {
    private var _binding: FragmentTreeBinding? = null
    private val binding get() = requireNotNull(_binding)
    private val app get() = requireActivity().application as MerryCriApp

    /** slot 순서로 정렬한 내 장식 = 받은 편지 */
    /** 받은 편지 장식 전부 (편지 한 통마다 하나, 도착 순서) */
    private var ornaments: List<Ornament> = emptyList()
    /** 지금 내 트리 단계 (받은 편지 수로 정해짐) */
    private var stage = 0
    /** [A] 화살표로 넘겨 보고 있는 단계. 지난 단계 = 그때 달린 편지 앨범, 다음 단계 = 잠긴 미리보기 */
    private var viewStage = 0
    /** 하늘·날씨 그림을 그린 단계 */
    private var shownStage = 0

    /** 한 번 열어 본 편지 목록. 12/25 전이면 null (읽을 수 없음) */
    private var letters: List<Letter>? = null
    /** [C] 닉네임 실시간 반영: 보낸 사람 uid -> 현재 닉네임 캐시 */
    private val senderNicknameCache = mutableMapOf<String, String>()
    private var sheet: TreeLettersSheet? = null
    private var postcard: PostcardDialog? = null
    private val stageStore by lazy { TreeStageStore(requireContext()) }
    private var growCheckRunning = false
    /** 엽서 뒷면 'Dear. ○○'에 쓸 내 닉네임 */
    private var ownerName = ""
    /** uid -> 닉네임. 장식 아래 작게 보여줄 닉네임 캐시 (한 번 찾으면 다시 안 물어봄). 담당: C */
    private val nicknameCache = mutableMapOf<String, String>()
    private var rankingDialog: androidx.appcompat.app.AlertDialog? = null
    private var stormCovered = false
    private var stormAnimator: ValueAnimator? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentTreeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // 다른 탭에 갔다 오면 화면(View)만 새로 만들어지므로 단계·편지 기억도 처음부터
        stage = 0
        viewStage = 0
        shownStage = 0
        letters = null
        binding.treeScene.setBackgroundVisible(false)
        binding.treeScene.setOnMailboxClick { openLetters(null) }
        binding.treeScene.setOnLongClickListener { openLetters(null, bypassLock = true); true }
        binding.buttonRanking.setOnClickListener { openRanking() }
        binding.buttonInbox.setOnClickListener { openInbox() }
        binding.buttonPrevStage.setOnClickListener { browseStage(-1) }
        binding.buttonNextStage.setOnClickListener { browseStage(+1) }
        binding.textMessage.background =
            SpeechBubbleDrawable(ContextCompat.getColor(requireContext(), R.color.white), resources.displayMetrics.density)
        // 알림함 종 위 숫자: 알림이 새로 쌓이거나 알림함을 열면 바로 바뀐다
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                NotificationInbox.refresh(requireContext())
                NotificationInbox.unread.collect(::showInboxBadge)
            }
        }
        if (BuildConfig.DEBUG) {
            // 시연용: 단계 이름을 길게 누르면 한 단계 아래에서 지금 단계로 자라는 연출을 미리 본다
            binding.textStage.setOnLongClickListener {
                openGrowIntro(from = max(1, stage - 1), to = max(2, stage))
                true
            }
        }

        // 하늘을 상태바 뒤까지 그리는 기기(안드로이드 15 이상)에서는 맨 위 줄을 상태바 아래로 내린다
        // (위 여백은 모든 탭 공통 tab_top_space. 이름·단계 글은 alignToGround가 넘김 시계와 트리 사이 가운데에 둔다)
        val tabTop = resources.getDimensionPixelSize(R.dimen.tab_top_space)
        ViewCompat.setOnApplyWindowInsetsListener(binding.layoutTree) { _, insets ->
            topBarY = tabTop + insets.getInsets(WindowInsetsCompat.Type.systemBars()).top
            binding.flipCountdown.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = topBarY }
            binding.buttonRanking.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = topBarY }
            binding.layoutBell.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = topBarY }
            insets
        }
        binding.layoutTree.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> alignToGround() }

        viewLifecycleOwner.lifecycleScope.launch { render(emptyList()) }
        if (IntroHandoff.takeStorm()) coverWithStorm()
        // 덮여 있는 동안 뒤로 가기도 막는다 (그 밖에는 평소처럼)
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, stormCovered) { }
            .also { callback -> backBlocker = callback }
        // 내 이름: 가입할 때 저장된 닉네임으로 '지우님의 트리'
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.settings.nickname.collect { name ->
                    ownerName = name.orEmpty()
                    binding.textOwner.isVisible = !name.isNullOrBlank()
                    binding.textOwner.text = getString(R.string.tree_owner, name.orEmpty())
                }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            val repository = app.repository
            // 익명 로그인이 끝날 때까지 기다린다. 오프라인이면 빈 트리(Lv1)로 둔다
            val auth = repository.authState.first { it != AuthState.Loading }
            val uid = repository.uid ?: FirebaseAuth.getInstance().currentUser?.uid
            if (auth != AuthState.SignedIn || uid == null) {
                clearStorm()
                return@launch
            }
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                repository.observeTreeOrnaments(uid)
                    .catch { emit(emptyList()) }
                    .collect {
                        render(it)
                        clearStorm()
                        checkGrowth(uid, TreeArt.stageOf(it.size))
                        scheduleTutorial()
                    }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        applySystemBars()
    }

    override fun onPause() {
        // 다른 탭(크림색 바탕)으로 갈 때 상태바를 앱 기본값으로 되돌린다
        val window = requireActivity().window
        @Suppress("DEPRECATION")
        window.statusBarColor = ContextCompat.getColor(requireContext(), R.color.cream)
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = true
        super.onPause()
    }

    // ---------------------------------------------------------------- 화면 그리기

    private suspend fun render(list: List<Ornament>) {
        ornaments = list.sortedWith(compareBy({ it.createdAt }, { it.slot }))
        val newStage = TreeArt.stageOf(ornaments.size)
        // 지금 트리를 보고 있었으면(또는 처음) 트리가 자라도 지금 트리를 따라간다
        if (viewStage == 0 || viewStage == stage) viewStage = newStage
        stage = newStage
        showStage()
    }

    /** [A] ← → 화살표: 지난 단계 트리(앨범)와 잠긴 다음 단계 트리를 넘겨 본다 */
    private fun browseStage(step: Int) {
        if (stage == 0) return
        val next = (viewStage + step).coerceIn(1, TreeArt.CAPACITY.size)
        if (next == viewStage) return
        viewStage = next
        app.audio.playSfx(com.hambaksanta.merrycri.core.audio.Sfx.PAPER)
        viewLifecycleOwner.lifecycleScope.launch { showStage() }
        // 트리가 바뀌는 느낌으로 살짝 페이드
        binding.treeScene.alpha = 0.4f
        binding.treeScene.animate().alpha(1f).setDuration(220).start()
    }

    /** [viewStage] 단계를 그린다: 지금 트리 / 지난 트리(그때 달린 편지) / 잠긴 다음 트리(회색, 장식 없음) */
    private suspend fun showStage() = with(binding) {
        val v = viewStage.coerceIn(1, TreeArt.CAPACITY.size)
        if (v != shownStage) {
            shownStage = v
            applyStage(v)
        }
        val locked = v > stage
        val album = if (locked) emptyList() else TreeArt.albumOf(v, ornaments)
        val nicknames = album.map { resolveNickname(it.writerUid) }
        val isNew = album.map { isToday(it.createdAt) }
        treeScene.setOrnaments(
            album.map { it.type },
            onClick = { index -> openLetters(album.getOrNull(index)) },
            onLongClick = { index -> openLetters(album.getOrNull(index), bypassLock = true) },
            nicknames = nicknames,
            isNew = isNew,
        )
        setLockedLook(locked)
        val count = ornaments.size
        treeScene.setMailboxFull(count > 0 && letters?.any { !it.opened } != false)

        textStage.setText(TreeArt.nameRes(v))
        when {
            v == stage -> {
                textMessage.setText(TreeArt.messageRes(v))
                val toNext = TreeArt.lettersToNext(count)
                progressStage.isVisible = toNext > 0
                progressStage.setProgressCompat((TreeArt.progressInStage(count) * 100).toInt(), true)
                textProgress.text =
                    if (toNext > 0) getString(R.string.tree_letters_to_next, toNext) else getString(R.string.tree_max_stage)
            }
            locked -> {
                textMessage.setText(R.string.tree_album_locked_bubble)
                progressStage.isVisible = false
                textProgress.text = getString(R.string.tree_album_locked_progress, TreeArt.startOf(v) - count)
            }
            else -> {
                textMessage.text = getString(R.string.tree_album_past_bubble, album.size)
                progressStage.isVisible = false
                textProgress.text = getString(R.string.tree_album_past_progress, album.size)
            }
        }
        buttonPrevStage.isVisible = v > 1
        buttonNextStage.isVisible = v < TreeArt.CAPACITY.size
        buttonNextStage.contentDescription = getString(
            if (v >= stage) R.string.tree_stage_next_locked_cd else R.string.tree_stage_next_cd,
        )
    }

    /** 잠긴 단계: 트리를 색을 뺀 연한 회색으로 (장식·우체통 포함). 투명도는 건드리지 않음(눈보라·페이드와 겹치지 않게) */
    private fun setLockedLook(locked: Boolean) {
        val scene = binding.treeScene
        if (locked) {
            val washed = android.graphics.ColorMatrix().apply {
                setSaturation(0f)
                // 밝게 바랜 느낌: 색은 70%로 줄이고 흰 쪽으로 70만큼 올린다
                postConcat(
                    android.graphics.ColorMatrix(
                        floatArrayOf(
                            0.7f, 0f, 0f, 0f, 70f,
                            0f, 0.7f, 0f, 0f, 70f,
                            0f, 0f, 0.7f, 0f, 70f,
                            0f, 0f, 0f, 0.85f, 0f,
                        ),
                    ),
                )
            }
            val paint = android.graphics.Paint().apply { colorFilter = android.graphics.ColorMatrixColorFilter(washed) }
            scene.setLayerType(View.LAYER_TYPE_HARDWARE, paint)
        } else if (scene.layerType != View.LAYER_TYPE_NONE) {
            scene.setLayerType(View.LAYER_TYPE_NONE, null)
        }
    }

    /** uid로 닉네임을 찾는다. 실패하면(오프라인 등) 빈 문자열 — 그러면 라벨을 안 그린다. 담당: C */
    private suspend fun resolveNickname(uid: String): String {
        nicknameCache[uid]?.let { return it }
        val nickname = runCatching { app.repository.getUser(uid)?.nickname }.getOrNull().orEmpty()
        if (nickname.isNotBlank()) nicknameCache[uid] = nickname
        return nickname
    }

    /** 한국 시간 기준 오늘 달린 장식인지. 담당: C */
    private fun isToday(createdAt: Long): Boolean {
        if (createdAt <= 0L) return false
        val zone = ZoneId.of("Asia/Seoul")
        val day = Instant.ofEpochMilli(createdAt).atZone(zone).toLocalDate()
        return day == LocalDate.now(zone)
    }

    /** 단계에 따라 하늘·날씨·글자색·상태바를 바꾼다 */
    private fun applyStage(s: Int) = with(binding) {
        imageSky.setImageResource(TreeArt.skyRes(s))
        layoutTree.setBackgroundColor(SKY_TOP[s])
        aurora.isVisible = TreeArt.hasAurora(s)
        weather.setStage(s)
        treeScene.setStage(s)

        // 위 넘김 시계 글자는 밤하늘(Lv4·5)에서 흰색. 이름·단계 글은 늘 밝은 눈밭 위라 진한 글자, 말풍선은 흰 바탕에 진한 글자
        val onDark = s >= 4
        val ink = ContextCompat.getColor(requireContext(), R.color.ink)
        textOwner.setTextColor(ink)
        textStage.setTextColor(ink)
        flipCountdown.setOnDark(onDark)
        (activity as? com.hambaksanta.merrycri.MainActivity)?.setTreeBackdrop(groundFill(s))
        viewGround.background = groundFill(s)
        progressStage.trackColor = 0x331E2A28
        textProgress.setTextColor(ink)
        if (isResumed) applySystemBars()
    }

    private fun applySystemBars() {
        if (shownStage == 0) return
        val window = requireActivity().window
        @Suppress("DEPRECATION")
        window.statusBarColor = SKY_TOP[shownStage]
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = shownStage <= 3
    }

    /**
     * 화면 배치 (모두 화면 크기에 비례 → 폰·태블릿이 같은 비율로 보인다)
     * 1) 맨 위 줄: [알림] 종 · 넘김 시계 · [순위] 트로피 (placeTopBar)
     * 2) 아래 눈밭: 이름·단계·진행바. 이 글이 눈밭 위에 오도록 하늘 그림을 위로 올리고, 드러난 아래는 눈밭 색으로
     * 3) 트리: 시계 아래부터 땅까지 꽉 차게, 밑동은 하늘 그림의 땅(y=334/380)에
     * 4) 말풍선: 트리 오른쪽 위 (placeBubble)
     */
    private fun alignToGround() {
        val b = _binding ?: return
        val sky = b.imageSky
        val scene = b.treeScene
        val root = b.layoutTree
        if (root.width == 0 || root.height == 0) return
        val density = resources.displayMetrics.density
        if (sky.width == 0 || sky.height == 0) return

        // 1) 맨 위 줄
        if (placeTopBar(root.width, density)) return
        val clockBottom = b.flipCountdown.bottom.toFloat()
        val headerH = b.layoutHeader.height.toFloat()
        if (headerH <= 0f) return

        // 2) 아래 눈밭의 이름·단계 글과 땅 높이. 하늘 그림(centerCrop)의 땅이 그보다 아래면 그만큼 그림을 올린다
        val scale = max(sky.width / ART_W, sky.height / ART_H)
        val naturalGround = (sky.height - ART_H * scale) / 2f + GROUND_Y * scale
        val headerTop = root.height - BOTTOM_PAD_DP * density - headerH
        val groundY = min(naturalGround, headerTop - GROUND_GAP_DP * density)
        val shift = naturalGround - groundY
        sky.translationY = -shift
        val groundH = if (shift > 0f) shift.toInt() + (2 * density).toInt() else 0
        if (b.viewGround.layoutParams.height != groundH) {
            b.viewGround.updateLayoutParams<ViewGroup.LayoutParams> { height = groundH }
        }
        val headerLp = b.layoutHeader.layoutParams as ViewGroup.MarginLayoutParams
        if (kotlin.math.abs(headerLp.topMargin - headerTop.toInt()) > 1) {
            b.layoutHeader.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = headerTop.toInt() }
            return // 다시 그려진 뒤 이어서
        }

        // 3) 트리를 크게: 넘김 시계 아래부터 땅까지 꽉 차게. 너무 넓으면 화면 폭의 1.12배까지 (우체통은 보이게)
        val maxH = (groundY - clockBottom - TREE_TOP_GAP_DP * density) / (TreeArt.TREE_BASE_Y - TREE_TOP_FRACTION)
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

        // 4) 말풍선, 양옆 화살표(트리 높이 가운데)
        val treeTop = groundY - sceneH * (TreeArt.TREE_BASE_Y - TREE_TOP_FRACTION)
        val arrowY = (treeTop + groundY) / 2f - 26 * density
        b.buttonPrevStage.translationY = arrowY
        b.buttonNextStage.translationY = arrowY
        placeBubble(root.width, (scene.left + scene.right) / 2f, sceneW, treeTop, groundY, clockBottom, density)
    }

    /**
     * 트리 오른쪽 위에 말풍선. 꼬리(왼쪽 아래)가 트리 쪽을 향하고, 화면 오른쪽 끝·넘김 시계와는 겹치지 않게.
     * 위치는 translation으로만 옮긴다 (다시 배치하지 않음)
     */
    private fun placeBubble(rootW: Int, treeCenterX: Float, sceneW: Int, treeTop: Float, groundY: Float, clockBottom: Float, density: Float) {
        val bubble = _binding?.textMessage ?: return
        if (bubble.width == 0) return
        val edge = 14 * density
        val x = (treeCenterX + sceneW * BUBBLE_X_FRACTION).coerceAtMost(rootW - edge - bubble.width).coerceAtLeast(edge)
        val bottom = treeTop + (groundY - treeTop) * BUBBLE_Y_FRACTION
        val y = (bottom - bubble.height).coerceAtLeast(clockBottom + 8 * density)
        bubble.translationX = x
        bubble.translationY = y
        bubble.visibility = View.VISIBLE // 자리를 잡은 뒤에 보인다 (처음 왼쪽 위에 잠깐 보이지 않게)
    }

    /** 상태바 아래 맨 위 줄의 높이 (insets를 받으면 정해짐) */
    private var topBarY = 0

    /**
     * 맨 위 줄: 왼쪽 [알림] 종 · 가운데 넘김 시계 · 오른쪽 [순위] 트로피.
     * 종·트로피 크기는 화면 폭에 비례(태블릿 93dp, 폰은 그만큼 작게), 시계는 둘 사이 폭에 맞춰 카드 크기가 정해진다.
     * 종·트로피는 시계 높이의 가운데에 맞춘다. 레이아웃을 바꿨으면 true.
     */
    private fun placeTopBar(rootWidth: Int, density: Float): Boolean {
        val b = _binding ?: return false
        val icon = (rootWidth * ICON_FRACTION).coerceIn(MIN_ICON_DP * density, MAX_ICON_DP * density).toInt()
        val edge = (6 * density).toInt()
        // 아이콘과 시계 사이 틈도 화면 폭에 비례 (좁은 폰에서도 붙어 보이지 않게)
        val gap = max(12 * density, rootWidth * ICON_GAP_FRACTION).toInt()
        val side = edge + icon + gap
        var changed = false
        val clockLp = b.flipCountdown.layoutParams as ViewGroup.MarginLayoutParams
        if (clockLp.leftMargin != side || clockLp.rightMargin != side) {
            b.flipCountdown.updateLayoutParams<ViewGroup.MarginLayoutParams> { leftMargin = side; rightMargin = side }
            changed = true
        }
        val clockH = b.flipCountdown.height
        val iconTop = topBarY + if (clockH > icon) (clockH - icon) / 2 else 0
        for (corner in listOf(b.layoutBell, b.buttonRanking)) {
            val lp = corner.layoutParams as ViewGroup.MarginLayoutParams
            if (lp.width != icon || lp.height != icon || lp.topMargin != iconTop) {
                corner.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                    width = icon
                    height = icon
                    topMargin = iconTop
                }
                changed = true
            }
        }
        return changed
    }

    /** 하늘 그림 맨 아래 눈밭 색 → 트리 탭에서 하단 탭 둘레 바탕 (Lv4·5는 가운데가 불빛에 물들어 있어 가로로 이어 칠함) */
    private fun groundFill(stage: Int): android.graphics.drawable.Drawable = when (stage) {
        4 -> GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xFFD8CCE2.toInt(), 0xFFE6CDC6.toInt(), 0xFFD8CCE2.toInt()))
        5 -> GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xFFBABDDD.toInt(), 0xFFD3C5BF.toInt(), 0xFFBABDDD.toInt()))
        else -> ColorDrawable(GROUND_COLORS[stage.coerceIn(1, 3)])
    }

    // ---------------------------------------------------------------- 첫 화면에서 이어받은 눈보라

    private var backBlocker: androidx.activity.OnBackPressedCallback? = null

    private fun bottomNav(): BottomNavigationView? = activity?.findViewById(R.id.bottom_navigation)

    /** 트리·머리글·버튼은 숨기고, 첫 화면과 같은 진하기로 덮는다. 하단 탭도 숨김 (첫 화면처럼 전체 화면) */
    private fun coverWithStorm() = with(binding) {
        stormCovered = true
        viewStormCover.isVisible = true
        viewStormCover.alpha = IntroHandoff.WHITEOUT_MAX
        weatherStorm.isVisible = true
        weatherStorm.setStorm(1f)
        stormContent().forEach { it.alpha = 0f }
        bottomNav()?.isVisible = false
        viewLifecycleOwner.lifecycleScope.launch {
            delay(STORM_LOADING_HINT_MS)
            if (stormCovered && stormAnimator == null) {
                textStormLoading.isVisible = true
                textStormLoading.animate().alpha(1f).setDuration(250L).start()
            }
        }
        // 끝내 못 불러와도 갇히지 않게
        viewLifecycleOwner.lifecycleScope.launch {
            delay(STORM_MAX_MS)
            clearStorm()
        }
    }

    /** 눈보라를 걷어 내며 내 트리를 보여준다. 하단 탭은 걷히는 동안 서서히 나타나고, 다 걷히면 누를 수 있다 */
    private fun clearStorm() {
        val b = _binding ?: return
        if (!stormCovered || stormAnimator != null) return
        stormContent().forEach { it.alpha = 1f }
        val nav = bottomNav()
        nav?.let {
            it.alpha = 0f
            it.isVisible = true
            it.menu.forEach { item -> item.isEnabled = false }
        }
        val startLoading = b.textStormLoading.alpha
        stormAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = STORM_CLEAR_MS
            addUpdateListener { anim ->
                val p = anim.animatedValue as Float
                val e = ((1 - kotlin.math.cos(Math.PI * p)) / 2).toFloat()
                _binding?.let { v ->
                    v.viewStormCover.alpha = IntroHandoff.WHITEOUT_MAX * (1 - e)
                    v.weatherStorm.setStorm(1 - p)
                    v.textStormLoading.alpha = startLoading * (1 - min(1f, p * 3))
                }
                nav?.alpha = e
            }
            doOnEnd { endStorm() }
            start()
        }
    }

    private fun endStorm() {
        stormCovered = false
        backBlocker?.isEnabled = false
        _binding?.let { v ->
            v.viewStormCover.isVisible = false
            v.weatherStorm.setStorm(0f)
            v.weatherStorm.isVisible = false
            v.textStormLoading.isVisible = false
        }
        bottomNav()?.let { nav ->
            nav.alpha = 1f
            nav.isVisible = true
            nav.menu.forEach { item -> item.isEnabled = true }
        }
    }

    private fun stormContent(): List<View> = with(binding) {
        listOf(treeScene, layoutHeader, textMessage, flipCountdown, buttonRanking, layoutBell, buttonPrevStage, buttonNextStage)
    }

    // ---------------------------------------------------------------- 성장 연출

    /** 마지막으로 성장 연출을 본 단계보다 지금이 높으면 연출을 띄운다. 처음이면 지금 단계를 기준으로 저장만 */
    private fun checkGrowth(uid: String, now: Int) {
        if (growCheckRunning) return
        growCheckRunning = true
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val seen: Int = stageStore.seenStage(uid)?.takeIf { it <= now }
                    ?: run { stageStore.setSeenStage(uid, now); now }
                if (now > seen && canOpenGrowIntro()) {
                    // 먼저 '봤음'으로 저장해 두어, 연출을 건너뛰어도 다시 뜨지 않게
                    stageStore.setSeenStage(uid, now)
                    openGrowIntro(seen, now)
                }
            } finally {
                growCheckRunning = false
            }
        }
    }

    /** 트리 탭이 맨 앞이고 편지 시트·순위 팝업이 닫혀 있을 때만 (알림으로 이미 성장 연출이 떠 있으면 건너뜀) */
    private fun canOpenGrowIntro(): Boolean =
        _binding != null && sheet?.isShowing != true && postcard?.isShowing != true && inboxDialog?.isShowing != true && rankingDialog?.isShowing != true &&
            findNavController().currentDestination?.id == R.id.navigation_tree

    private fun openGrowIntro(from: Int, to: Int) {
        if (!canOpenGrowIntro()) return
        val nav = findNavController()
        nav.navigate(
            R.id.introFragment,
            IntroFragment.growArgs(from, to),
            navOptions {
                anim {
                    enter = android.R.anim.fade_in
                    exit = android.R.anim.fade_out
                    popEnter = android.R.anim.fade_in
                    popExit = android.R.anim.fade_out
                }
            },
        )
    }

    // ---------------------------------------------------------------- 편지

    /**
     * 받은 편지를 연다.
     * - 장식을 누름([target] 있음): 그 장식의 엽서 한 장만 팝업 (PostcardDialog)
     * - 우체통·[받은 편지]([target] 없음): 엽서 모음 시트 (두 줄 격자, 도착한 순서)
     * 편지가 없거나 12/25 전이면 시트에 안내를 띄운다.
     * [bypassLock]: 트리를 길게 눌렀을 때(시연용)만 true. 12/25 전이어도 서버에 실제로 물어본다.
     *   (서버 config/openAt 값 자체가 시연 중에만 당겨져 있는 걸 전제로 함. 담당: C, 시연 임시 기능)
     */
    private fun openLetters(target: Ornament?, bypassLock: Boolean = false) {
        if (sheet?.isShowing == true || postcard?.isShowing == true) return
        val count = ornaments.size
        if (count == 0) {
            newSheet().showEmpty()
            return
        }
        // 길게 누른 게 아니면 서버에 물어보지도 않고 바로 잠금 안내 (짧게 누르는 기존 동작은 그대로 유지)
        if (!bypassLock && daysToChristmas() > 0) {
            newSheet().showLocked(count, daysToChristmas(), target?.type)
            return
        }
        letters?.let { cached ->
            showLetters(cached, target)
            return
        }
        val s = if (target == null) newSheet().also { it.showLoading(count) } else null
        viewLifecycleOwner.lifecycleScope.launch {
            runCatching { app.repository.getReceivedLetters() }
                .onSuccess { fetched ->
                    val list = withCurrentSenderNicknames(fetched)
                    letters = list
                    render(ornaments)
                    if (s == null) showLetters(list, target) else if (sheet === s) s.showLetters(list)
                }
                .onFailure { error ->
                    val shown = s?.takeIf { sheet === it } ?: newSheet()
                    if (error.isPermissionDenied()) shown.showLocked(count, daysToChristmas(), target?.type) else shown.showError()
                }
        }
    }

    /** [C] 닉네임 실시간 반영: 보낸 사람이 그 뒤 닉네임을 바꿨으면 저장된 값 대신 지금 닉네임으로 보여준다 */
    private suspend fun withCurrentSenderNicknames(list: List<Letter>): List<Letter> = list.map { letter ->
        val senderUid = letter.senderUid
        if (senderUid.isBlank()) return@map letter
        val nickname = senderNicknameCache[senderUid]
            ?: runCatching { app.repository.getUser(senderUid)?.nickname }.getOrNull()
                ?.also { senderNicknameCache[senderUid] = it }
        if (nickname != null && nickname != letter.senderNickname) letter.copy(senderNickname = nickname) else letter
    }

    private fun showLetters(list: List<Letter>, target: Ornament?) {
        val one = findLetter(list, target)
        if (target != null && one != null) showPostcard(one) else newSheet().showLetters(list)
    }

    private fun newSheet(): TreeLettersSheet {
        sheet?.dismiss()
        val s = TreeLettersSheet(
            context = requireContext(),
            ownerName = ownerName,
            onOpenLetter = ::markOpened,
        )
        sheet = s
        s.setOnDismissListener { if (sheet === s) sheet = null }
        s.show()
        return s
    }

    private fun showPostcard(letter: Letter) {
        val dialog = PostcardDialog(requireContext(), letter, ownerName, ::markOpened)
        postcard = dialog
        dialog.setOnDismissListener { if (postcard === dialog) postcard = null }
        dialog.show()
    }

    // ---------------------------------------------------------------- 첫 시작 튜토리얼 (A)

    private var tutorial: TreeTutorial.Overlay? = null
    private var tutorialScheduled = false
    private var tutorialBack: androidx.activity.OnBackPressedCallback? = null

    /** 처음 한 번: 눈보라가 걷히고 트리가 자리를 잡은 뒤 안내를 띄운다 (성장 연출·팝업이 떠 있으면 다음 기회에) */
    private fun scheduleTutorial() {
        if (tutorialScheduled || tutorial != null || TreeTutorial.isDone(requireContext())) return
        tutorialScheduled = true
        binding.root.postDelayed({
            tutorialScheduled = false
            if (_binding == null) return@postDelayed
            if (stormCovered) { scheduleTutorial(); return@postDelayed } // 눈보라가 아직 걷히는 중이면 조금 뒤에
            if (!canOpenGrowIntro() || TreeTutorial.isDone(requireContext())) return@postDelayed
            startTutorial()
        }, TUTORIAL_DELAY_MS)
    }

    private fun startTutorial() {
        val b = _binding ?: return
        val steps = listOf(
            TreeTutorial.Step({ b.flipCountdown }, getString(R.string.tutorial_countdown_title), getString(R.string.tutorial_countdown_body)),
            TreeTutorial.Step({ b.treeScene }, getString(R.string.tutorial_tree_title), getString(R.string.tutorial_tree_body)),
            TreeTutorial.Step({ b.buttonNextStage }, getString(R.string.tutorial_album_title), getString(R.string.tutorial_album_body)),
            TreeTutorial.Step({ b.treeScene.mailboxTarget() }, getString(R.string.tutorial_mailbox_title), getString(R.string.tutorial_mailbox_body)),
            TreeTutorial.Step({ b.layoutBell }, getString(R.string.tutorial_inbox_title), getString(R.string.tutorial_inbox_body)),
            TreeTutorial.Step({ b.buttonRanking }, getString(R.string.tutorial_ranking_title), getString(R.string.tutorial_ranking_body)),
            TreeTutorial.Step(
                { bottomNav()?.findViewById(R.id.navigation_friends) },
                getString(R.string.tutorial_friends_title),
                getString(R.string.tutorial_friends_body),
            ),
        )
        TreeTutorial.markDone(requireContext()) // 중간에 앱을 꺼도 다시 뜨지 않게 (설정에서 다시 볼 수 있음)
        tutorial = TreeTutorial.show(requireActivity(), steps) {
            tutorial = null
            tutorialBack?.remove()
            tutorialBack = null
        } ?: return
        tutorialBack = requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner) { tutorial?.finish() }
    }

    // ---------------------------------------------------------------- 알림함 (A)

    private var inboxDialog: NotificationsDialog? = null

    /** 푸시로 보낸 알림을 모아 본다. 열면 전부 확인함 + 휴대폰 알림창·앱 아이콘 뱃지 지움 */
    private fun openInbox() {
        if (inboxDialog?.isShowing == true) return
        val dialog = NotificationsDialog(requireContext())
        inboxDialog = dialog
        dialog.setOnDismissListener { if (inboxDialog === dialog) inboxDialog = null }
        dialog.show()
    }

    private fun showInboxBadge(count: Int) {
        val b = _binding ?: return
        b.textInboxBadge.isVisible = count > 0
        b.textInboxBadge.text = if (count > 99) "99+" else count.toString()
        b.buttonInbox.contentDescription =
            if (count > 0) getString(R.string.inbox_cd_unread, count) else getString(R.string.inbox_cd)
    }

    // ---------------------------------------------------------------- 순위 (#50)

    /** 내 트리 미니게임 순위 팝업. 열려 있는 동안 점수가 바뀌면 바로 반영하고, [닫기]로 닫는다 */
    private fun openRanking() {
        val myUid = app.repository.uid ?: FirebaseAuth.getInstance().currentUser?.uid ?: return
        val dialogBinding = DialogTreeRankingBinding.inflate(layoutInflater)
        val adapter = ScoreAdapter(myUid)
        dialogBinding.listRanking.layoutManager = LinearLayoutManager(requireContext())
        dialogBinding.listRanking.adapter = adapter
        val job = viewLifecycleOwner.lifecycleScope.launch {
            app.repository.observeScores(myUid)
                .catch { emit(emptyList()) }
                .collect { scores ->
                    adapter.submitList(scores)
                    dialogBinding.listRanking.isVisible = scores.isNotEmpty()
                    dialogBinding.textRankingEmpty.isVisible = scores.isEmpty()
                }
        }
        rankingDialog = MaterialAlertDialogBuilder(requireContext())
            .setView(dialogBinding.root)
            .setPositiveButton(R.string.tree_ranking_close, null)
            .setOnDismissListener { job.cancel() }
            .show()
    }

    /** 장식 → 편지: 편지와 장식은 한 번에 저장돼 만든 시각(서버 시간)이 같다 */
    private fun findLetter(list: List<Letter>, target: Ornament?): Letter? {
        target ?: return null
        // [A] 편지별 장식이면 편지 id로 정확히, 예전 장식이면 시각·장식 종류로 찾는다
        target.letterId?.let { id -> list.firstOrNull { it.id == id }?.let { return it } }
        return list.firstOrNull { it.createdAt == target.createdAt }
            ?: list.filter { it.ornamentType == target.type }.minByOrNull { kotlin.math.abs(it.createdAt - target.createdAt) }
    }

    private fun markOpened(letter: Letter) {
        if (letter.opened) return
        letters = letters?.map { if (it.id == letter.id) it.copy(opened = true) else it }
        viewLifecycleOwner.lifecycleScope.launch {
            render(ornaments)
            runCatching { app.repository.markLetterOpened(letter.id) }
        }
    }

    /** 12/25 전에는 보안 규칙이 letters 읽기를 막는다 → 'Permission denied' */
    private fun Throwable.isPermissionDenied(): Boolean =
        generateSequence(this) { it.cause }.any { it.message?.contains("ermission denied") == true }

    private fun daysToChristmas(): Long {
        val today = LocalDate.now(ZoneId.of("Asia/Seoul"))
        return ChronoUnit.DAYS.between(today, LocalDate.of(today.year, 12, 25))
    }

    override fun onDestroyView() {
        stormAnimator?.removeAllListeners(); stormAnimator?.cancel(); stormAnimator = null
        if (stormCovered) endStorm() // 하단 탭이 숨은 채로 남지 않게
        backBlocker = null
        sheet?.dismiss()
        sheet = null
        postcard?.dismiss()
        postcard = null
        inboxDialog?.dismiss()
        inboxDialog = null
        tutorial?.let { (it.parent as? ViewGroup)?.removeView(it) }
        tutorial = null
        tutorialBack = null
        rankingDialog = null
        _binding = null
        super.onDestroyView()
    }

    private companion object {
        const val ART_W = 320f
        const val ART_H = 380f
        const val GROUND_Y = 334f
        /** 맨 위 종·트로피 크기 = 화면 폭 × 이 비율 (태블릿 600dp → 90dp, 폰 390dp → 약 58dp) */
        const val TUTORIAL_DELAY_MS = 1600L
        const val ICON_FRACTION = 0.15f
        /** 아이콘과 넘김 시계 사이 틈 = 화면 폭 × 이 비율 (최소 12dp) */
        const val ICON_GAP_FRACTION = 0.035f
        const val MIN_ICON_DP = 46f
        const val MAX_ICON_DP = 93f
        /** 아래 이름·단계 글: 화면 아래(하단 탭 위)에서 띄우는 거리, 땅(트리 밑동)과의 거리 */
        const val BOTTOM_PAD_DP = 44
        const val GROUND_GAP_DP = 60
        /** 넘김 시계와 트리 꼭대기 사이 */
        const val TREE_TOP_GAP_DP = 24
        /** 말풍선: 트리 가운데에서 오른쪽으로 트리 폭의 이만큼, 아래 끝은 트리 꼭대기~땅의 이만큼 */
        const val BUBBLE_X_FRACTION = 0.16f
        const val BUBBLE_Y_FRACTION = 0.3f
        /** 트리 그림에서 가장 높은 곳(별 끝)이 대략 위에서 이만큼 — 트리 크기를 정할 때 씀 */
        const val TREE_TOP_FRACTION = 36f / 380f
        const val MIN_SCENE_DP = 240
        /** 하늘 그림 맨 아래 눈밭 색 (Lv1~3) */
        val GROUND_COLORS = intArrayOf(0, 0xFFD3DAE2.toInt(), 0xFFD2DEE8.toInt(), 0xFFE2D8EA.toInt())
        const val STORM_LOADING_HINT_MS = 350L
        const val STORM_CLEAR_MS = 1100L
        const val STORM_MAX_MS = 6000L
        /** 단계별 하늘 그림(bg_sky_lvN) 맨 위 색 — 상태바·바탕색 */
        val SKY_TOP = intArrayOf(
            0xFF86929F.toInt(),
            0xFF86929F.toInt(),
            0xFF9DB8D0.toInt(),
            0xFF8C9FCC.toInt(),
            0xFF3C3A72.toInt(),
            0xFF0E1536.toInt(),
        )
    }
}
