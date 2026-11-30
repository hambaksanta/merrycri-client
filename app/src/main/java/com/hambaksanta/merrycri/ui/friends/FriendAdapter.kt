// ui/friends/FriendAdapter.kt
package com.hambaksanta.merrycri.ui.friends

import android.content.Context
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.hambaksanta.merrycri.R
import com.hambaksanta.merrycri.databinding.ItemFriendBinding
import com.hambaksanta.merrycri.ui.common.WordWrap
import com.hambaksanta.merrycri.ui.tree.SpeechBubbleDrawable

/**
 * 친구 목록 줄. 카드(root)를 탭하면 그 친구 트리를 구경하러 간다(onTreeClick).
 * "편지 쓰기" 칩을 탭하면 편지 쓰기 화면으로(onWriteLetterClick, 오늘 이미 썼으면 숨김),
 * "게임하러 가기" 칩을 탭하면 그 친구 트리 경쟁 모드로 미니게임을 띄운다(onPlayGameClick).
 * 이 친구에게 편지를 한 번도 안 썼으면 칩을 흐리게 표시하고, 눌러도 게임은 안 뜨고 안내 토스트만 보여준다. 담당: C
 */
class FriendAdapter(
    private val onTreeClick: (FriendListItem) -> Unit = {},
    private val onWriteLetterClick: (FriendListItem) -> Unit = {},
    private val onPlayGameClick: (FriendListItem) -> Unit = {},
) : ListAdapter<FriendListItem, FriendAdapter.FriendViewHolder>(DiffCallback) {
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FriendViewHolder {
        val binding = ItemFriendBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return FriendViewHolder(binding, onTreeClick, onWriteLetterClick, onPlayGameClick)
    }

    override fun onBindViewHolder(holder: FriendViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    class FriendViewHolder(
        private val binding: ItemFriendBinding,
        private val onTreeClick: (FriendListItem) -> Unit,
        private val onWriteLetterClick: (FriendListItem) -> Unit,
        private val onPlayGameClick: (FriendListItem) -> Unit,
    ) : RecyclerView.ViewHolder(binding.root) {
        // [A] 1등 점수 말풍선 바탕 (꼬리가 왼쪽 이름을 가리킴)
        init {
            binding.topScoreText.background = SpeechBubbleDrawable(
                ContextCompat.getColor(binding.root.context, R.color.white),
                binding.root.resources.displayMetrics.density,
                tailLeft = true,
            )
        }

        fun bind(item: FriendListItem) = with(binding) {
            val context = root.context
            val stage = context.getString(
                when (item.treeStage) {
                    1 -> R.string.tree_stage_1
                    2 -> R.string.tree_stage_2
                    3 -> R.string.tree_stage_3
                    4 -> R.string.tree_stage_4
                    else -> R.string.tree_stage_5
                },
            )
            friendNickname.text = nameWithStage(context, item.nickname, stage)
            // 말풍선 안에서 줄이 바뀌어도 낱말(닉네임·점수)은 쪼개지 않는다
            topScoreText.text = WordWrap.words(
                item.topScore?.let { score ->
                    context.getString(R.string.friends_top_score_format, score.nickname, score.best)
                } ?: context.getString(R.string.friends_no_score_yet),
            )
            friendTreeImage.setImageResource(
                when (item.treeStage) {
                    1 -> R.drawable.tree_lv1
                    2 -> R.drawable.tree_lv2
                    3 -> R.drawable.tree_lv3
                    4 -> R.drawable.tree_lv4
                    else -> R.drawable.tree_lv5
                },
            )
            // 편지는 하루 한 통. 오늘 이미 썼으면 "편지 쓰기" 칩을 숨기고 '오늘 보냄' 표시만 남긴다.
            statusDone.isVisible = item.wroteToday
            statusTodo.isVisible = !item.wroteToday
            statusTodo.setOnClickListener { onWriteLetterClick(item) }
            // 이 친구에게 편지를 한 번도 안 썼으면 게임·리더보드를 잠근다. 칩은 눌리지만 안내만 뜬다.
            playGameButton.alpha = if (item.hasWrittenLetter) 1f else 0.45f
            playGameButton.setOnClickListener {
                if (item.hasWrittenLetter) {
                    onPlayGameClick(item)
                } else {
                    Toast.makeText(root.context, R.string.friends_game_locked_hint, Toast.LENGTH_SHORT).show()
                }
            }
            // 카드 전체(root)를 탭하면 그 친구 트리 구경 화면으로 이동한다. 편지/게임 버튼은 각자 클릭을 따로 소비한다.
            root.setOnClickListener { onTreeClick(item) }
        }
    }

    private companion object {
        /**
         * [A] '닉네임 Lv1 앙상한 나무' 한 줄 글자: 닉네임은 굵게·크게(19sp, 진한 색), 단계는 작게·흐리게.
         * 닉네임과 단계는 각각 한 덩어리로 붙여서(글자 사이 줄바꿈 금지) 좁으면 단계 전체가 다음 줄로 내려간다.
         * 글자는 줄이 바뀔 뿐 잘리지 않는다.
         */
        fun nameWithStage(context: Context, nickname: String, stage: String): CharSequence {
            val metrics = context.resources.displayMetrics
            val builder = SpannableStringBuilder()
            val name = WordWrap.together(nickname)
            builder.append(name)
            builder.setSpan(StyleSpan(Typeface.BOLD), 0, name.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            builder.setSpan(
                AbsoluteSizeSpan(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 19f, metrics).toInt()),
                0, name.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
            builder.setSpan(
                ForegroundColorSpan(ContextCompat.getColor(context, R.color.ink)),
                0, name.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
            builder.append(' ').append(WordWrap.together(stage))
            return builder
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<FriendListItem>() {
        override fun areItemsTheSame(oldItem: FriendListItem, newItem: FriendListItem): Boolean =
            oldItem.uid == newItem.uid

        override fun areContentsTheSame(oldItem: FriendListItem, newItem: FriendListItem): Boolean =
            oldItem == newItem
    }
}
