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
    private var ornaments: List<Ornament> = emptyList()
    private var stage = 0

    /** 한 번 열어 본 편지 목록. 12/25 전이면 null (읽을 수 없음) */
    private var letters: List<Letter>? = null
    private var sheet: TreeLettersSheet? = null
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
        letters = null
        binding.treeScene.setBackgroundVisible(false)
        binding.textDday.text = ddayText()
        binding.buttonLetters.setOnClickListener { openLetters(null) }
        binding.treeScene.setOnMailboxClick { openLetters(null) }
        binding.treeScene.setOnLongClickListener { openLetters(null, bypassLock = true); true }
        binding.buttonRanking.setOnClickListener { openRanking() }
        if (BuildConfig.DEBUG) {
            // 시연용: 단계 이름을 길게 누르면 한 단계 아래에서 지금 단계로 자라는 연출을 미리 본다
            binding.textStage.setOnLongClickListener {
                openGrowIntro(from = max(1, stage - 1), to = max(2, stage))
                true
            }
        }

        // 하늘을 상태바 뒤까지 그리는 기기(안드로이드 15 이상)에서는 머리글을 상태바 아래로 내린다
        val headerTop = (HEADER_TOP_DP * resources.displayMetrics.density).toInt()
        val rankingTop = (RANKING_TOP_DP * resources.displayMetrics.density).toInt()
        ViewCompat.setOnApplyWindowInsetsListener(binding.layoutTree) { _, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.systemBars()).top
            binding.layoutHeader.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = headerTop + top }
            binding.buttonRanking.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = rankingTop + top }
            binding.textDday.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = rankingTop + top }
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
                repository.observeOrnaments(uid)
                    .catch { emit(emptyList()) }
                    .collect {
                        render(it)
                        clearStorm()
                        checkGrowth(uid, TreeArt.stageOf(it.size))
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

    private suspend fun render(list: List<Ornament>) = with(binding) {
        ornaments = list.sortedBy { it.slot }
        val count = ornaments.size
        val newStage = TreeArt.stageOf(count)
        if (newStage != stage) {
            stage = newStage
            applyStage(newStage)
        }
        val nicknames = ornaments.map { resolveNickname(it.writerUid) }
        val isNew = ornaments.map { isToday(it.createdAt) }
        treeScene.setOrnaments(
            ornaments.map { it.type },
            onClick = { index -> openLetters(ornaments.getOrNull(index)) },
            onLongClick = { index -> openLetters(ornaments.getOrNull(index), bypassLock = true) },
            nicknames = nicknames,
            isNew = isNew,
        )
        treeScene.setMailboxFull(count > 0 && letters?.any { !it.opened } != false)

        textStage.setText(TreeArt.nameRes(newStage))
        textMessage.setText(TreeArt.messageRes(newStage))
        val toNext = TreeArt.lettersToNext(count)
        progressStage.isVisible = toNext > 0
        progressStage.setProgressCompat((TreeArt.progressInStage(count) * 100).toInt(), true)
        textProgress.text = if (toNext > 0) getString(R.string.tree_letters_to_next, toNext) else getString(R.string.tree_max_stage)
        buttonLetters.text = if (count > 0) getString(R.string.tree_letters_button, count) else getString(R.string.tree_letters_button_empty)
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

        val onDark = s >= 4
        val text = ContextCompat.getColor(requireContext(), if (onDark) R.color.white else R.color.ink)
        val sub = ContextCompat.getColor(requireContext(), if (onDark) R.color.night_text_muted else R.color.ink_muted)
        textOwner.setTextColor(text)
        textStage.setTextColor(text)
        // 진행바 바탕: 밝은 하늘에는 진한 반투명, 밤하늘에는 흰 반투명
        progressStage.trackColor = if (onDark) 0x40FFFFFF else 0x331E2A28
        textMessage.setTextColor(sub)
        textProgress.setTextColor(text)
        if (isResumed) applySystemBars()
    }

    private fun applySystemBars() {
        if (stage == 0) return
        val window = requireActivity().window
        @Suppress("DEPRECATION")
        window.statusBarColor = SKY_TOP[stage]
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = stage <= 3
    }

    /** 트리 밑동이 하늘 그림의 땅(y=334/380)에 닿게 (하늘은 화면을 꽉 채우도록 centerCrop) */
    private fun alignToGround() {
        val b = _binding ?: return
        val sky = b.imageSky
        val scene = b.treeScene
        if (sky.width == 0 || scene.height == 0) return
        val scale = max(sky.width / ART_W, sky.height / ART_H)
        val groundY = (sky.height - ART_H * scale) / 2f + GROUND_Y * scale
        scene.translationY = groundY - (scene.top + scene.height * TreeArt.TREE_BASE_Y)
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
        listOf(treeScene, layoutHeader, textDday, buttonRanking, buttonLetters)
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
        _binding != null && sheet?.isShowing != true && rankingDialog?.isShowing != true &&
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
     * 받은 편지 시트를 연다. [target]이 있으면(장식을 누름) 그 장식의 편지를 펼쳐 보여준다
     * [bypassLock]: 트리를 길게 눌렀을 때(시연용)만 true. 12/25 전이어도 서버에 실제로 물어본다.
     *   (서버 config/openAt 값 자체가 시연 중에만 당겨져 있는 걸 전제로 함. 담당: C, 시연 임시 기능)
     */
    private fun openLetters(target: Ornament?, bypassLock: Boolean = false) {
        if (sheet?.isShowing == true) return
        val count = ornaments.size
        val s = TreeLettersSheet(
            context = requireContext(),
            ownerName = ownerName,
            onOpenLetter = ::markOpened,
        ).also { sheet = it }
        s.setOnDismissListener { if (sheet === s) sheet = null }
        s.show()

        if (count == 0) {
            s.showEmpty()
            return
        }
        // 길게 누른 게 아니면 서버에 물어보지도 않고 바로 잠금 안내 (짧게 누르는 기존 동작은 그대로 유지)
        if (!bypassLock && daysToChristmas() > 0) {
            s.showLocked(count, daysToChristmas(), target?.type)
            return
        }
        letters?.let { cached ->
            s.showLetters(cached, findLetter(cached, target))
            return
        }
        s.showLoading(count)
        viewLifecycleOwner.lifecycleScope.launch {
            runCatching { app.repository.getReceivedLetters() }
                .onSuccess { list ->
                    letters = list
                    if (sheet === s) s.showLetters(list, findLetter(list, target))
                    render(ornaments)
                }
                .onFailure { error ->
                    if (sheet !== s) return@onFailure
                    if (error.isPermissionDenied()) s.showLocked(count, daysToChristmas(), target?.type) else s.showError()
                }
        }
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

    private fun ddayText(): String {
        val days = daysToChristmas()
        return if (days > 0) getString(R.string.intro_dday, days.toInt()) else getString(R.string.intro_christmas)
    }

    override fun onDestroyView() {
        stormAnimator?.removeAllListeners(); stormAnimator?.cancel(); stormAnimator = null
        if (stormCovered) endStorm() // 하단 탭이 숨은 채로 남지 않게
        backBlocker = null
        sheet?.dismiss()
        sheet = null
        rankingDialog = null
        _binding = null
        super.onDestroyView()
    }

    private companion object {
        const val ART_W = 320f
        const val ART_H = 380f
        const val GROUND_Y = 334f
        const val HEADER_TOP_DP = 76 // fragment_tree.xml의 layout_header marginTop과 같게
        const val RANKING_TOP_DP = 12 // button_ranking·text_dday marginTop과 같게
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
