// notify/TreeGrowWorker.kt
package com.hambaksanta.merrycri.notify

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.firebase.auth.FirebaseAuth
import com.hambaksanta.merrycri.MerryCriApp
import com.hambaksanta.merrycri.data.TreeStageStore
import com.hambaksanta.merrycri.ui.tree.TreeArt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/**
 * 앱이 꺼져 있을 때 15분마다 내 트리 소식을 확인해 알린다. 담당: A
 * 서버 푸시(FCM)가 없어서 WorkManager가 허용하는 가장 짧은 간격(15분)마다 한 번씩 읽는다.
 * - 트리 단계가 올랐다 → "트리에 뭔가 변화가 생긴 것 같아요...!" (누르면 성장 연출)
 * - 새 편지가 왔다 → B의 '새 편지' 알림 (앱이 켜져 있을 때만 오던 것을 꺼져 있을 때도). 단계가 오른 때는 성장 알림 하나만
 * - 누가 나를 친구로 추가했다 → "OO님과 친구가 됐어요"
 * - 친구가 내 트리 미니게임에서 최고점을 올렸다 → "OO님이 내 트리에서 N점!"
 * 앱이 켜져 있을 때는 MainActivity(편지·단계)와 TreeWatch(친구·순위)가 같은 기록을 써서, 같은 소식은 한 번만 알린다.
 */
class TreeGrowWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as MerryCriApp
        if (!app.repository.isAvailable) return Result.success()
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return Result.success()
        val context = applicationContext

        // 1) 트리 단계 · 새 편지
        val ornaments = read { app.repository.observeTreeOrnaments(uid).first() }
        if (ornaments != null) {
            val grew = TreeStageStore(context).markNotified(uid, TreeArt.stageOf(ornaments.size))
            val newLetter = app.settings.recordLetterArrivals(uid, ornaments.associate { it.writerUid to it.createdAt })
            when {
                grew -> NotificationHelper.showTreeGrowNotification(context)
                newLetter -> NotificationHelper.showNewLetterNotification(context)
            }
        }
        TreeWatch.checkFriends(context, app, uid, notify = true)
        TreeWatch.checkScores(context, app, uid)
        return Result.success()
    }

    private suspend fun <T> read(block: suspend () -> T): T? =
        withTimeoutOrNull(READ_TIMEOUT_MS) { runCatching { block() }.getOrNull() }

    companion object {
        private const val WORK_NAME = "tree_grow_check"
        private const val READ_TIMEOUT_MS = 20_000L

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<TreeGrowWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}
