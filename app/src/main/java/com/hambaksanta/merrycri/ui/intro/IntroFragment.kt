// ui/intro/IntroFragment.kt
package com.hambaksanta.merrycri.ui.intro

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.graphics.Outline
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.LinearInterpolator
import android.widget.ImageView
import androidx.core.animation.doOnEnd
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.core.view.doOnLayout
import androidx.activity.addCallback
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.navigation.navOptions
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.firebase.auth.FirebaseAuth
import com.hambaksanta.merrycri.MerryCriApp
import com.hambaksanta.merrycri.R
import com.hambaksanta.merrycri.core.audio.Sfx
import com.hambaksanta.merrycri.data.AuthState
import com.hambaksanta.merrycri.data.TreeStageStore
import com.hambaksanta.merrycri.data.model.Ornament
import com.hambaksanta.merrycri.databinding.FragmentIntroBinding
import com.hambaksanta.merrycri.ui.tree.TreeArt
import com.hambaksanta.merrycri.ui.tree.TreeSceneView
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * 앱 첫 화면. 담당: A
 *
 * [첫 실행 · 모두 같은 시연]
 * 1. 시스템 스플래시의 편지 트리 아이콘에서 이어서, 봉투 속 트리만 흔들 → 봉투가 내려감 → 트리가 점프해 땅에 뿌리내림 (Lv1)
 * 2. 우체통에서 편지가 한 통씩 날아와 트리에 톡 맞을 때마다 한 단계씩 자라 Lv5 세계수까지 (단계마다 편지 한 통)
 * 3. 장식이 톡톡 달리고 "친구들의 편지가 모이면 이렇게 자라요"
 *    - 신규 사용자: 여기서 [내 트리 만들기] → 닫히면 온보딩
 *    - 기존 사용자: "화면을 눌러 내 트리 보기"를 띄우고 기다린다. 눌러야만 방울 소리와 함께 눈보라가 몰아쳐 화면을 덮는다
 * 4. 눈보라가 다 덮은 순간 (내 트리를 아직 못 불러왔으면 '트리를 불러오고 있어요…'를 띄우고 기다림)
 *    - 단계 변화 없음: 중간 화면 없이 바로 트리 탭으로 넘어가고, 트리 탭이 눈보라를 걷어 낸다 (IntroHandoff)
 *    - 지난번에 본 뒤 단계가 올랐음: 눈보라가 걷힌 자리에서 예전 단계의 내 트리가 편지를 맞으며 지금 단계까지 자람 → 트리 탭
 *
 * [성장 연출 · MODE_GROW] 트리 단계가 오른 알림을 누르거나, 트리 탭에서 단계가 오른 것을 발견했을 때.
 *    시연 없이 눈보라가 걷히며 예전 단계의 내 트리 → 편지를 맞고 새 단계로 자람 → 닫히면 원래 화면
 *
 * 움직임은 웹 시안과 같은 시간표를 render(t) 한 곳에서 그린다.
 * 누르기(뒤로 가기 포함): 시연 중·시연 뒤에는 눈보라 시작(신규 사용자는 닫힘), 눈보라·성장 중에는 막힘(끝까지 보게), 다 자란 뒤에는 트리 탭으로.
 * 기기에서 애니메이션을 끈 경우 마지막 장면만 보여준다.
 */
class IntroFragment : Fragment() {
    private var _binding: FragmentIntroBinding? = null
    private val binding get() = requireNotNull(_binding)

    /** 눈보라 뒤에 보여줄 내 트리: 처음 보일 단계(from) → 자라서 닿을 단계(to) */
    private data class Mine(val uid: String, val nickname: String, val ornaments: List<Ornament>, val from: Int, val to: Int) {
        val grows get() = to > from
    }

    /** from 단계에서 to 단계까지 편지가 한 통씩 맞으며 자라는 구간. dep/hit[i] = from+i 단계 우체통에서 출발/맞음 */
    private class Growth(val from: Int, val to: Int, val dep: LongArray, val hit: LongArray) {
        fun stageStart(stage: Int): Long = hit[stage - from - 1] + 130 // from < stage ≤ to
    }

    /** DEMO: 시연 중, WAIT: 시연이 끝나고 누르기를 기다림, LOCKED: 눈보라·성장 중(누를 수 없음), DONE: 다 자람 */
    private enum class Phase { DEMO, WAIT, LOCKED, DONE }

    private var growMode = false
    private var phase = Phase.DEMO
    private var lastT = 0L
    private var reducedMotion = false
    private var demoReady = false
    private var hintPulse: ObjectAnimator? = null
    private var newUser = false
    private var mineJob: Deferred<Mine?>? = null
    private var mine: Mine? = null
    private val stages by lazy { TreeStageStore(requireContext()) }

    private var timeline: ValueAnimator? = null
    private var finished = false
    private var ornamentsRevealed = false
    private var swapped = false

    // 레이아웃이 잡힌 뒤 계산하는 값 (px)
    private var dp = 1f
    private var groundY = 0f
    private var iconBaseY = 0f
    private var skyRevealRadius = 0f
    private var revealR = 0f

    // 시간표 (ms) — 시연
    private lateinit var demo: Growth
    private var tDemoEnd = 0L
    private var tDemoHeader = 0L
    private var demoTotal = 0L
    private val demoOrnaments = List(TreeArt.SLOTS[5].orEmpty().size) { TreeArt.ORNAMENT_TYPES[it % TreeArt.ORNAMENT_TYPES.size] }

    // 시간표 (ms) — 눈보라와 내 트리
    private var hasStorm = false
    private var tStorm = 0L
    private var tPeak = 0L
    private var tSwap = 0L
    private var tClear0 = 0L
    private var tClear1 = 0L
    private var growth: Growth? = null
    private var tMineEnd = 0L
    private var tMineHeader = 0L
    private var total = 0L

    // 단계별로 어느 장면·하늘 뷰가 맡고 있는지 (홀짝으로 번갈아 씀)
    private val sceneStage = IntArray(2)
    private val skyStage = IntArray(2)
    private var mailboxFull: Boolean? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentIntroBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        dp = resources.displayMetrics.density
        growMode = arguments?.getString(ARG_MODE) == MODE_GROW
        if (growMode) phase = Phase.LOCKED
        binding.layoutIntro.setOnClickListener { onTap() }
        binding.buttonStart.setOnClickListener { goHome(handoffStorm = false) }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner) { onTap() }
        listOf(binding.sceneA, binding.sceneB).forEach { it.setBackgroundVisible(false) }
        if (growMode) {
            // 성장 연출은 봉투 없이 처음부터 눈보라로 덮고 시작 (내 트리를 불러오는 동안)
            listOf(binding.imageEnvelopeBack, binding.imageEnvelopeFront, binding.imageIntroTree).forEach { it.alpha = 0f }
            binding.viewWhiteout.alpha = WHITEOUT_MAX
            binding.weatherStorm.setStorm(1f)
        }
        binding.textLoading.alpha = 0f

        val skipAnimation = savedInstanceState != null || !ValueAnimator.areAnimatorsEnabled()
        reducedMotion = skipAnimation
        viewLifecycleOwner.lifecycleScope.launch {
            // 봉투(스플래시와 같은 장면)가 보이는 동안 닉네임으로 신규/기존 사용자를 가른다
            val app = requireActivity().application as MerryCriApp
            val nickname = withTimeoutOrNull(1500) { app.settings.nickname.first() }
            newUser = nickname.isNullOrBlank()
            if (growMode && newUser) { goHome(handoffStorm = false); return@launch }
            // 내 트리는 시연(약 7초)이 도는 동안 불러 둔다
            if (!newUser) mineJob = viewLifecycleOwner.lifecycleScope.async { loadMine(app, nickname.orEmpty()) }
            val b = _binding ?: return@launch
            b.layoutIntro.doOnLayout {
                if (_binding == null) return@doOnLayout
                // [A] 트리를 트리 탭만큼 크게: 크기를 먼저 정하고, 다시 배치된 뒤에 연출 준비
                sizeScenes()
                b.layoutIntro.doOnLayout {
                    if (_binding == null) return@doOnLayout
                    prepare()
                    when {
                        growMode -> startGrow(skipAnimation)
                        skipAnimation -> showLaunchEnd()
                        else -> playDemo()
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- 데이터

    private suspend fun loadMine(app: MerryCriApp, nickname: String): Mine? = withTimeoutOrNull(MINE_TIMEOUT_MS) {
        runCatching {
            val repository = app.repository
            repository.authState.first { it != AuthState.Loading }
            val uid = repository.uid ?: FirebaseAuth.getInstance().currentUser?.uid ?: return@runCatching null
            val ornaments = repository.observeTreeOrnaments(uid).first()
            val now = TreeArt.stageOf(ornaments.size)
            val argFrom = arguments?.getInt(ARG_FROM, 0) ?: 0
            val argTo = arguments?.getInt(ARG_TO, 0) ?: 0
            val (from, to) = if (growMode && argFrom in 1..5 && argTo in 1..5) {
                argFrom to argTo // 트리 탭이 정해서 넘겨줌 (이미 '본 단계'로 저장해 둠)
            } else {
                // 마지막으로 성장 연출을 본 단계에서 지금 단계까지. 처음이면 지금 단계 그대로
                val seen = stages.seenStage(uid)?.takeIf { it < now } ?: now
                seen to now
            }
            Mine(uid, nickname, ornaments, from.coerceIn(1, 5), to.coerceIn(from.coerceIn(1, 5), 5))
        }.getOrNull()
    }

    /** [A] 그 단계 트리에 달린 장식 (단계마다 그때 도착한 편지들이 따로 달린다) */
    private fun Mine.ornamentsAt(stage: Int): List<String> =
        TreeArt.albumOf(stage, ornaments.sortedBy { it.slot }).map { it.type }

    /** 지금 단계 트리에 달린 장식 */
    private fun Mine.allOrnaments(): List<String> = ornamentsAt(to)

    // ---------------------------------------------------------------- 준비

    /**
     * [A] 트리 크기: 트리 탭처럼 타이틀 글 아래부터 땅까지 꽉 차게 (너무 넓으면 화면 폭의 1.12배까지, 최소 300dp).
     * 글과 트리 꼭대기 사이는 조금만 띄운다
     */
    private fun sizeScenes() = with(binding) {
        if (layoutSkies.width == 0 || layoutHeader.height == 0) return@with
        val scale = max(layoutSkies.width / ART_W, layoutSkies.height / ART_H)
        val ground = (layoutSkies.height - ART_H * scale) / 2f + GROUND_Y * scale
        val headerBottom = layoutHeader.bottom + SCENE_GAP_DP * dp
        val maxH = (ground - headerBottom) / (TreeArt.TREE_BASE_Y - TREE_TOP_FRACTION)
        val w = kotlin.math.min(maxH * ART_W / ART_H, layoutIntro.width * 1.12f).coerceAtLeast(MIN_SCENE_DP * dp)
        val sceneW = w.toInt()
        val sceneH = (w * ART_H / ART_W).toInt()
        listOf(sceneA, sceneB).forEach { scene ->
            if (scene.layoutParams.width != sceneW || scene.layoutParams.height != sceneH) {
                scene.layoutParams = scene.layoutParams.apply {
                    width = sceneW
                    height = sceneH
                }
            }
        }
    }

    private fun prepare() = with(binding) {
        // 트리 밑동이 하늘 그림의 땅(y=334/380)에 닿게 (하늘은 화면을 꽉 채우도록 centerCrop)
        val scale = max(layoutSkies.width / ART_W, layoutSkies.height / ART_H)
        groundY = (layoutSkies.height - ART_H * scale) / 2f + GROUND_Y * scale
        listOf(sceneA, sceneB).forEach {
            it.translationY = groundY - (it.top + it.height * TreeArt.TREE_BASE_Y)
            it.pivotX = it.width / 2f
            it.pivotY = it.height * TreeArt.TREE_BASE_Y
        }
        imageIntroTree.pivotX = imageIntroTree.width / 2f
        imageIntroTree.pivotY = imageIntroTree.height * ICON_TREE_BASE
        iconBaseY = imageIntroTree.top + imageIntroTree.pivotY
        skyRevealRadius = hypot(layoutSkies.width.toFloat(), layoutSkies.height.toFloat())

        // Lv1 하늘은 착지한 자리에서 둥글게 펼쳐짐
        imageSkyB.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                val r = revealR.toInt()
                val cx = view.width / 2
                val cy = (groundY - 45 * dp).toInt()
                outline.setOval(cx - r, cy - r, cx + r, cy + r)
            }
        }
        imageSkyB.clipToOutline = true
        if (growMode) prepareGrowStorm() else prepareDemo()
    }

    /** 모두 같은 시연: Lv1 → Lv5 */
    private fun prepareDemo() = with(binding) {
        val n = 4
        val dep = LongArray(n) { LETTER_START + it * DEMO_GAP }
        demo = Growth(1, 5, dep, LongArray(n) { dep[it] + FLY })
        tDemoEnd = demo.stageStart(5) + 420
        tDemoHeader = tDemoEnd + 300
        demoTotal = tDemoHeader + 900

        weather.setStage(5)
        aurora.isVisible = true
        applyHeader(5, "") // 시연 끝 장면은 타이틀·한 줄 소개만 (설명 글 없음)
        buttonStart.isVisible = newUser
        assignSky(1)
        assignScene(1)
        setMailbox(true)
    }

    /** 성장 연출: 처음부터 눈보라가 덮고 있다가 내 트리를 불러오면 걷힌다 */
    private fun prepareGrowStorm() = with(binding) {
        hasStorm = true
        tClear0 = 0L
        tClear1 = STORM_OUT
        tPeak = -STORM_HOLD
        tStorm = tPeak - STORM_IN
        tSwap = tPeak + 100
        listOf(imageEnvelopeBack, imageEnvelopeFront, imageIntroTree).forEach { it.alpha = 0f }
        layoutHeader.alpha = 0f
        buttonStart.isVisible = false
        viewWhiteout.alpha = WHITEOUT_MAX
        weatherStorm.setStorm(1f)
    }

    /** 눈보라 시간표: [start]부터 몰아쳐 다 덮고(tPeak), 잠깐 뒤 걷힘 */
    private fun scheduleStorm(start: Long) {
        tStorm = start
        tPeak = tStorm + STORM_IN
        tSwap = tPeak + 100
        tClear0 = tPeak + STORM_HOLD
        tClear1 = tClear0 + STORM_OUT
    }

    /** 눈보라 뒤 내 트리 시간표 */
    private fun prepareMine(m: Mine) {
        val steps = m.to - m.from
        val start = tClear0 + MINE_LETTER_DELAY
        val dep = LongArray(steps) { start + it * MINE_GAP }
        val g = Growth(m.from, m.to, dep, LongArray(steps) { dep[it] + FLY })
        growth = g
        tMineEnd = if (steps > 0) g.stageStart(m.to) + 420 else tClear0 + 450
        tMineHeader = tMineEnd + 250
        total = tMineHeader + 900
    }

    // ---------------------------------------------------------------- 재생

    private fun playDemo() {
        demoReady = true
        timeline = runTimeline(0L, demoTotal) {
            if (!newUser) waitForTap()
        }
    }

    /** 시연이 끝났다: 눌러야만 눈보라가 시작된다 */
    private fun waitForTap() = with(binding) {
        phase = Phase.WAIT
        textTapHint.isVisible = true
        textTapHint.alpha = 0f
        textTapHint.animate().alpha(1f).setDuration(400L).withEndAction {
            if (_binding == null || phase != Phase.WAIT) return@withEndAction
            hintPulse = ObjectAnimator.ofFloat(textTapHint, View.ALPHA, 1f, 0.45f).apply {
                duration = 900L
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                start()
            }
        }.start()
    }

    private fun hideTapHint() {
        hintPulse?.cancel(); hintPulse = null
        _binding?.textTapHint?.let { hint ->
            hint.animate().cancel()
            hint.animate().alpha(0f).setDuration(200L).withEndAction { hint.isVisible = false }.start()
        }
    }

    /** 누름: 지금 장면(시연 중이면 그 자리)에서 바로 눈보라 */
    private fun startStorm() {
        if (newUser || finished || (phase != Phase.DEMO && phase != Phase.WAIT)) return
        if (!demoReady) return // 아직 시연 준비 전
        hideTapHint()
        if (reducedMotion) {
            showMineWithoutMotion()
            return
        }
        timeline?.removeAllListeners(); timeline?.cancel()
        hasStorm = true
        scheduleStorm(lastT)
        beginStorm()
    }

    /** 방울 소리 + 눈보라가 몰아쳐 다 덮을 때까지. 여기서부터는 누를 수 없다 */
    private fun beginStorm() {
        phase = Phase.LOCKED
        playStormBells()
        timeline = runTimeline(tStorm, tPeak) { atPeak() }
    }

    /** 다 덮였다: 내 트리를 기다렸다가, 자랄 게 없으면 바로 트리 탭으로(눈보라는 트리 탭이 걷음), 있으면 여기서 자람 */
    private fun atPeak() {
        viewLifecycleOwner.lifecycleScope.launch {
            val m = awaitMine()
            if (_binding == null || finished) return@launch
            if (m == null || !m.grows) {
                m?.let(::saveSeen)
                goHome(handoffStorm = true)
                return@launch
            }
            mine = m
            prepareMine(m)
            timeline = runTimeline(tPeak, total) { onGrown() }
        }
    }

    private fun startGrow(skip: Boolean) {
        playStormBells()
        viewLifecycleOwner.lifecycleScope.launch {
            val m = awaitMine()
            if (_binding == null || finished) return@launch
            if (m == null || !m.grows) {
                m?.let(::saveSeen)
                goHome(handoffStorm = true)
                return@launch
            }
            mine = m
            prepareMine(m)
            swapToMine()
            if (skip) {
                showMineEnd()
            } else {
                timeline = runTimeline(0L, total) { onGrown() }
            }
        }
    }

    /** 다 자랐다: 이제 누르면 바로 트리 탭, 가만히 두면 잠시 뒤 트리 탭 */
    private fun onGrown() {
        phase = Phase.DONE
        finishAfter(HOLD_GROW_MS)
    }

    /** 내 트리를 기다린다. 조금이라도 걸리면 눈보라 위에 '트리를 불러오고 있어요…' */
    private suspend fun awaitMine(): Mine? {
        val job = mineJob ?: return null
        if (job.isCompleted) return job.await()
        val hint = viewLifecycleOwner.lifecycleScope.launch {
            delay(LOADING_HINT_DELAY_MS)
            _binding?.textLoading?.animate()?.alpha(1f)?.setDuration(250L)?.start()
        }
        val m = job.await()
        hint.cancel()
        _binding?.textLoading?.animate()?.alpha(0f)?.setDuration(200L)?.start()
        return m
    }

    private fun playStormBells() {
        (requireActivity().application as MerryCriApp).audio.playSfx(Sfx.STORM_BELLS)
    }

    /** 이번에 보여준 단계를 저장. 화면이 바로 닫혀도 저장되게 Activity 범위에서 */
    private fun saveSeen(m: Mine) {
        val store = stages
        requireActivity().lifecycleScope.launch { runCatching { store.setSeenStage(m.uid, m.to) } }
    }

    private fun onTap() {
        if (finished) return
        when (phase) {
            Phase.DEMO, Phase.WAIT -> if (newUser) goHome(handoffStorm = false) else startStorm()
            Phase.LOCKED -> Unit // 눈보라·성장 연출은 끝까지
            Phase.DONE -> goHome(handoffStorm = false)
        }
    }

    private fun runTimeline(from: Long, to: Long, onEnd: () -> Unit): ValueAnimator =
        ValueAnimator.ofFloat(from.toFloat(), to.toFloat()).apply {
            duration = max(1L, to - from)
            interpolator = LinearInterpolator()
            addUpdateListener { lastT = (it.animatedValue as Float).toLong(); render(lastT) }
            doOnEnd { if (!finished) onEnd() }
            start()
        }

    /** 시간 t(ms)의 장면을 그린다. */
    private fun render(t: Long) = with(binding) {
        if (!swapped) {
            if (hasStorm && t >= tSwap && mine != null) swapToMine() else renderDemo(t)
        }
        if (swapped) renderMine(t)

        // 눈보라: 몰아쳐 하얗게 덮었다가 걷힘
        val storm = stormLevel(t)
        viewWhiteout.alpha = WHITEOUT_MAX * ad(storm)
        weatherStorm.setStorm(storm)

        // 머리글: 시연 문구 → (눈보라에 가려짐) → 내 트리 문구
        val h = if (swapped) eo(cl(t, tMineHeader, tMineHeader + 600)) else eo(cl(t, tDemoHeader, tDemoHeader + 600)) * (1 - storm)
        layoutHeader.alpha = h
        layoutHeader.translationY = 14 * dp * (1 - h)
        if (newUser) {
            val bq = eo(cl(t, tDemoHeader + 300, tDemoHeader + 900))
            buttonStart.alpha = bq
            buttonStart.translationY = 16 * dp * (1 - bq)
        }
    }

    private fun stormLevel(t: Long): Float = when {
        !hasStorm || t < tStorm -> 0f
        t < tPeak -> ad(cl(t, tStorm, tPeak))
        t < tClear0 -> 1f
        else -> 1 - ad(cl(t, tClear0, tClear1))
    }

    /** 시연: 봉투 → 착지 → Lv1~Lv5 */
    private fun renderDemo(t: Long) = with(binding) {
        // 1) 봉투 속 트리만 흔들(봉투는 가만히) → 봉투가 아래로 내려가며 사라지고, 트리는 살짝 튀어오름
        val w = cl(t, 300, 650)
        val iconRot = sin(w * PI * 3).toFloat() * 7f * (1 - w)
        val e = ad(cl(t, 650, 950))
        listOf(imageEnvelopeBack, imageEnvelopeFront).forEach { it.translationY = 70 * dp * e; it.alpha = 1 - e }
        val pop = -30 * dp * eo(cl(t, 650, 950))

        // 2) 트리가 포물선으로 점프해 땅에 착지 → 꾹 눌렸다 펴짐
        val j = cl(t, 950, 1500)
        val startBase = iconBaseY - 30 * dp
        val base = if (t < 950) iconBaseY + pop else startBase + (groundY - startBase) * j * j - 120 * dp * sin(PI * j).toFloat()
        var sx = 1f; var sy = 1f
        val sq = cl(t, 1500, 1720)
        if (sq > 0f && sq < 1f) { val b = sin(PI * sq).toFloat(); sx = 1 + 0.14f * b; sy = 1 - 0.16f * b }
        imageIntroTree.translationY = base - iconBaseY
        imageIntroTree.rotation = iconRot
        imageIntroTree.scaleX = sx; imageIntroTree.scaleY = sy

        // 3) 하늘 펼침 + 봉투 트리 → Lv1 묘목
        revealR = skyRevealRadius * ad(cl(t, 1450, 2100))
        imageSkyB.invalidateOutline()
        if (skyStage[1] == 1) {
            imageSkyB.visibility = if (t >= 1450) View.VISIBLE else View.INVISIBLE
            imageSkyB.alpha = 1f // Lv1 하늘은 투명도 대신 원이 커지며 드러남
        }
        val x = ad(cl(t, 1600, 1900))
        imageIntroTree.alpha = 1 - x
        weather.alpha = cl(t, 1600, 2400)

        // 4~6) 편지를 맞을 때마다 한 단계씩
        renderGrowth(t, demo, firstAlpha = if (t < 1900) x else 1f, idleScale = if (t < 1900) 0.9f + 0.1f * x else 1f, mailboxAfter = false)

        // 7) 다 자란 뒤 장식 톡톡
        if (t >= tDemoEnd && !ornamentsRevealed) {
            ornamentsRevealed = true
            sceneFor(5).setOrnaments(demoOrnaments)
            sceneFor(5).revealOrnaments(45L)
        }
    }

    /** 눈보라 뒤: 내 트리 (단계가 올랐으면 편지를 맞고 자람) */
    private fun renderMine(t: Long) {
        val m = mine ?: return
        val g = growth ?: return
        renderGrowth(t, g, firstAlpha = 1f, idleScale = 1f, mailboxAfter = m.ornaments.isNotEmpty())
        if (t >= tMineEnd && !ornamentsRevealed) {
            ornamentsRevealed = true
            val scene = sceneFor(m.to)
            scene.setOrnaments(m.allOrnaments().take(TreeArt.SLOTS[m.to].orEmpty().size))
            scene.revealOrnaments(90L)
        }
    }

    /** [g] 구간: 단계별 장면·하늘이 짧게 겹치며 바뀌고, 편지가 맞으면 트리가 움찔 → 쭉 늘어나며 자란다 */
    private fun renderGrowth(t: Long, g: Growth, firstAlpha: Float, idleScale: Float, mailboxAfter: Boolean) = with(binding) {
        val alpha = FloatArray(6)
        alpha[g.from] = firstAlpha * (if (g.to > g.from) 1 - cl(t, g.stageStart(g.from + 1), g.stageStart(g.from + 1) + 180) else 1f)
        for (st in g.from + 1..g.to) {
            var a = cl(t, g.stageStart(st), g.stageStart(st) + 180)
            if (st < g.to) a *= 1 - cl(t, g.stageStart(st + 1), g.stageStart(st + 1) + 180)
            alpha[st] = a
        }
        // 다음 단계가 시작되기 직전에 그 단계를 맡을 뷰를 준비 (가장 최근 단계만 — 앞 단계로 되돌리지 않게)
        val upcoming = (g.from + 1..g.to).lastOrNull { t >= g.stageStart(it) - 40 }
        if (upcoming != null) { assignScene(upcoming); assignSky(upcoming) }
        for (st in g.from + 1..g.to) if (skyStage[st % 2] == st) skyView(st).apply {
            visibility = View.VISIBLE; this.alpha = cl(t, g.stageStart(st), g.stageStart(st) + 300)
        }
        listOf(sceneA, sceneB).forEachIndexed { i, v -> v.alpha = alpha.getOrElse(sceneStage[i]) { 0f } }
        if (TreeArt.hasAurora(g.to)) aurora.alpha = if (g.from >= 5) 1f else cl(t, g.stageStart(5), g.stageStart(5) + 700)

        // 트리 몸짓: 편지가 맞으면 움찔 → 쭉 늘어났다 탄력 있게 자리 잡음 (마지막은 크게 흔들)
        var tsx = idleScale; var tsy = idleScale; var trot = 0f
        val lh = g.hit.lastOrNull { t >= it }
        if (lh != null) {
            val d = (t - lh).toFloat()
            val isFinal = lh == g.hit.last()
            if (d < 130) {
                val q = sin(PI * (d / 130f) * 0.5).toFloat(); tsy = 1 - 0.12f * q; tsx = 1 + 0.07f * q; trot = -3 * q
            } else {
                val dd = d - 130
                val amp = if (isFinal) 0.15f else 0.11f
                val sp = exp(-dd / (if (isFinal) 240f else 170f)) * cos(dd / (if (isFinal) 70f else 58f))
                tsy = 1 + amp * sp; tsx = 1 - amp * 0.55f * sp
                trot = (if (isFinal) 4.5f else 2.5f) * exp(-dd / (if (isFinal) 420f else 220f)) * sin(dd / (if (isFinal) 95f else 72f))
            }
        }
        listOf(sceneA, sceneB).forEach { it.scaleX = tsx; it.scaleY = tsy; it.rotation = trot }

        // 편지: 그 단계의 우체통 → 트리 몸통으로 날아가 톡, 맞으면 쏙 사라짐
        var letterShown = false
        for (i in g.dep.indices) {
            val q = cl(t, g.dep[i], g.hit[i])
            val st = g.from + i
            if (q > 0f && q < 1f) {
                val (mx, my) = scenePoint(MAILBOX_X[st] + 20f, MAILBOX_GY[st] - 74f)
                val (ex, ey) = scenePoint(ART_W / 2f, TRUNK_Y[st])
                placeLetter(mx + (ex - mx) * ad(q), my + (ey - my) * q - 50 * dp * sin(PI * q).toFloat(), -15 + 30 * q, 1f, 1f)
                letterShown = true
            } else if (t >= g.hit[i] && t < g.hit[i] + 90) {
                val (ex, ey) = scenePoint(ART_W / 2f, TRUNK_Y[st])
                val k = 1 - (t - g.hit[i]) / 90f
                placeLetter(ex, ey, 15f, k, k)
                letterShown = true
            }
        }
        imageLetter.visibility = if (letterShown) View.VISIBLE else View.INVISIBLE
        setMailbox(if (g.dep.isNotEmpty() && t < g.dep.last()) true else mailboxAfter)
    }

    /** 눈보라가 화면을 다 덮은 순간: 시연 장면을 치우고 내 트리(from 단계)로 바꿔 둔다 */
    private fun swapToMine() = with(binding) {
        val m = mine ?: return@with
        swapped = true
        listOf(imageEnvelopeBack, imageEnvelopeFront, imageIntroTree).forEach { it.alpha = 0f }
        imageLetter.visibility = View.INVISIBLE
        revealR = skyRevealRadius; imageSkyB.invalidateOutline()

        sceneStage.fill(0); skyStage.fill(0); mailboxFull = null
        listOf(imageSkyA, imageSkyB).forEach { it.visibility = View.INVISIBLE; it.alpha = 0f }
        listOf(sceneA, sceneB).forEach { it.alpha = 0f; it.scaleX = 1f; it.scaleY = 1f; it.rotation = 0f }
        assignSky(m.from)
        skyView(m.from).apply { visibility = View.VISIBLE; alpha = 1f }
        assignScene(m.from)
        sceneFor(m.from).apply {
            alpha = 1f
            // 자랄 거면 예전 장식을 달아 두고, 아니면 눈보라가 걷힐 때 톡톡 달리게 비워 둔다
            setOrnaments(if (m.grows) m.ornamentsAt(m.from).take(TreeArt.SLOTS[m.from].orEmpty().size) else emptyList())
        }
        ornamentsRevealed = false
        weather.setStage(m.to)
        weather.alpha = 1f
        aurora.isVisible = TreeArt.hasAurora(m.to)
        aurora.alpha = if (m.from >= 5) 1f else 0f
        setMailbox(m.grows || m.ornaments.isNotEmpty())

        val stageName = getString(TreeArt.nameRes(m.to))
        applyHeader(
            m.to,
            if (m.grows) getString(R.string.intro_grown, m.nickname, stageName)
            else getString(R.string.intro_existing_user, m.nickname, stageName, m.ornaments.size),
        )
        buttonStart.isVisible = false
        // 이번에 보여줬으니 같은 성장은 다시 보여주지 않는다
        saveSeen(m)
    }

    /** 애니메이션 없이 첫 실행 마지막 장면 */
    private fun showLaunchEnd() {
        if (newUser) {
            showDemoEnd()
            return
        }
        showDemoEnd()
        demoReady = true
        waitForTap()
    }

    /** 애니메이션을 끈 기기: 누르면 눈보라 없이 바로 내 트리(자랐으면 마지막 장면) */
    private fun showMineWithoutMotion() {
        phase = Phase.LOCKED
        viewLifecycleOwner.lifecycleScope.launch {
            val m = awaitMine()
            if (_binding == null || finished) return@launch
            if (m == null || !m.grows) {
                m?.let(::saveSeen)
                goHome(handoffStorm = false)
                return@launch
            }
            mine = m
            prepareMine(m)
            swapToMine()
            showMineEnd()
        }
    }

    private fun showDemoEnd() = with(binding) {
        listOf(imageEnvelopeBack, imageEnvelopeFront, imageIntroTree).forEach { it.alpha = 0f }
        revealR = skyRevealRadius; imageSkyB.invalidateOutline()
        assignSky(5); assignScene(5)
        skyView(5).apply { visibility = View.VISIBLE; alpha = 1f }
        listOf(sceneA, sceneB).forEachIndexed { i, v -> v.alpha = if (sceneStage[i] == 5) 1f else 0f }
        aurora.alpha = 1f
        weather.alpha = 1f
        setMailbox(false)
        sceneFor(5).setOrnaments(demoOrnaments)
        ornamentsRevealed = true
        layoutHeader.alpha = 1f
        if (newUser) {
            buttonStart.alpha = 1f
        }
    }

    private fun showMineEnd() = with(binding) {
        val m = mine ?: return@with
        viewWhiteout.alpha = 0f
        weatherStorm.setStorm(0f)
        assignSky(m.to); assignScene(m.to)
        listOf(imageSkyA, imageSkyB).forEach { it.visibility = View.INVISIBLE }
        skyView(m.to).apply { visibility = View.VISIBLE; alpha = 1f }
        listOf(sceneA, sceneB).forEachIndexed { i, v -> v.alpha = if (sceneStage[i] == m.to) 1f else 0f }
        if (TreeArt.hasAurora(m.to)) aurora.alpha = 1f
        sceneFor(m.to).setOrnaments(m.allOrnaments().take(TreeArt.SLOTS[m.to].orEmpty().size))
        ornamentsRevealed = true
        setMailbox(m.ornaments.isNotEmpty())
        layoutHeader.alpha = 1f
        layoutHeader.translationY = 0f
        onGrown()
    }

    // ---------------------------------------------------------------- 도우미

    /** 머리글 글자·타이틀 색을 단계 하늘에 맞춘다 (Lv4·5 밤하늘은 흰 글자) */
    private fun applyHeader(stage: Int, text: String) = with(binding) {
        val color = ContextCompat.getColor(requireContext(), if (stage >= 4) R.color.white else R.color.ink)
        imageTitle.imageTintList = ColorStateList.valueOf(color)
        textStage.setTextColor(color)
        textStage.text = text
        textStage.isVisible = text.isNotEmpty()
    }

    private fun skyView(stage: Int): ImageView = if (stage % 2 == 1) binding.imageSkyB else binding.imageSkyA
    private fun sceneFor(stage: Int): TreeSceneView = if (stage % 2 == 1) binding.sceneB else binding.sceneA

    private fun assignSky(stage: Int) {
        val i = stage % 2
        if (skyStage[i] == stage) return
        skyStage[i] = stage
        skyView(stage).apply {
            setImageResource(TreeArt.skyRes(stage))
            alpha = 0f
            if (stage > 1 || swapped) clipToOutline = false
            bringToFront() // 새 하늘이 앞 단계 하늘 위로 덮이게
        }
    }

    private fun assignScene(stage: Int) {
        val i = stage % 2
        if (sceneStage[i] == stage) return
        sceneStage[i] = stage
        sceneFor(stage).apply {
            setStage(stage)
            setOrnaments(emptyList())
            mailboxFull?.let { setMailboxFull(it) }
        }
    }

    private fun setMailbox(full: Boolean) {
        if (mailboxFull == full) return
        mailboxFull = full
        binding.sceneA.setMailboxFull(full)
        binding.sceneB.setMailboxFull(full)
    }

    /** 트리 그림(320x380) 좌표 → 화면 좌표 */
    private fun scenePoint(ax: Float, ay: Float): Pair<Float, Float> {
        val v = binding.sceneA
        return (v.left + ax / ART_W * v.width) to (v.top + v.translationY + ay / ART_H * v.height)
    }

    private fun placeLetter(cx: Float, cy: Float, rot: Float, sx: Float, sy: Float) = with(binding.imageLetter) {
        translationX = cx - width / 2f - left
        translationY = cy - height / 2f - top
        rotation = rot; scaleX = sx; scaleY = sy
        alpha = if (sx < 1f) sx else 1f
    }

    private fun finishAfter(millis: Long) {
        viewLifecycleOwner.lifecycleScope.launch { delay(millis); goHome(handoffStorm = false) }
    }

    /**
     * 첫 화면을 닫는다.
     * - 신규 사용자: 아래의 온보딩(닉네임 입력)으로
     * - 기존 사용자: 온보딩을 거치지 않고 곧장 트리 탭으로 (온보딩의 '확인 중' 화면이 끼지 않게)
     * [handoffStorm]이면 눈보라가 덮인 채로 넘어가고, 트리 탭이 내 트리를 불러온 뒤 걷어 낸다
     */
    private fun goHome(handoffStorm: Boolean) {
        if (finished || _binding == null) return
        finished = true
        timeline?.removeAllListeners(); timeline?.cancel()
        val nav = findNavController()
        if (nav.currentDestination?.id != R.id.introFragment) return
        if (newUser) {
            nav.popBackStack()
            return
        }
        if (handoffStorm) IntroHandoff.handStorm()
        val inStack = { id: Int -> runCatching { nav.getBackStackEntry(id) }.isSuccess }
        when {
            // 성장 연출을 트리 탭에서 띄웠을 때: 트리 탭으로 되돌아감
            inStack(R.id.navigation_tree) -> nav.popBackStack(R.id.navigation_tree, false)
            // 앱을 막 켰을 때(아래에 온보딩): 첫 화면·온보딩을 한 번에 걷고 트리 탭
            inStack(R.id.onboardingFragment) -> nav.navigate(
                R.id.navigation_tree,
                null,
                navOptions {
                    popUpTo(R.id.onboardingFragment) { inclusive = true }
                    launchSingleTop = true
                    if (!handoffStorm) anim { enter = android.R.anim.fade_in; exit = android.R.anim.fade_out }
                },
            )
            // 다른 탭 위에 떠 있었을 때: 닫고 하단 탭으로 트리 선택
            else -> {
                val bottomNav = requireActivity().findViewById<BottomNavigationView>(R.id.bottom_navigation)
                nav.popBackStack()
                bottomNav?.selectedItemId = R.id.navigation_tree
            }
        }
    }


    override fun onDestroyView() {
        hintPulse?.cancel(); hintPulse = null
        timeline?.removeAllListeners(); timeline?.cancel(); timeline = null
        _binding = null
        super.onDestroyView()
    }

    private fun cl(t: Long, a: Long, b: Long): Float = min(1f, max(0f, (t - a).toFloat() / (b - a)))
    private fun ad(p: Float): Float = ((1 - cos(PI * p)) / 2).toFloat()
    private fun eo(p: Float): Float = 1 - (1 - p).pow(3)

    companion object {
        const val ARG_MODE = "intro_mode"
        const val ARG_FROM = "intro_from_stage"
        const val ARG_TO = "intro_to_stage"
        const val MODE_GROW = "grow"

        /** 성장 연출만 보여줄 때의 인자. from/to를 모르면(알림에서 열 때) 기기에 저장된 '본 단계'부터 지금 단계까지 */
        fun growArgs(from: Int = 0, to: Int = 0): Bundle = bundleOf(ARG_MODE to MODE_GROW, ARG_FROM to from, ARG_TO to to)

        private const val ART_W = 320f
        private const val ART_H = 380f
        private const val GROUND_Y = 334f
        private const val ICON_TREE_BASE = 0.587f
        private const val LETTER_START = 2150L
        private const val DEMO_GAP = 720L
        private const val FLY = 340L
        /** [A] 트리 크기: 꼭대기(별 끝)가 그림 위에서 이만큼, 글과의 틈, 최소 폭 */
        private const val TREE_TOP_FRACTION = 36f / 380f
        private const val SCENE_GAP_DP = 14
        private const val MIN_SCENE_DP = 300
        private const val HOLD_GROW_MS = 1600L
        private const val MINE_TIMEOUT_MS = 9000L
        // 눈보라: 몰아침 → 덮인 채 잠깐 → 걷힘
        private const val STORM_IN = 900L
        private const val STORM_HOLD = 300L
        private const val STORM_OUT = 1100L
        private const val WHITEOUT_MAX = IntroHandoff.WHITEOUT_MAX
        private const val LOADING_HINT_DELAY_MS = 350L
        private const val MINE_LETTER_DELAY = 700L
        private const val MINE_GAP = 820L
        // 그림 좌표: 단계별 우체통 위치(기둥 x, 땅 y)와 편지가 맞는 몸통 높이
        private val MAILBOX_X = floatArrayOf(0f, 52f, 50f, 38f, 36f, 34f)
        private val MAILBOX_GY = floatArrayOf(0f, 332f, 332f, 334f, 334f, 334f)
        private val TRUNK_Y = floatArrayOf(0f, 250f, 232f, 215f, 205f, 195f)
    }
}
