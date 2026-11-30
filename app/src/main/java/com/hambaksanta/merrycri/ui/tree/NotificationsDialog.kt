// ui/tree/NotificationsDialog.kt
package com.hambaksanta.merrycri.ui.tree

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.hambaksanta.merrycri.R
import com.hambaksanta.merrycri.databinding.DialogNotificationsBinding
import com.hambaksanta.merrycri.databinding.ItemNotificationBinding
import com.hambaksanta.merrycri.notify.NotificationInbox

/**
 * 트리 탭 왼쪽 위 [알림] 종을 누르면 뜨는 알림함. 담당: A
 * 푸시로 보낸 알림(새 편지, 트리 성장, 새 친구, 새 최고점, D-day, 편지 열림)을 최근 것부터 보여준다.
 * 열자마자 전부 '확인함'으로 적고 휴대폰 알림창·앱 아이콘 뱃지를 지운다.
 * 다만 이번에 처음 본 알림은 이 창이 떠 있는 동안 '새 알림' 모양(흰 카드·빨간 점·NEW)으로 남겨 둔다.
 */
class NotificationsDialog(context: Context) : Dialog(context) {

    private val binding = DialogNotificationsBinding.inflate(LayoutInflater.from(context))
    private val density = context.resources.displayMetrics.density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(binding.root)
        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.55f)
        }
        setCanceledOnTouchOutside(true)
        binding.rootNotifications.setOnClickListener { dismiss() }
        binding.panelNotifications.background = GradientDrawable().apply {
            cornerRadius = 26f * density
            setColor(ContextCompat.getColor(context, R.color.cream))
        }
        // 받은 편지 팝업과 같은 폭: 화면 폭에서 양옆 여백을 뺀 만큼, 태블릿에서는 최대 440dp
        val maxWidth = (440 * density).toInt()
        val available = context.resources.displayMetrics.widthPixels - (48 * density).toInt()
        binding.panelNotifications.updateLayoutParams<FrameLayout.LayoutParams> { width = minOf(available, maxWidth) }

        // 확인함으로 바꾸기 전 상태로 그린다 (새 알림은 이번 한 번 '새 알림' 모양으로)
        val items = NotificationInbox.items(context)
        val fresh = items.count { !it.read }
        binding.textNotificationsSub.text = if (fresh > 0) {
            context.getString(R.string.inbox_sub_new, fresh)
        } else {
            context.getString(R.string.inbox_sub_none)
        }
        binding.textNotificationsEmpty.isVisible = items.isEmpty()
        binding.textNotificationsSub.isVisible = items.isNotEmpty()
        binding.listNotifications.isVisible = items.isNotEmpty()
        binding.listNotifications.layoutManager = LinearLayoutManager(context)
        binding.listNotifications.adapter = Adapter(items)
        NotificationInbox.markAllRead(context)
    }

    private inner class Adapter(private val items: List<NotificationInbox.Item>) :
        RecyclerView.Adapter<Adapter.Holder>() {

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            Holder(ItemNotificationBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun onBindViewHolder(holder: Holder, position: Int) = with(holder.binding) {
            val item = items[position]
            val fresh = !item.read
            textKind.text = item.kind.emoji
            textTitle.text = item.title
            textBody.text = item.body
            textTime.text = DateUtils.getRelativeTimeSpanString(
                item.time,
                System.currentTimeMillis(),
                DateUtils.MINUTE_IN_MILLIS,
                DateUtils.FORMAT_ABBREV_RELATIVE,
            )
            // 새 알림: 흰 카드 + 빨간 점 + NEW + 진한 글자 / 본 알림: 바탕 없이, 그림·글자를 연하게
            rowNotification.background = if (fresh) ContextCompat.getDrawable(root.context, R.drawable.bg_card) else null
            dotNew.visibility = if (fresh) android.view.View.VISIBLE else android.view.View.INVISIBLE
            textNew.isVisible = fresh
            val ink = ContextCompat.getColor(root.context, if (fresh) R.color.ink else R.color.ink_muted)
            textTitle.setTextColor(ink)
            textKind.alpha = if (fresh) 1f else 0.55f
            textBody.alpha = if (fresh) 1f else 0.75f
            textTime.setTextColor(ContextCompat.getColor(root.context, if (fresh) R.color.berry else R.color.ink_muted))
        }

        inner class Holder(val binding: ItemNotificationBinding) : RecyclerView.ViewHolder(binding.root)
    }
}
