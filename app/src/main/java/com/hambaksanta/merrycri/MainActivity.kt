// MainActivity.kt
package com.hambaksanta.merrycri

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.navOptions
import androidx.navigation.ui.NavigationUI
import androidx.navigation.ui.setupWithNavController
import com.google.firebase.auth.FirebaseAuth
import com.hambaksanta.merrycri.data.AuthState
import com.hambaksanta.merrycri.data.TreeStageStore
import com.hambaksanta.merrycri.databinding.ActivityMainBinding
import com.hambaksanta.merrycri.notify.DebugMenu
import com.hambaksanta.merrycri.notify.GiftOpenWorker
import com.hambaksanta.merrycri.notify.NotificationHelper
import com.hambaksanta.merrycri.notify.DdayWorker
import com.hambaksanta.merrycri.notify.TreeGrowWorker
import com.hambaksanta.merrycri.notify.TreeWatch
import com.hambaksanta.merrycri.ui.game.GameActivity
import com.hambaksanta.merrycri.ui.intro.IntroFragment
import com.hambaksanta.merrycri.ui.tree.TreeArt
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/** v2의 단일 Activity. Navigation Component로 Fragment 전환을 담당한다. 담당: B */
class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private val app get() = application as MerryCriApp
    private val treeStages by lazy { TreeStageStore(this) }
    /** [A] 떠 있는 하단 탭이 차지하는 높이(바 + 위아래 여백). 트리 탭은 이만큼 버튼을 올려 놓는다 */
    private var barSpace = 0
    private val requestNotificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            GiftOpenWorker.scheduleChristmas(this)
            TreeGrowWorker.schedule(this)
            DdayWorker.schedule(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        observeNewLetters()
        TreeWatch.startInApp(this) // [A] 친구·순위 알림
        // [A] 떠 있는 하단 탭: 시스템 내비게이션 바 높이만큼 더 띄운다
        val barMargin = resources.getDimensionPixelSize(R.dimen.bottom_bar_margin)
        ViewCompat.setOnApplyWindowInsetsListener(binding.bottomNavigation) { bar, insets ->
            val bottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            bar.updateLayoutParams<ViewGroup.MarginLayoutParams> { bottomMargin = barMargin + bottom }
            insets
        }
        binding.bottomNavigation.addOnLayoutChangeListener { bar, _, _, _, _, _, _, _, _ ->
            val lp = bar.layoutParams as ViewGroup.MarginLayoutParams
            val space = bar.height + lp.topMargin + lp.bottomMargin
            if (space != barSpace) {
                barSpace = space
                applyNavHostPadding()
            }
        }

        val navHost = supportFragmentManager
            .findFragmentById(R.id.nav_host_fragment) as NavHostFragment
        val navController = navHost.navController
        binding.bottomNavigation.setupWithNavController(navController)
        if (BuildConfig.DEBUG) {
            binding.bottomNavigation.findViewById<View>(R.id.navigation_tree)
                ?.setOnLongClickListener {
                    DebugMenu.show(this)
                    true
                }
        }
        // '미니게임' 탭은 바로 Fragment로 가지 않고, 내 트리의 리더보드(+게임 시작하기)부터 보여줘야 해서 직접 처리한다.
        binding.bottomNavigation.setOnItemSelectedListener { item ->
            if (item.itemId == R.id.navigation_game) {
                val myUid = FirebaseAuth.getInstance().currentUser?.uid
                startActivity(
                    if (myUid != null) GameActivity.forOwner(this, myUid) else GameActivity.practice(this),
                )
                true
            } else {
                NavigationUI.onNavDestinationSelected(item, navController)
            }
        }
        // 첫 화면·온보딩에서는 하단 탭을 숨긴다
        navController.addOnDestinationChangedListener { _, destination, _ ->
            binding.bottomNavigation.isVisible = destination.id !in FULL_SCREEN_DESTINATIONS
            applyNavHostPadding(destination.id)
            if (destination.id == R.id.navigation_tree) {
                binding.root.post {
                    if (!isFinishing && !isDestroyed && navController.currentDestination?.id == R.id.navigation_tree) {
                        requestLetterNotificationsOnce()
                    }
                }
            }
        }
        // 앱을 새로 켤 때만 첫 화면(편지 트리 인트로)을 시작 화면(온보딩) 위에 띄운다. 회전 등으로 다시 만들 때는 건너뜀.
        // 인트로가 끝나면 닫히고, 아래 온보딩이 기존 사용자는 홈으로, 새 사용자는 닉네임 입력으로 보낸다.
        // 트리 성장 알림을 눌러서 열었으면 첫 화면 대신 바로 성장 연출(눈보라 → 편지를 맞고 커짐)
        if (savedInstanceState == null) {
            navController.navigate(
                R.id.introFragment,
                if (intent.isTreeGrow()) IntroFragment.growArgs() else null,
                navOptions {
                    anim {
                        popEnter = android.R.anim.fade_in
                        popExit = android.R.anim.fade_out
                    }
                },
            )
        }
    }

    private fun observeNewLetters() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.repository.authState.collectLatest { state ->
                    if (state != AuthState.SignedIn) return@collectLatest
                    val uid = app.repository.uid ?: return@collectLatest
                    app.repository.observeOrnaments(uid)
                        .onEach { ornaments ->
                            val arrivals = ornaments.associate { it.writerUid to it.createdAt }
                            val newLetter = app.settings.recordLetterArrivals(uid, arrivals)
                            // [A] 단계가 오르면 '새 편지' 대신 '트리에 변화' 알림. 첫 화면 연출 중이면 화면으로 보여주므로 알림은 생략
                            val grew = treeStages.markNotified(uid, TreeArt.stageOf(ornaments.size))
                            val showingIntro = currentDestinationId() == R.id.introFragment
                            when {
                                grew && !showingIntro -> NotificationHelper.showTreeGrowNotification(this@MainActivity)
                                newLetter && !grew -> NotificationHelper.showNewLetterNotification(this@MainActivity)
                            }
                        }
                        .catch { error -> Log.w("MainActivity", "편지 알림 처리 실패", error) }
                        .collect()
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        app.audio.resume()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            GiftOpenWorker.scheduleChristmas(this)
            TreeGrowWorker.schedule(this)
            DdayWorker.schedule(this)
        }
    }

    /** [A] 앱이 떠 있을 때 트리 성장 알림을 누르면 성장 연출을 띄운다 */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (!intent.isTreeGrow()) return
        val navController = navController() ?: return
        if (navController.currentDestination?.id == R.id.introFragment) return
        navController.navigate(
            R.id.introFragment,
            IntroFragment.growArgs(),
            navOptions {
                anim {
                    enter = android.R.anim.fade_in
                    popEnter = android.R.anim.fade_in
                    popExit = android.R.anim.fade_out
                }
            },
        )
    }

    private fun Intent?.isTreeGrow(): Boolean =
        this?.getBooleanExtra(NotificationHelper.EXTRA_TREE_GROW, false) == true

    private fun navController() =
        (supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as? NavHostFragment)?.navController

    private fun currentDestinationId(): Int? = navController()?.currentDestination?.id

    /** [A] 트리 탭·전체 화면은 바 뒤까지, 나머지 탭은 하단 탭 위에서 끝나게 */
    private fun applyNavHostPadding(destinationId: Int? = currentDestinationId()) {
        val underBar = destinationId != null &&
            (destinationId == R.id.navigation_tree || destinationId in FULL_SCREEN_DESTINATIONS)
        binding.navHostFragment.updatePadding(bottom = if (underBar) 0 else barSpace)
    }

    /** [A] 하단 탭이 차지하는 높이. 아직 재지 못했으면 0 */
    fun bottomBarSpace(): Int = barSpace

    private fun requestLetterNotificationsOnce() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) return

        val preferences = getPreferences(MODE_PRIVATE)
        if (preferences.getBoolean(NOTIFICATION_PERMISSION_REQUESTED, false)) return
        preferences.edit().putBoolean(NOTIFICATION_PERMISSION_REQUESTED, true).apply()
        requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    override fun onStop() {
        app.audio.pause()
        super.onStop()
    }

    companion object {
        private const val NOTIFICATION_PERMISSION_REQUESTED = "letter_notification_permission_requested"
        private val FULL_SCREEN_DESTINATIONS = setOf(R.id.introFragment, R.id.onboardingFragment)
    }
}
