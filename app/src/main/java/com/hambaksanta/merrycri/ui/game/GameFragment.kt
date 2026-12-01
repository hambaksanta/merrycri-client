// ui/game/GameFragment.kt
package com.hambaksanta.merrycri.ui.game

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.media.MediaPlayer
import android.os.Bundle
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.firebase.auth.FirebaseAuth
import com.hambaksanta.merrycri.MerryCriApp
import com.hambaksanta.merrycri.R
import com.hambaksanta.merrycri.core.audio.Sfx
import com.hambaksanta.merrycri.data.model.Score
import com.hambaksanta.merrycri.databinding.FragmentGameBinding
import com.hambaksanta.merrycri.ui.common.TabTop
import com.hambaksanta.merrycri.ui.leaderboard.ScoreAdapter
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 선물 벽돌깨기. 담당: C
 *
 * [ARG_OWNER_UID]가 있으면(친구 트리에서 들어온 경우) 종료 시 그 친구의 리더보드(`scores/{ownerUid}/{나}`)에
 * 최고점을 기록한다. 없으면(하단 '미니게임' 탭에서 바로 들어온 경우) 연습 모드로, 점수만 보여주고 저장하지 않는다.
 *
 * 전에는 별도 Activity였는데, 하단 탭 전환이 아래→위로 올라오는 분리된 화면처럼 보이고 다른 탭들과
 * 연결감이 없어서 다른 탭처럼 Fragment로 바꿨다(하단바 그대로 유지). 그래서 화면을 나가는 방법도
 * '← 뒤로가기' 버튼 대신, 다른 하단 탭을 누르는 걸로 자연스럽게 바뀐다(= 그 버튼은 뺐다).
 */
class GameFragment : Fragment(), BreakoutListener {
    private var _binding: FragmentGameBinding? = null
    private val binding get() = requireNotNull(_binding)
    private val app get() = requireActivity().application as MerryCriApp
    private val ownerUid get() = arguments?.getString(ARG_OWNER_UID)
    /** 순위 화면에 보여줄 트리 주인. 경쟁 모드면 그 친구, 연습 모드(하단 탭)면 내 트리. */
    private val rankOwnerUid get() = ownerUid ?: FirebaseAuth.getInstance().currentUser?.uid
    private val scoreAdapter by lazy { ScoreAdapter(FirebaseAuth.getInstance().currentUser?.uid) }
    /** Firebase에서 마지막으로 받아온 순위 목록. 로딩 스피너를 보여주는 동안에도 값은 계속 갱신해 둔다. 담당: C */
    private var latestScores: List<Score> = emptyList()
    /** 순위 화면에 들어갈 때마다 잠깐 로딩 스피너를 보여주는 타이머. 담당: C */
    private var rankBoardLoadingJob: Job? = null

    /** 하단 탭 바. 실제로 공이 움직이는 동안(플레이 중)에는 숨긴다. 담당: C */
    private fun bottomNav(): BottomNavigationView? = activity?.findViewById(R.id.bottom_navigation)

    /**
     * 연습 모드(게임 탭)에서는 공용 BGM(app.audio)을 그대로 이어서 재생한다.
     * 경쟁 모드(친구 트리에서 '게임하러 가기'로 들어온 경우)에서는 공용 BGM 대신
     * 이 화면 전용 BGM을 낮은 볼륨으로 따로 튼다. 둘이 겹쳐 재생되지 않게 한다.
     */
    private var gameBgmPlayer: MediaPlayer? = null

    // 전에는 Manifest에서 이 화면(Activity)에만 밤하늘 테마를 줬는데, 이제는 다른 탭과 같은 Activity 안에
    // 있어서 여기 있는 동안만 상태바·내비게이션바 색을 밤하늘로 바꿨다가 나갈 때 되돌린다. 담당: C
    private var previousStatusBarColor: Int? = null
    private var previousNavigationBarColor: Int? = null
    private var previousLightStatusBars: Boolean? = null
    private var previousLightNavigationBars: Boolean? = null
    /** 마지막 10초 보너스 타임 동안 화면을 노랗게 밝았다 줄었다 깜빡이게 하는 애니메이션. 담당: C */
    private var bonusGlowAnimator: ObjectAnimator? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentGameBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.breakoutView.listener = this
        // [A] 순위 화면 맨 위 여백을 트리 탭과 같게 (상태 표시줄 높이 + tab_top_space)
        TabTop.apply(binding.rankOverlay, resources.getDimensionPixelSize(R.dimen.tab_top_space))
        binding.timeText.text = getString(R.string.game_time_format, GAME_DURATION_SEC)
        binding.timeProgress.progress = GAME_DURATION_SEC
        onTimeBoostChanged(false)
        binding.livesText.text = heartsText(3)
        binding.scoreText.text = getString(R.string.game_score_format, 0)

        binding.rankPlayButton.setOnClickListener {
            binding.rankOverlay.isVisible = false
            binding.tutorialOverlay.isVisible = true
            bottomNav()?.isVisible = false
        }
        binding.tutorialOverlay.setOnClickListener {
            binding.tutorialOverlay.isVisible = false
            startPlaying()
        }
        setUpLeaderboardPreview()
        showScreenTitle()
        showPreGameScreen()
        binding.retryButton.setOnClickListener {
            binding.resultOverlay.isVisible = false
            binding.resultNote.isVisible = false
            resetHud()
            binding.breakoutView.restart()
            startPlaying()
        }
        binding.closeButton.setOnClickListener {
            binding.resultOverlay.isVisible = false
            binding.resultNote.isVisible = false
            resetHud()
            binding.breakoutView.restart()
            showPreGameScreen()
        }
        binding.exitButton.setOnClickListener { onExitRequested() }
    }

    /**
     * 들어가자마자 순위 화면(+'게임 시작하기')을 보여준다. 연습 모드면 내 트리 순위, 경쟁 모드면 그 친구 순위.
     * '게임 시작하기'를 눌러도 바로 시작하지 않고, 튜토리얼(tutorial_overlay)을 한 번 보여준 뒤
     * 거기서 다시 '게임 시작하기'를 눌러야 실제로 시작한다. 담당: C
     */
    private fun showPreGameScreen() {
        binding.topBar.isVisible = false
        binding.timeIcon.isVisible = false
        binding.timeProgress.isVisible = false
        binding.rankOverlay.isVisible = true
        bottomNav()?.isVisible = true
        showRankBoardWithLoading()
    }

    /** 실제 플레이 시작. 이때만 상단 바(타이머·하트·점수·나가기)가 보이고, 하단 탭은 숨긴다. */
    private fun startPlaying() {
        binding.topBar.isVisible = true
        binding.timeIcon.isVisible = true
        binding.timeProgress.isVisible = true
        bottomNav()?.isVisible = false
        binding.breakoutView.start()
    }

    private fun resetHud() {
        binding.timeText.text = getString(R.string.game_time_format, GAME_DURATION_SEC)
        binding.timeProgress.progress = GAME_DURATION_SEC
        onTimeBoostChanged(false)
        binding.livesText.text = heartsText(3)
        binding.scoreText.text = getString(R.string.game_score_format, 0)
        onComboChanged(0)
    }

    /**
     * 상단 나가기(✕) 버튼. 아직 시작 전/결과 화면이면 바로 닫고, 플레이 중이면 확인 후 닫는다.
     * 하단 탭에서 바로 들어온 경우엔 돌아갈 back stack이 없을 수 있어서, popBackStack 대신 트리 탭으로
     * 보낸다(다른 탭을 눌러서 나가는 것과 같은 모양). 담당: C
     */
    private fun onExitRequested() {
        if (binding.rankOverlay.isVisible || binding.tutorialOverlay.isVisible || binding.resultOverlay.isVisible) {
            findNavController().navigate(R.id.navigation_tree)
            return
        }
        binding.breakoutView.pauseGame()
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.game_exit_confirm_title)
            .setMessage(R.string.game_exit_confirm_message)
            .setPositiveButton(R.string.game_exit_confirm_positive) { _, _ ->
                findNavController().navigate(R.id.navigation_tree)
            }
            .setNegativeButton(R.string.game_exit_confirm_negative) { _, _ -> binding.breakoutView.resumeGame() }
            .setOnCancelListener { binding.breakoutView.resumeGame() }
            .show()
    }

    override fun onPause() {
        super.onPause()
        _binding?.breakoutView?.pauseGame()
        pauseGameBgm()
        restoreSystemBars()
    }

    override fun onResume() {
        super.onResume()
        applyNightSystemBars()
        val b = _binding ?: return
        if (!b.rankOverlay.isVisible && !b.tutorialOverlay.isVisible && !b.resultOverlay.isVisible) {
            b.breakoutView.resumeGame()
        }
        startGameBgm()
    }

    private fun applyNightSystemBars() {
        val window = requireActivity().window
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (previousStatusBarColor == null) previousStatusBarColor = window.statusBarColor
        if (previousNavigationBarColor == null) previousNavigationBarColor = window.navigationBarColor
        if (previousLightStatusBars == null) previousLightStatusBars = controller.isAppearanceLightStatusBars
        if (previousLightNavigationBars == null) previousLightNavigationBars = controller.isAppearanceLightNavigationBars
        val night = ContextCompat.getColor(requireContext(), R.color.night)
        window.statusBarColor = night
        window.navigationBarColor = night
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
    }

    private fun restoreSystemBars() {
        val window = requireActivity().window
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        previousStatusBarColor?.let { window.statusBarColor = it }
        previousNavigationBarColor?.let { window.navigationBarColor = it }
        previousLightStatusBars?.let { controller.isAppearanceLightStatusBars = it }
        previousLightNavigationBars?.let { controller.isAppearanceLightNavigationBars = it }
    }

    override fun onDestroyView() {
        gameBgmPlayer?.release()
        gameBgmPlayer = null
        bonusGlowAnimator?.cancel()
        bonusGlowAnimator = null
        _binding = null
        super.onDestroyView()
    }

    /**
     * 연습 모드: MainActivity가 이 화면으로 넘어오며 멈춰둔 공용 BGM을 이어서 재생한다(끊기지 않게).
     * 경쟁 모드: 공용 BGM은 그대로 멈춰두고, 게임 화면 전용 BGM을 낮은 볼륨으로 틀어준다.
     */
    private fun startGameBgm() {
        if (ownerUid == null) {
            app.audio.resume()
            return
        }
        val player = gameBgmPlayer ?: MediaPlayer.create(requireContext(), R.raw.bgm_03)?.apply {
            isLooping = true
            setVolume(GAME_BGM_VOLUME, GAME_BGM_VOLUME)
        }
        gameBgmPlayer = player
        player?.takeIf { !it.isPlaying }?.start()
    }

    private fun pauseGameBgm() {
        // [A] 연습 모드(게임 탭)에서는 공용 BGM을 멈추지 않는다. 여기서 멈추면 다른 탭으로 옮길 때 음악이 꺼진 채로 남았다.
        //     앱을 내려 둘 때는 MainActivity.onStop이 따로 멈춘다.
        if (ownerUid == null) return
        gameBgmPlayer?.takeIf { it.isPlaying }?.pause()
    }

    override fun onScoreChanged(score: Int) {
        binding.scoreText.text = getString(R.string.game_score_format, score)
        pulseScore()
    }

    override fun onLivesChanged(lives: Int) {
        binding.livesText.text = heartsText(lives)
    }

    override fun onTimeChanged(secondsLeft: Int) {
        val clamped = secondsLeft.coerceIn(0, GAME_DURATION_SEC)
        binding.timeText.text = getString(R.string.game_time_format, clamped)
        binding.timeProgress.progress = clamped
    }

    override fun onBrickHit(golden: Boolean, scoreGained: Int) {
        app.audio.playSfx(if (golden) Sfx.CHIME else Sfx.SNAP)
        showScorePopup(scoreGained)
    }

    override fun onLifeLost() {
        app.audio.playSfx(Sfx.THUD)
    }

    override fun onLevelUp(level: Int) {
        Toast.makeText(requireContext(), getString(R.string.game_level_up_format, level), Toast.LENGTH_SHORT).show()
    }

    /**
     * 마지막 10초 점수 부스터(보너스 타임) 구간에 들어가고 나올 때 화면 전체가 노란색으로
     * 밝아졌다 줄어들었다 깜빡이게 하면서 '보너스 타임~!' 배너를 띄운다. 떨어지는 반짝이는
     * 공과 헷갈린다는 피드백을 받아 뺐고, 처음 썼던 흰색 중심 방사형 그라데이션은 뿌옇게
     * 보인다는 피드백을 받아 단색 사각형으로 바꿔 또렷하게 깜빡이게 했다. 오버레이는 클릭을
     * 안 받게 해서 패들 조작은 그대로 BreakoutView로 전달된다.
     */
    override fun onTimeBoostChanged(active: Boolean) {
        val binding = _binding ?: return
        if (active) {
            binding.bonusSparkleBg.isVisible = true
            binding.bonusBannerText.isVisible = true
            bonusGlowAnimator?.cancel()
            bonusGlowAnimator = ObjectAnimator.ofFloat(binding.bonusSparkleBg, View.ALPHA, 0.18f, 0.55f).apply {
                duration = 450
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                start()
            }
        } else {
            bonusGlowAnimator?.cancel()
            bonusGlowAnimator = null
            binding.bonusSparkleBg.isVisible = false
            binding.bonusSparkleBg.alpha = 0f
            binding.bonusBannerText.isVisible = false
        }
    }

    /** 콤보 배율(x1~x3)에 따라 점수 글자 색·크기를 조금씩 키워서 연속 성공을 눈에 띄게 한다. */
    override fun onComboChanged(multiplier: Int) {
        val (colorRes, sizeSp) = when {
            multiplier >= 3 -> R.color.berry to 22f
            multiplier == 2 -> R.color.white to 19f
            else -> R.color.gold to 17f
        }
        binding.scoreText.setTextColor(ContextCompat.getColor(requireContext(), colorRes))
        binding.scoreText.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
    }

    override fun onGameOver(finalScore: Int) {
        app.audio.playSfx(Sfx.BELL)
        binding.topBar.isVisible = false
        binding.timeIcon.isVisible = false
        binding.timeProgress.isVisible = false
        // 튜토리얼 화면처럼 꽉 찬 곤색 화면으로 보이게 하단 탭도 같이 숨긴다.
        // (다시하기/닫기를 누르면 startPlaying()/showPreGameScreen()에서 다시 보여준다)
        bottomNav()?.isVisible = false
        binding.resultScore.text = getString(R.string.game_score_format, finalScore)
        binding.resultNote.isVisible = false
        binding.resultOverlay.isVisible = true

        // 연습 모드(하단 '미니게임' 탭)에서도 내 최고 점수는 내 트리의 순위에 저장되어야
        // 친구들과 비교할 수 있다. owner가 없으면(practice) 내 uid를 owner로 쓴다.
        val owner = rankOwnerUid ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            runCatching { app.repository.saveBestScore(owner, finalScore) }
                .onSuccess { isNewBest ->
                    if (isNewBest) {
                        binding.resultNote.text = getString(R.string.game_new_best)
                        binding.resultNote.isVisible = true
                    }
                }
                .onFailure { error ->
                    // 순위에 점수가 안 보인다는 문의가 있어 원인을 바로 확인할 수 있도록 임시로 에러를 노출한다.
                    android.util.Log.e("GameFragment", "saveBestScore 실패: owner=$owner", error)
                    Toast.makeText(
                        requireContext(),
                        "점수 저장 실패: ${error.message}",
                        Toast.LENGTH_LONG,
                    ).show()
                }
        }
    }

    /**
     * [A] 시작 화면 맨 위 제목. 하단 '게임' 탭(연습 모드)은 '내 트리에서 벽돌깨기',
     * 친구 탭에서 들어온 경쟁 모드는 '○○님의 트리에서 게임하기'. 닉네임을 못 받았으면 서버에서 찾아 채운다.
     */
    private fun showScreenTitle() {
        val owner = ownerUid
        if (owner == null) {
            binding.rankScreenTitle.setText(R.string.game_title_my_tree)
            return
        }
        val nickname = arguments?.getString(ARG_OWNER_NICKNAME)
        if (!nickname.isNullOrBlank()) {
            binding.rankScreenTitle.text = getString(R.string.game_title_friend_tree, nickname)
            return
        }
        binding.rankScreenTitle.setText(R.string.game_title_friend_tree_unknown)
        viewLifecycleOwner.lifecycleScope.launch {
            val found = runCatching { app.repository.getUser(owner)?.nickname }.getOrNull()
            val b = _binding ?: return@launch
            if (!found.isNullOrBlank()) b.rankScreenTitle.text = getString(R.string.game_title_friend_tree, found)
        }
    }

    /**
     * [rank_overlay]의 순위 목록을 실시간으로 채운다(연습 모드면 내 트리, 경쟁 모드면 그 친구 트리).
     * Firebase 실시간 리스너라 같은 목록이 계속 유지되는 경우가 많아서, 화면에 들어갈 때마다
     * 새로 안 올 수도 있다. 그래서 받아온 목록은 [latestScores]에 저장만 해 두고, 실제 로딩
     * 스피너를 보여줬다 순위를 그리는 타이밍은 [showRankBoardWithLoading]이 따로 맡는다.
     */
    private fun setUpLeaderboardPreview() {
        val owner = rankOwnerUid ?: return
        binding.rankScoreRecycler.layoutManager = LinearLayoutManager(requireContext())
        binding.rankScoreRecycler.adapter = scoreAdapter

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.repository.observeScores(owner).collect { scores ->
                    latestScores = scores
                    // 로딩 스피너가 떠 있지 않을 때(=이미 순위 화면을 보고 있을 때)는 실시간으로 바로 갱신한다.
                    if (!binding.rankBoardLoading.isVisible) {
                        renderScores(scores)
                    }
                }
            }
        }
    }

    /** 순위 목록 RecyclerView·빈 문구·부제목을 실제로 채운다. */
    private fun renderScores(scores: List<Score>) {
        val binding = _binding ?: return
        scoreAdapter.submitList(scores)
        binding.rankBoardEmptyText.isVisible = scores.isEmpty()
        binding.rankScoreRecycler.isVisible = scores.isNotEmpty()
        binding.rankBoardSubtitle.isVisible = scores.isNotEmpty()
        binding.rankBoardSubtitle.text = getString(R.string.leaderboard_subtitle_format, scores.size)
    }

    /**
     * 순위 화면(rank_overlay)에 들어갈 때마다 친구 탭 로딩처럼 잠깐 스피너를 보여준 뒤,
     * 그동안 들고 있던 최신 순위([latestScores])를 그린다. 매번 새로 안 불러와도 되는
     * 실시간 리스너라 '진짜 로딩'은 아니지만, 화면이 뚫려 보이던 느낌 대신 자연스러운
     * 전환처럼 보이게 하기 위한 연출이다.
     */
    private fun showRankBoardWithLoading() {
        val binding = _binding ?: return
        rankBoardLoadingJob?.cancel()
        binding.rankBoardLoading.isVisible = true
        binding.rankScoreRecycler.isVisible = false
        binding.rankBoardEmptyText.isVisible = false
        binding.rankBoardSubtitle.isVisible = false
        binding.rankPlayButton.isVisible = false
        rankBoardLoadingJob = viewLifecycleOwner.lifecycleScope.launch {
            delay(900L)
            val b = _binding ?: return@launch
            b.rankBoardLoading.isVisible = false
            b.rankPlayButton.isVisible = true
            renderScores(latestScores)
        }
    }

    /** 목숨은 오른쪽 정렬, 잃은 목숨(빈 하트)이 왼쪽부터 보이도록 한다. */
    private fun heartsText(lives: Int): String {
        val filled = lives.coerceIn(0, MAX_LIVES)
        val empty = MAX_LIVES - filled
        return (List(empty) { HEART_EMPTY_CHAR } + List(filled) { HEART_CHAR }).joinToString(" ")
    }

    /** 점수가 오를 때마다 점수 글자가 살짝 커졌다 돌아오는 하트비트 효과. */
    private fun pulseScore() {
        binding.scoreText.animate().cancel()
        binding.scoreText.scaleX = 1f
        binding.scoreText.scaleY = 1f
        binding.scoreText.animate()
            .scaleX(1.35f)
            .scaleY(1.35f)
            .setDuration(90)
            .withEndAction {
                binding.scoreText.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
            }
            .start()
    }

    /** 벽돌이 깨질 때마다 "+N" 점수가 위로 떠오르며 사라지는 효과. */
    private fun showScorePopup(delta: Int) {
        val popup = binding.scorePopupText
        popup.animate().cancel()
        popup.text = getString(R.string.game_score_popup_format, delta)
        popup.translationY = 0f
        popup.alpha = 1f
        popup.animate()
            .translationY(-60f)
            .alpha(0f)
            .setDuration(650)
            .withEndAction {
                popup.alpha = 0f
                popup.translationY = 0f
            }
            .start()
    }

    companion object {
        private const val GAME_BGM_VOLUME = 0.65f
        private const val HEART_CHAR = "♥"
        private const val HEART_EMPTY_CHAR = "♡"
        private const val MAX_LIVES = 3
        private const val GAME_DURATION_SEC = 60
        const val ARG_OWNER_UID = "owner_uid"
        /** [A] 경쟁 모드 제목에 쓸 트리 주인 닉네임 (없으면 서버에서 찾음) */
        const val ARG_OWNER_NICKNAME = "owner_nickname"
    }
}
