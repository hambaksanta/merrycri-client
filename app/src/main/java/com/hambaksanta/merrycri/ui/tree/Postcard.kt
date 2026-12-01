// ui/tree/Postcard.kt
package com.hambaksanta.merrycri.ui.tree

import androidx.annotation.ColorRes
import androidx.annotation.FontRes
import androidx.annotation.StringRes
import com.hambaksanta.merrycri.R

/**
 * 편지 엽서의 고를 수 있는 것들. 담당: A
 * - 엽서(앞면 바탕색) 5가지: 편지 쓰기에서 고르고, 받은 편지 엽서 앞면에 그대로 쓰인다
 * - 글씨체 2가지: 편지 쓰기에서 고르고, 엽서 뒷면 편지 내용에 그대로 쓰인다
 * 값은 letters/{owner}/{id}의 postcard·font 에 저장한다 (서버 규칙과 같은 이름). 저장값이 없는 예전 편지는
 * 장식에 어울리는 엽서 + 영롱체로 보여준다.
 */
object Postcard {
    const val FONT_YOUNGLONG = "younglong"
    const val FONT_DUJUN = "dujun"
    val FONTS = listOf(FONT_YOUNGLONG, FONT_DUJUN)

    val STYLES = listOf("mint", "sky", "butter", "coral", "pink")

    @ColorRes
    fun colorRes(style: String): Int = when (style) {
        "mint" -> R.color.postcard_mint
        "butter" -> R.color.postcard_butter
        "coral" -> R.color.postcard_coral
        "pink" -> R.color.postcard_pink
        else -> R.color.postcard_sky
    }

    /** 장식 색과 겹치지 않는 엽서 (빨강 장식 → 민트, 금빛 → 하늘, 파랑 → 코랄, 초록 → 분홍) */
    fun defaultStyleFor(ornamentType: String?): String = when (ornamentType) {
        "bauble", "bell" -> "mint"
        "cane" -> "butter"
        "snow" -> "coral"
        "gift" -> "pink"
        else -> "sky"
    }

    /** 편지에 저장된 엽서. 없거나 모르는 값이면 장식에 어울리는 엽서 */
    fun styleOf(saved: String?, ornamentType: String?): String =
        saved?.takeIf { it in STYLES } ?: defaultStyleFor(ornamentType)

    @FontRes
    fun fontRes(font: String?): Int = if (font == FONT_DUJUN) R.font.griun_dujundujun else R.font.ownglyph_younglong

    @StringRes
    fun fontNameRes(font: String): Int = if (font == FONT_DUJUN) R.string.letter_font_dujun else R.string.letter_font_younglong
}
