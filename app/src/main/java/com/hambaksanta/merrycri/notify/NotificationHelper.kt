// notify/NotificationHelper.kt
package com.hambaksanta.merrycri.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.annotation.StringRes
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.hambaksanta.merrycri.R
import com.hambaksanta.merrycri.MainActivity

/** 로컬 알림 채널 생성과 표시. 담당: B */
object NotificationHelper {
    private const val CHANNEL_ID = "gift_notifications"
    private const val GIFT_OPEN_NOTIFICATION_ID = 1225
    private const val NEW_LETTER_NOTIFICATION_ID = 1226
    private const val TREE_GROW_NOTIFICATION_ID = 1227
    private const val NEW_FRIEND_NOTIFICATION_ID = 1228
    private const val NEW_SCORE_NOTIFICATION_ID = 1229
    private const val DDAY_NOTIFICATION_ID = 1230

    /** 알림을 눌러 앱을 열면 첫 화면 성장 연출을 보여 달라는 표시 (MainActivity가 읽음). 담당: A */
    const val EXTRA_TREE_GROW = "com.hambaksanta.merrycri.extra.TREE_GROW"

    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notification_channel_gifts),
            NotificationManager.IMPORTANCE_DEFAULT,
        )
        manager.createNotificationChannel(channel)
    }

    fun showGiftOpenNotification(context: Context) = showNotification(
        context,
        GIFT_OPEN_NOTIFICATION_ID,
        R.string.notification_gift_title,
        R.string.notification_gift_body,
        NotificationInbox.Kind.GIFT,
    )

    fun showNewLetterNotification(context: Context) = showNotification(
        context,
        NEW_LETTER_NOTIFICATION_ID,
        R.string.notification_new_letter_title,
        R.string.notification_new_letter_body,
        NotificationInbox.Kind.LETTER,
    )

    /** 트리 단계가 올랐을 때. 누르면 첫 화면 성장 연출(편지를 맞고 트리가 커짐)부터 보여준다. 담당: A */
    fun showTreeGrowNotification(context: Context) = showNotification(
        context,
        TREE_GROW_NOTIFICATION_ID,
        R.string.notification_tree_grow_title,
        R.string.notification_tree_grow_body,
        NotificationInbox.Kind.GROW,
        treeGrow = true,
    )

    /** 누군가 나를 친구로 추가했을 때 (앱이 꺼져 있을 때만, TreeGrowWorker). 담당: A */
    fun showNewFriendNotification(context: Context, nickname: String, others: Int) = showNotification(
        context,
        NEW_FRIEND_NOTIFICATION_ID,
        if (others > 0) context.getString(R.string.notification_new_friend_title_many, nickname, others)
        else context.getString(R.string.notification_new_friend_title, nickname),
        context.getString(R.string.notification_new_friend_body),
        NotificationInbox.Kind.FRIEND,
    )

    /** 친구가 내 트리 미니게임에서 새 최고점을 냈을 때. 담당: A */
    fun showNewScoreNotification(context: Context, nickname: String, score: Int) = showNotification(
        context,
        NEW_SCORE_NOTIFICATION_ID,
        context.getString(R.string.notification_new_score_title, nickname, score),
        context.getString(R.string.notification_new_score_body),
        NotificationInbox.Kind.SCORE,
    )

    /** 크리스마스 D-7, D-1 저녁. 담당: A */
    fun showDdayNotification(context: Context, daysLeft: Int) = showNotification(
        context,
        DDAY_NOTIFICATION_ID,
        if (daysLeft <= 1) R.string.notification_dday1_title else R.string.notification_dday7_title,
        if (daysLeft <= 1) R.string.notification_dday1_body else R.string.notification_dday7_body,
        NotificationInbox.Kind.DDAY,
    )

    private fun showNotification(
        context: Context,
        notificationId: Int,
        @StringRes title: Int,
        @StringRes body: Int,
        kind: NotificationInbox.Kind,
        treeGrow: Boolean = false,
    ) = showNotification(context, notificationId, context.getString(title), context.getString(body), kind, treeGrow)

    private fun showNotification(
        context: Context,
        notificationId: Int,
        title: CharSequence,
        body: CharSequence,
        kind: NotificationInbox.Kind,
        treeGrow: Boolean = false,
    ) {
        // [A] 앱 안 알림함에도 적는다 (푸시 권한이 꺼져 있어도 알림함에는 남게, 권한 확인보다 먼저)
        NotificationInbox.add(context, kind, title, body)
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) return

        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return

        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (treeGrow) {
            // 앱이 이미 떠 있으면 새로 만들지 않고 onNewIntent로 받는다
            intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(EXTRA_TREE_GROW, true)
        }
        val openApp = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(notificationId, notification)
    }

    /** [A] 알림함을 열었을 때: 휴대폰 알림창에 남은 우리 앱 알림을 모두 지운다 → 앱 아이콘 뱃지도 사라짐 */
    fun clearAll(context: Context) {
        NotificationManagerCompat.from(context).cancelAll()
    }
}
