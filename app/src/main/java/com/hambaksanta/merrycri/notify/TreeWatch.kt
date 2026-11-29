// notify/TreeWatch.kt
package com.hambaksanta.merrycri.notify

import android.content.Context
import android.util.Log
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.hambaksanta.merrycri.MerryCriApp
import com.hambaksanta.merrycri.data.AuthState
import com.hambaksanta.merrycri.data.NotifyStore
import com.hambaksanta.merrycri.data.model.FriendProfile
import com.hambaksanta.merrycri.data.model.Score
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 친구·순위 소식 알림. 담당: A
 * - 친구: 앱이 켜져 있을 때는 조용히 기록만 한다 (내가 직접 추가한 친구를 알리지 않게). 꺼져 있을 때 생긴 새 친구만 TreeGrowWorker가 알림
 * - 순위: 친구가 내 트리 미니게임 최고점을 올리면 알림 (내 점수는 빼고). 앱이 켜져 있어도 알림
 */
object TreeWatch {
    private const val TAG = "TreeWatch"
    private const val READ_TIMEOUT_MS = 20_000L

    /** MainActivity에서 한 번 부른다. 화면이 보이는 동안만 실시간으로 지켜본다 */
    fun startInApp(activity: AppCompatActivity) {
        val app = activity.application as MerryCriApp
        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.repository.authState.collectLatest { state ->
                    if (state != AuthState.SignedIn) return@collectLatest
                    val uid = app.repository.uid ?: return@collectLatest
                    coroutineScope {
                        launch {
                            app.repository.observeFriends()
                                .catch { Log.w(TAG, "친구 기록 실패", it) }
                                .collect { friends -> recordFriends(activity, uid, friends, notify = false) }
                        }
                        launch {
                            app.repository.observeScores(uid)
                                .catch { Log.w(TAG, "순위 확인 실패", it) }
                                .collect { scores -> notifyScores(activity, uid, scores) }
                        }
                    }
                }
            }
        }
    }

    /** 한 번 읽어서 확인 (TreeGrowWorker) */
    suspend fun checkFriends(context: Context, app: MerryCriApp, uid: String, notify: Boolean) {
        val friends = withTimeoutOrNull(READ_TIMEOUT_MS) {
            runCatching { app.repository.observeFriends().first() }.getOrNull()
        } ?: return
        recordFriends(context, uid, friends, notify)
    }

    suspend fun checkScores(context: Context, app: MerryCriApp, uid: String) {
        val scores = withTimeoutOrNull(READ_TIMEOUT_MS) {
            runCatching { app.repository.observeScores(uid).first() }.getOrNull()
        } ?: return
        notifyScores(context, uid, scores)
    }

    private suspend fun recordFriends(context: Context, uid: String, friends: List<FriendProfile>, notify: Boolean) {
        val fresh = NotifyStore(context).takeNewFriends(uid, friends.mapTo(mutableSetOf()) { it.uid })
        if (!notify || fresh.isEmpty()) return
        val newest = friends.filter { it.uid in fresh }.maxByOrNull { it.friendedAt } ?: return
        NotificationHelper.showNewFriendNotification(context, newest.nickname, fresh.size - 1)
    }

    private suspend fun notifyScores(context: Context, uid: String, scores: List<Score>) {
        val bests = scores.filter { it.writerUid != uid }.associate { it.writerUid to it.best }
        val raised = NotifyStore(context).takeRaisedScores(uid, bests)
        if (raised.isEmpty()) return
        val top = scores.filter { it.writerUid in raised }.maxByOrNull { it.best } ?: return
        NotificationHelper.showNewScoreNotification(context, top.nickname, top.best)
    }
}
