// ui/leaderboard/ScoreAdapter.kt
package com.hambaksanta.merrycri.ui.leaderboard

import android.content.Context
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.hambaksanta.merrycri.R
import com.hambaksanta.merrycri.data.model.Score
import com.hambaksanta.merrycri.databinding.ItemLeaderboardPodiumBinding
import com.hambaksanta.merrycri.databinding.ItemScoreBinding

/**
 * 리더보드 목록. 1~3위는 시상대(podium) 한 줄로 묶어서 보여주고, 4위부터는 기존 순위 줄을 그대로 쓴다.
 * 내 줄은 [myUid]와 비교해 강조한다. 담당: C
 */
class ScoreAdapter(private val myUid: String?) : ListAdapter<Score, RecyclerView.ViewHolder>(DIFF) {

    class PodiumViewHolder(val binding: ItemLeaderboardPodiumBinding) : RecyclerView.ViewHolder(binding.root)
    class RowViewHolder(val binding: ItemScoreBinding) : RecyclerView.ViewHolder(binding.root)

    /** 1~3위는 podium 한 칸으로 묶이므로, 실제 아이템 수는 (podium 1칸) + (4위부터 남은 줄 수). */
    override fun getItemCount(): Int {
        val size = currentList.size
        if (size == 0) return 0
        return 1 + (size - MAX_PODIUM).coerceAtLeast(0)
    }

    override fun getItemViewType(position: Int): Int =
        if (position == 0) VIEW_TYPE_PODIUM else VIEW_TYPE_ROW

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
        if (viewType == VIEW_TYPE_PODIUM) {
            PodiumViewHolder(
                ItemLeaderboardPodiumBinding.inflate(LayoutInflater.from(parent.context), parent, false),
            )
        } else {
            RowViewHolder(ItemScoreBinding.inflate(LayoutInflater.from(parent.context), parent, false))
        }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (holder) {
            is PodiumViewHolder -> bindPodium(holder)
            is RowViewHolder -> {
                // position 1 = 4위(index 3), position 2 = 5위(index 4) ...
                val index = position + MAX_PODIUM - 1
                bindRow(holder, currentList[index], rank = index + 1)
            }
        }
    }

    private fun bindPodium(holder: PodiumViewHolder) = with(holder.binding) {
        val context = root.context
        bindPodiumColumn(context, podiumFirstBadge, podiumFirstName, podiumFirstScore, currentList.getOrNull(0), rank = 1)

        val second = currentList.getOrNull(1)
        podiumSecondColumn.isVisible = second != null
        bindPodiumColumn(context, podiumSecondBadge, podiumSecondName, podiumSecondScore, second, rank = 2)

        val third = currentList.getOrNull(2)
        podiumThirdColumn.isVisible = third != null
        bindPodiumColumn(context, podiumThirdBadge, podiumThirdName, podiumThirdScore, third, rank = 3)
    }

    private fun bindPodiumColumn(
        context: Context,
        badge: TextView,
        name: TextView,
        scoreText: TextView,
        score: Score?,
        rank: Int,
    ) {
        if (score == null) return
        badge.text = rank.toString()
        badge.background.mutate().setTint(ContextCompat.getColor(context, rankColor(rank)))
        name.text = displayName(context, score)
        scoreText.text = context.getString(R.string.leaderboard_score_format, score.best)
    }

    private fun bindRow(holder: RowViewHolder, score: Score, rank: Int) {
        val context = holder.binding.root.context
        val isMe = myUid != null && myUid == score.writerUid

        holder.binding.rankBadge.text = rank.toString()
        holder.binding.rankBadge.background.mutate().setTint(ContextCompat.getColor(context, rankColor(rank)))
        holder.binding.scoreNicknameText.text = displayName(context, score)
        holder.binding.scoreValueText.text = context.getString(R.string.leaderboard_score_format, score.best)
        holder.binding.scoreRow.setBackgroundResource(if (isMe) R.drawable.bg_my_rank else R.drawable.bg_score_row)
    }

    private fun displayName(context: Context, score: Score): String {
        val isMe = myUid != null && myUid == score.writerUid
        return if (isMe) score.nickname + context.getString(R.string.leaderboard_me_suffix) else score.nickname
    }

    private fun rankColor(rank: Int) = when (rank) {
        1 -> R.color.gold
        2 -> R.color.silver
        3 -> R.color.bronze
        else -> R.color.ink_muted
    }

    companion object {
        private const val VIEW_TYPE_PODIUM = 0
        private const val VIEW_TYPE_ROW = 1
        private const val MAX_PODIUM = 3

        private val DIFF = object : DiffUtil.ItemCallback<Score>() {
            override fun areItemsTheSame(oldItem: Score, newItem: Score) = oldItem.writerUid == newItem.writerUid
            override fun areContentsTheSame(oldItem: Score, newItem: Score) = oldItem == newItem
        }
    }
}
