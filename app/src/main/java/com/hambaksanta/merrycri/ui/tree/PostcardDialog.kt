// ui/tree/PostcardDialog.kt
package com.hambaksanta.merrycri.ui.tree

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import com.hambaksanta.merrycri.MerryCriApp
import com.hambaksanta.merrycri.R
import com.hambaksanta.merrycri.core.audio.Sfx
import com.hambaksanta.merrycri.data.model.Letter
import com.hambaksanta.merrycri.databinding.DialogPostcardBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.min

/**
 * 받은 편지 한 통을 엽서 한 장으로 띄우는 팝업. 담당: A
 * - 트리의 장식을 누르면 그 장식의 엽서만, 우체통 엽서 모음(TreeLettersSheet)에서 엽서를 누르면 그 엽서를 띄운다
 * - 엽서를 누르면 빙글 돌아 앞면(장식·from 닉네임) ↔ 뒷면(편지 내용). 처음 뒷면을 볼 때 읽음 처리 + 종이·리본 소리
 * - 바깥(어두운 곳)을 누르거나 뒤로 가기로 닫힌다. 뒷면이 길면 엽서째 위아래로 넘겨 읽는다
 */
class PostcardDialog(
    context: Context,
    private val letter: Letter,
    private val ownerName: String,
    private val onOpenLetter: (Letter) -> Unit,
) : Dialog(context) {

    private val binding = DialogPostcardBinding.inflate(LayoutInflater.from(context))
    private val density = context.resources.displayMetrics.density
    private var back = false
    private var read = letter.opened

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(binding.root)
        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.62f)
        }
        setCanceledOnTouchOutside(true)
        binding.root.setOnClickListener { dismiss() }

        // 엽서 폭: 화면의 84%, 최대 300dp (너무 크지 않게)
        val width = min(context.resources.displayMetrics.widthPixels * 0.84f, 300 * density).toInt()
        binding.postcard.cardLetter.updateLayoutParams<ViewGroup.LayoutParams> { this.width = width }
        bind()
        binding.postcard.cardLetter.setOnClickListener { flip() }
    }

    private fun bind() = with(binding.postcard) {
        val paper = ContextCompat.getColor(context, R.color.postcard_paper)
        cardLetter.background = StampDrawable(paper, 5.5f * density, 15f * density)
        cardLetter.cameraDistance = 9000 * density
        layoutMiniStamp.background = StampDrawable(ContextCompat.getColor(context, R.color.postcard_butter), 3f * density, 8f * density)
        textContent.setLineColor(ContextCompat.getColor(context, R.color.postcard_line))

        // 앞면: 쓴 친구가 고른 엽서 색과 장식
        faceFront.background = PostcardPanelDrawable(
            ContextCompat.getColor(context, Postcard.colorRes(Postcard.styleOf(letter.postcard, letter.ornamentType))),
            seed = letter.id.hashCode(),
            density = density,
        )
        imageOrnament.setImageResource(TreeArt.ornamentRes(letter.ornamentType))
        textSender.text = letter.senderNickname
        textNew.isVisible = !letter.opened
        // 뒷면: 쓴 친구가 고른 글씨체
        imageMiniOrnament.setImageResource(TreeArt.ornamentRes(letter.ornamentType))
        textTo.text = ownerName
        // [C] 손글씨 폰트가 입혀진 textFrom은 XML ellipsize가 실기기에서 안 먹혀서
        // (WriteFragment.kt와 동일한 문제) 글자 수 기준으로 직접 "..." 처리한다.
        textFrom.text = ellipsizeNickname(letter.senderNickname)
        textDate.text = DATE.format(Date(letter.createdAt))
        textContent.text = letter.content
        val face = ResourcesCompat.getFont(context, Postcard.fontRes(letter.font))
        listOf(textContent, textTo, textFrom).forEach { it.typeface = face }
        showFace()
    }

    /** [C] From. 닉네임: 손글씨 폰트에서 ellipsize가 믿을 수 없어서 글자 수로 직접 자른다 */
    private fun ellipsizeNickname(name: String, maxChars: Int = 5): String =
        if (name.length > maxChars) name.take(maxChars) + "..." else name

    private fun showFace() = with(binding.postcard) {
        faceFront.visibility = if (back) View.INVISIBLE else View.VISIBLE
        faceBack.visibility = if (back) View.VISIBLE else View.INVISIBLE
    }

    /** 빙글: 옆으로 90° 돌아 얇아졌을 때 면을 바꾸고, 반대쪽에서 다시 돌아 나온다 */
    private fun flip() {
        val card = binding.postcard.cardLetter
        if (card.rotationY != 0f) return // 아직 도는 중
        back = !back
        if (back && !read) {
            read = true
            val app = context.applicationContext as MerryCriApp
            app.audio.playSfx(Sfx.PAPER)
            app.audio.playSfx(Sfx.RIBBON)
            onOpenLetter(letter)
            binding.postcard.textNew.isVisible = false
        }
        binding.textHint.isVisible = false
        card.animate().rotationY(90f).setDuration(FLIP_HALF_MS).setInterpolator(AccelerateInterpolator())
            .withEndAction {
                showFace()
                card.rotationY = -90f
                card.animate().rotationY(0f).setDuration(FLIP_HALF_MS + 60).setInterpolator(DecelerateInterpolator()).start()
            }
            .start()
    }

    private companion object {
        const val FLIP_HALF_MS = 170L
        val DATE = SimpleDateFormat("yyyy.MM.dd", Locale.KOREA).apply { timeZone = TimeZone.getTimeZone("Asia/Seoul") }
    }
}
