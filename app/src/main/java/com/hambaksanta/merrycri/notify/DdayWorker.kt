// notify/DdayWorker.kt
package com.hambaksanta.merrycri.notify

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * 크리스마스 D-7, D-1 저녁 8시(한국 시간) 알림. 담당: A
 * "아직 편지를 못 쓴 친구가 있나요?" / "오늘 밤 12시에 편지가 열려요" — 마지막으로 편지를 쓰게 한 번 더 불러 준다.
 * (12/25 0시 '편지 열림' 알림은 B의 GiftOpenWorker)
 */
class DdayWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        NotificationHelper.showDdayNotification(applicationContext, inputData.getInt(KEY_DAYS_LEFT, 7))
        return Result.success()
    }

    companion object {
        private const val KEY_DAYS_LEFT = "days_left"
        private val ZONE = ZoneId.of("Asia/Seoul")
        private val AT = LocalTime.of(20, 0)

        fun schedule(context: Context) {
            val christmas = LocalDate.of(2026, 12, 25)
            listOf(7, 1).forEach { daysLeft ->
                val fireAt = christmas.minusDays(daysLeft.toLong()).atTime(AT).atZone(ZONE).toInstant().toEpochMilli()
                val delay = fireAt - System.currentTimeMillis()
                if (delay <= 0) return@forEach
                val request = OneTimeWorkRequestBuilder<DdayWorker>()
                    .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                    .setInputData(workDataOf(KEY_DAYS_LEFT to daysLeft))
                    .build()
                WorkManager.getInstance(context).enqueueUniqueWork("dday_${daysLeft}_2026", ExistingWorkPolicy.KEEP, request)
            }
        }
    }
}
