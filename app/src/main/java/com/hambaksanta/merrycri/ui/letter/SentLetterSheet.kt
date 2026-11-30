// ui/letter/SentLetterSheet.kt
package com.hambaksanta.merrycri.ui.letter

import android.content.Context
import android.view.LayoutInflater
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.hambaksanta.merrycri.R
import com.hambaksanta.merrycri.data.room.SentLetter
import com.hambaksanta.merrycri.databinding.SheetSentLetterBinding
import com.hambaksanta.merrycri.ui.tree.Postcard
import com.hambaksanta.merrycri.ui.tree.StampDrawable
import com.hambaksanta.merrycri.ui.tree.TreeArt
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 친구 트리에서 '내가 쓴 장식'(불빛 표시)을 누르면 뜬다. 서버에는 다시 물어볼 수 없어서
 * (letters 보안 규칙상 받는 사람만 읽을 수 있음) 보낼 때 내 폰에 남겨 둔 사본([SentLetter])을 그대로 보여준다.
 * 담당: C
 */
class SentLetterSheet(
    context: Context,
    recipientNickname: String,
    letter: SentLetter,
) : BottomSheetDialog(context) {
    private val binding = SheetSentLetterBinding.inflate(LayoutInflater.from(context))

    init {
        setContentView(binding.root)
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
        behavior.skipCollapsed = true

        val density = context.resources.displayMetrics.density
        binding.cardLetter.background = StampDrawable(
            ContextCompat.getColor(context, R.color.postcard_paper),
            6.5f * density,
            17f * density,
        )
        binding.imageOrnament.setImageResource(TreeArt.ornamentRes(letter.ornamentType))
        binding.textTo.text = context.getString(R.string.sent_letter_to_format, recipientNickname)
        binding.textContent.text = letter.content
        binding.textContent.setLineColor(ContextCompat.getColor(context, R.color.postcard_line))
        ResourcesCompat.getFont(context, Postcard.fontRes(letter.font))?.let { binding.textContent.typeface = it }
        binding.textDate.text = DATE_FORMAT.format(Date(letter.createdAt))
    }

    private companion object {
        val DATE_FORMAT = SimpleDateFormat("yyyy.MM.dd", Locale.KOREA).apply {
            timeZone = TimeZone.getTimeZone("Asia/Seoul")
        }
    }
}
