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
 * 앱이 꺼져 있을 때 내 트리 단계가 올랐는지 확인해 알린다 ("트리에 뭔가 변화가 생긴 것 같아요...!"). 담당: A
 * 서버 푸시(FCM)가 없어서 WorkManager가 허용하는 가장 짧은 간격(15분)마다 ornaments/{내 uid} 개수를 한 번 읽는다.
 * 앱이 켜져 있을 때는 MainActivity가 실시간으로 같은 확인을 한다 (TreeStageStore로 같은 단계는 한 번만 알림).
 */
class TreeGrowWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as MerryCriApp
        if (!app.repository.isAvailable) return Result.success()
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return Result.success()
        val count = withTimeoutOrNull(READ_TIMEOUT_MS) {
            runCatching { app.repository.observeOrnaments(uid).first().size }.getOrNull()
        } ?: return Result.success()
        if (TreeStageStore(applicationContext).markNotified(uid, TreeArt.stageOf(count))) {
            NotificationHelper.showTreeGrowNotification(applicationContext)
        }
        return Result.success()
    }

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
