// ui/tree/TreeLettersSheet.kt
package com.hambaksanta.merrycri.ui.tree

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.hambaksanta.merrycri.R
import com.hambaksanta.merrycri.data.model.Letter
import com.hambaksanta.merrycri.databinding.ItemPostcardGridBinding
import com.hambaksanta.merrycri.databinding.SheetTreeLettersBinding

/**
 * 트리 탭의 '받은 편지' 팝업. 화면 가운데 둥근 카드로 뜨고, 바깥을 누르거나 뒤로 가기로 닫힌다. 담당: A
 * 상태는 넷 중 하나: 불러오는 중 / 아직 편지 없음 / 12/25 전 잠금(D-day를 크게) / 편지 목록
 * 편지 목록(우체통): 카드 바탕이 빨강으로 바뀌고 작은 우표 엽서가 도착한 순서대로 두 줄씩 늘어선다.
 *   엽서를 누르면 그 엽서가 팝업(PostcardDialog)으로 크게 뜨고, 거기서 빙글 뒤집어 읽는다 (처음 뒷면을 볼 때 읽음 처리)
 *   앞면 엽서 색과 뒷면 글씨체는 쓴 친구가 편지 쓰기에서 고른 그대로 (예전 편지는 장식에 어울리는 엽서 + 영롱체)
 * [ownerName]: 엽서 뒷면 'Dear. ○○'에 쓸 내 닉네임
 */
class TreeLettersSheet(
    context: Context,
    private val ownerName: String,
    private val onOpenLetter: (Letter) -> Unit,
) : Dialog(context) {

    private val binding = SheetTreeLettersBinding.inflate(LayoutInflater.from(context))
    private val adapter = LetterAdapter()
    private var postcard: PostcardDialog? = null
    private val density = context.resources.displayMetrics.density

    private val panelBackground = GradientDrawable().apply {
        cornerRadius = 26f * density
        setColor(ContextCompat.getColor(context, R.color.cream))
    }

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
        binding.rootLetters.setOnClickListener { dismiss() }
        binding.panelLetters.background = panelBackground
        // 카드 폭: 화면 폭에서 양옆 여백을 뺀 만큼, 태블릿에서는 최대 440dp
        val maxWidth = (440 * density).toInt()
        val available = context.resources.displayMetrics.widthPixels - (48 * density).toInt()
        binding.panelLetters.updateLayoutParams<FrameLayout.LayoutParams> { width = minOf(available, maxWidth) }
        binding.listLetters.layoutManager = GridLayoutManager(context, 2)
        binding.listLetters.adapter = adapter
    }

    fun showLoading(count: Int) = with(binding) {
        textSheetTitle.text = context.getString(R.string.tree_letters_title, count)
        textSheetSub.isVisible = false
        display(progress = true)
    }

    fun showEmpty() = with(binding) {
        textSheetTitle.setText(R.string.tree_letters_empty_title)
        textSheetSub.isVisible = false
        textLockedDday.isVisible = false
        imageLocked.setImageResource(R.drawable.orn_bauble)
        textLockedTitle.setText(R.string.tree_letters_empty_title_card)
        textLockedBody.setText(R.string.tree_letters_empty_body)
        display(locked = true)
    }

    /**
     * 12/25 전. [ornamentType]이 있으면(장식을 누름) 누른 장식 그림으로 보여주고,
     * 제목은 '받은 편지 N통' 대신 '○○님에게서 온 편지' ([senderName] = 그 장식을 단 친구, 모르면 '친구에게서 온 편지')
     */
    fun showLocked(count: Int, daysLeft: Long, ornamentType: String?, senderName: String? = null) = with(binding) {
        if (ornamentType != null) {
            setLockedSender(senderName)
        } else {
            textSheetTitle.text = context.getString(R.string.tree_letters_title, count)
        }
        textSheetSub.isVisible = false
        imageLocked.setImageResource(ornamentType?.let(TreeArt::ornamentRes) ?: R.drawable.orn_gift)
        // 두 줄: 크게 'D-25' / 그 아래 '크리스마스에 열려요' (당일·지난 뒤에는 '곧 열려요!'만)
        textLockedDday.isVisible = daysLeft > 0
        textLockedDday.text = context.getString(R.string.tree_letters_locked_dday, daysLeft.toInt())
        textLockedTitle.setText(if (daysLeft > 0) R.string.tree_letters_locked_title else R.string.tree_letters_locked_title_soon)
        textLockedBody.text = if (ornamentType != null) {
            context.getString(R.string.tree_letters_locked_ornament)
        } else {
            context.getString(R.string.tree_letters_locked_body, count)
        }
        display(locked = true)
    }

    /** 장식을 단 친구 닉네임을 나중에 찾았을 때 제목만 바꾼다 */
    fun setLockedSender(senderName: String?) {
        binding.textSheetTitle.text = if (senderName.isNullOrBlank()) {
            context.getString(R.string.tree_letters_from_title_unknown)
        } else {
            context.getString(R.string.tree_letters_from_title, senderName)
        }
    }

    fun showError() = with(binding) {
        textSheetSub.isVisible = false
        display(error = true)
    }

    /** 편지 목록: 작은 엽서를 도착한 순서대로 */
    fun showLetters(letters: List<Letter>) = with(binding) {
        textSheetTitle.text = context.getString(R.string.tree_letters_title, letters.size)
        textSheetSub.setText(R.string.tree_letters_sub_open)
        textSheetSub.isVisible = true
        adapter.submit(letters.sortedBy { it.createdAt })
        display(list = true)
        usePostcardSheet()
    }

    /** 엽서 하나를 팝업으로. 읽으면 모음의 '새 편지' 표시도 지운다 */
    private fun openPostcard(letter: Letter) {
        if (postcard?.isShowing == true) return
        postcard = PostcardDialog(context, letter, ownerName) { opened ->
            onOpenLetter(opened)
            adapter.markRead(opened.id)
        }.also { it.show() }
    }

    /** 시트가 닫힐 때(트리 탭을 떠날 때 등) 위에 뜬 엽서 팝업도 같이 닫는다 */
    override fun dismiss() {
        postcard?.dismiss()
        postcard = null
        super.dismiss()
    }

    private fun display(progress: Boolean = false, locked: Boolean = false, error: Boolean = false, list: Boolean = false) =
        with(binding) {
            progressLetters.isVisible = progress
            layoutLocked.isVisible = locked
            textLettersError.isVisible = error
            listLetters.isVisible = list
        }

    /** 엽서를 늘어놓는 벽돌빨강 바탕 + 밝은 머리글 (우표 사이로 바탕이 보인다) */
    private fun usePostcardSheet() = with(binding) {
        panelBackground.setColor(ContextCompat.getColor(context, R.color.postcard_sheet))
        textSheetTitle.setTextColor(ContextCompat.getColor(context, R.color.postcard_paper))
        textSheetSub.setTextColor(ContextCompat.getColor(context, R.color.postcard_peach))
    }

    private inner class LetterAdapter : RecyclerView.Adapter<LetterAdapter.Holder>() {
        private var items: List<Letter> = emptyList()
        private val read = mutableSetOf<String>()

        fun submit(list: List<Letter>) {
            items = list
            @Suppress("NotifyDataSetChanged")
            notifyDataSetChanged()
        }

        fun markRead(id: String) {
            if (!read.add(id)) return
            val index = items.indexOfFirst { it.id == id }
            if (index >= 0) notifyItemChanged(index)
        }

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val binding = ItemPostcardGridBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            binding.cardMini.background = StampDrawable(ContextCompat.getColor(context, R.color.postcard_paper), 4f * density, 11f * density)
            return Holder(binding)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) = with(holder.binding) {
            val letter = items[position]
            panel.background = PostcardPanelDrawable(
                ContextCompat.getColor(context, Postcard.colorRes(Postcard.styleOf(letter.postcard, letter.ornamentType))),
                seed = letter.id.hashCode(),
                density = density,
            )
            imageOrnament.setImageResource(TreeArt.ornamentRes(letter.ornamentType))
            textSender.text = letter.senderNickname
            textNew.isVisible = !letter.opened && letter.id !in read
            cardMini.setOnClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) openPostcard(items[pos])
            }
        }

        inner class Holder(val binding: ItemPostcardGridBinding) : RecyclerView.ViewHolder(binding.root)
    }
}
