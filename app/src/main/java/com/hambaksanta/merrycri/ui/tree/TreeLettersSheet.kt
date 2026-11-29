// ui/tree/TreeLettersSheet.kt
package com.hambaksanta.merrycri.ui.tree

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.hambaksanta.merrycri.MerryCriApp
import com.hambaksanta.merrycri.R
import com.hambaksanta.merrycri.core.audio.Sfx
import com.hambaksanta.merrycri.data.model.Letter
import com.hambaksanta.merrycri.databinding.ItemTreeLetterBinding
import com.hambaksanta.merrycri.databinding.SheetTreeLettersBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 트리 탭의 '받은 편지' 아래 시트. 담당: A
 * 상태는 넷 중 하나: 불러오는 중 / 아직 편지 없음 / 12/25 전 잠금 / 편지 목록
 * 편지 목록: 시트 바탕이 벽돌빨강으로 바뀌고 편지가 우표 모양 엽서로 늘어선다.
 *   누르면 엽서가 빙글 돌아 앞면(장식·from 닉네임) ↔ 뒷면(편지 내용). 처음 뒷면을 볼 때 읽음 처리
 *   뒷면 글씨체는 영롱체/두준두준체 중에서 고르고, 기기에 기억한다
 * [ownerName]: 엽서 뒷면 'Dear. ○○'에 쓸 내 닉네임
 */
class TreeLettersSheet(
    context: Context,
    private val ownerName: String,
    private val onOpenLetter: (Letter) -> Unit,
) : BottomSheetDialog(context) {

    private val binding = SheetTreeLettersBinding.inflate(LayoutInflater.from(context))
    private val adapter = LetterAdapter()
    private val app = context.applicationContext as MerryCriApp

    /** 편지를 처음 펼칠 때 나는 효과음(종이 + 리본). 담당: C가 효과음만 추가 */
    private fun playOpenLetterSfx() {
        app.audio.playSfx(Sfx.PAPER)
        app.audio.playSfx(Sfx.RIBBON)
    }

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val density = context.resources.displayMetrics.density
    private val fontYounglong: Typeface? by lazy { ResourcesCompat.getFont(context, R.font.ownglyph_younglong) }
    private val fontDujun: Typeface? by lazy { ResourcesCompat.getFont(context, R.font.griun_dujundujun) }
    private var letterFont: String = prefs.getString(KEY_FONT, FONT_YOUNGLONG) ?: FONT_YOUNGLONG

    init {
        setContentView(binding.root)
        binding.chipFontYounglong.setOnClickListener { chooseFont(FONT_YOUNGLONG) }
        binding.chipFontDujun.setOnClickListener { chooseFont(FONT_DUJUN) }
        markFontChips()
        binding.listLetters.layoutManager = LinearLayoutManager(context)
        binding.listLetters.adapter = adapter
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
        behavior.skipCollapsed = true
    }

    fun showLoading(count: Int) = with(binding) {
        textSheetTitle.text = context.getString(R.string.tree_letters_title, count)
        textSheetSub.isVisible = false
        display(progress = true)
    }

    fun showEmpty() = with(binding) {
        textSheetTitle.setText(R.string.tree_letters_empty_title)
        textSheetSub.isVisible = false
        imageLocked.setImageResource(R.drawable.orn_bauble)
        textLockedTitle.setText(R.string.tree_letters_empty_title_card)
        textLockedBody.setText(R.string.tree_letters_empty_body)
        display(locked = true)
    }

    /** 12/25 전. [ornamentType]이 있으면 누른 장식 그림으로 보여준다 */
    fun showLocked(count: Int, daysLeft: Long, ornamentType: String?) = with(binding) {
        textSheetTitle.text = context.getString(R.string.tree_letters_title, count)
        textSheetSub.setText(R.string.tree_letters_sub_locked)
        textSheetSub.isVisible = true
        imageLocked.setImageResource(ornamentType?.let(TreeArt::ornamentRes) ?: R.drawable.orn_gift)
        textLockedTitle.text = if (daysLeft > 0) {
            context.getString(R.string.tree_letters_locked_title, daysLeft.toInt())
        } else {
            context.getString(R.string.tree_letters_locked_title_soon)
        }
        textLockedBody.text = if (ornamentType != null) {
            context.getString(R.string.tree_letters_locked_ornament)
        } else {
            context.getString(R.string.tree_letters_locked_body, count)
        }
        display(locked = true)
    }

    fun showError() = with(binding) {
        textSheetSub.isVisible = false
        display(error = true)
    }

    /** 편지 목록. [focus]가 있으면 그 편지를 펼치고 그 자리로 스크롤한다 */
    fun showLetters(letters: List<Letter>, focus: Letter?) = with(binding) {
        textSheetTitle.text = context.getString(R.string.tree_letters_title, letters.size)
        textSheetSub.setText(R.string.tree_letters_sub_open)
        textSheetSub.isVisible = true
        adapter.submit(letters, focus?.id)
        display(list = true)
        usePostcardSheet()
        if (focus != null) {
            val index = letters.indexOfFirst { it.id == focus.id }
            if (index >= 0) {
                listLetters.scrollToPosition(index)
                playOpenLetterSfx()
                onOpenLetter(focus)
            }
        }
    }

    private fun display(progress: Boolean = false, locked: Boolean = false, error: Boolean = false, list: Boolean = false) =
        with(binding) {
            progressLetters.isVisible = progress
            layoutLocked.isVisible = locked
            textLettersError.isVisible = error
            listLetters.isVisible = list
            layoutLetterFont.isVisible = list
        }

    /** 엽서를 늘어놓는 벽돌빨강 바탕 + 밝은 머리글 (우표 사이로 바탕이 보인다) */
    private fun usePostcardSheet() = with(binding) {
        val sheetColor = ContextCompat.getColor(context, R.color.postcard_sheet)
        findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            ?.backgroundTintList = ColorStateList.valueOf(sheetColor)
        textSheetTitle.setTextColor(ContextCompat.getColor(context, R.color.postcard_paper))
        textSheetSub.setTextColor(ContextCompat.getColor(context, R.color.postcard_peach))
    }

    // ---------------------------------------------------------------- 글씨체

    private fun chooseFont(font: String) {
        if (font == letterFont) return
        letterFont = font
        prefs.edit().putString(KEY_FONT, font).apply()
        markFontChips()
        @Suppress("NotifyDataSetChanged")
        adapter.notifyDataSetChanged()
    }

    private fun markFontChips() = with(binding) {
        chipFontYounglong.isSelected = letterFont == FONT_YOUNGLONG
        chipFontDujun.isSelected = letterFont == FONT_DUJUN
    }

    private fun letterTypeface(): Typeface? = if (letterFont == FONT_DUJUN) fontDujun else fontYounglong

    private inner class LetterAdapter : RecyclerView.Adapter<LetterAdapter.Holder>() {
        private var items: List<Letter> = emptyList()
        /** 뒷면을 보고 있는 엽서 */
        private val flipped = mutableSetOf<String>()
        private val read = mutableSetOf<String>()
        private val dateFormat = SimpleDateFormat("yyyy.MM.dd", Locale.KOREA).apply {
            timeZone = TimeZone.getTimeZone("Asia/Seoul")
        }

        fun submit(list: List<Letter>, focusId: String?) {
            items = list
            flipped.clear()
            focusId?.let { flipped += it; read += it }
            @Suppress("NotifyDataSetChanged")
            notifyDataSetChanged()
        }

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val binding = ItemTreeLetterBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            val paper = ContextCompat.getColor(context, R.color.postcard_paper)
            binding.cardLetter.background = StampDrawable(paper, 6.5f * density, 17f * density)
            binding.cardLetter.cameraDistance = 9000 * density
            binding.layoutMiniStamp.background =
                StampDrawable(ContextCompat.getColor(context, R.color.postcard_butter), 3f * density, 8f * density)
            binding.textContent.setLineColor(ContextCompat.getColor(context, R.color.postcard_line))
            return Holder(binding)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) = with(holder.binding) {
            val letter = items[position]
            // 앞면: 보낸 친구가 고른 장식이 또렷하게 보이는 바탕색
            faceFront.background = PostcardPanelDrawable(
                ContextCompat.getColor(context, panelColor(letter.ornamentType)),
                seed = letter.id.hashCode(),
                density = density,
            )
            imageOrnament.setImageResource(TreeArt.ornamentRes(letter.ornamentType))
            textSender.text = letter.senderNickname
            textNew.isVisible = !letter.opened && letter.id !in read
            // 뒷면
            imageMiniOrnament.setImageResource(TreeArt.ornamentRes(letter.ornamentType))
            textTo.text = ownerName
            textFrom.text = letter.senderNickname
            textDate.text = dateFormat.format(Date(letter.createdAt))
            textContent.text = letter.content
            val face = letterTypeface()
            listOf(textContent, textTo, textFrom).forEach { it.typeface = face }

            cardLetter.animate().cancel()
            cardLetter.rotationY = 0f
            showFace(holder, letter.id in flipped)
            cardLetter.setOnClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION) return@setOnClickListener
                flip(holder, items[pos])
            }
        }

        private fun showFace(holder: Holder, back: Boolean) = with(holder.binding) {
            faceFront.visibility = if (back) View.INVISIBLE else View.VISIBLE
            faceBack.visibility = if (back) View.VISIBLE else View.INVISIBLE
        }

        /** 빙글: 옆으로 90° 돌아 얇아졌을 때 면을 바꾸고, 반대쪽에서 다시 돌아 나온다 */
        private fun flip(holder: Holder, letter: Letter) {
            val card = holder.binding.cardLetter
            if (card.rotationY != 0f) return // 아직 도는 중
            val toBack = letter.id !in flipped
            if (toBack) flipped += letter.id else flipped -= letter.id
            if (toBack && read.add(letter.id)) {
                playOpenLetterSfx()
                onOpenLetter(letter)
                holder.binding.textNew.isVisible = false
            }
            card.animate().rotationY(90f).setDuration(FLIP_HALF_MS).setInterpolator(AccelerateInterpolator())
                .withEndAction {
                    showFace(holder, toBack)
                    card.rotationY = -90f
                    card.animate().rotationY(0f).setDuration(FLIP_HALF_MS + 60).setInterpolator(DecelerateInterpolator()).start()
                }
                .start()
        }

        inner class Holder(val binding: ItemTreeLetterBinding) : RecyclerView.ViewHolder(binding.root)
    }

    private companion object {
        const val PREFS = "letters"
        const val KEY_FONT = "letter_font"
        const val FONT_YOUNGLONG = "younglong"
        const val FONT_DUJUN = "dujun"
        const val FLIP_HALF_MS = 170L

        /** 장식 색과 겹치지 않는 앞면 바탕 (빨강 장식 → 민트, 금빛 → 하늘, 파랑 → 코랄, 초록 → 분홍) */
        fun panelColor(ornamentType: String): Int = when (ornamentType) {
            "bauble", "bell" -> R.color.postcard_mint
            "star" -> R.color.postcard_sky
            "cane" -> R.color.postcard_butter
            "snow" -> R.color.postcard_coral
            "gift" -> R.color.postcard_pink
            else -> R.color.postcard_sky
        }
    }
}
