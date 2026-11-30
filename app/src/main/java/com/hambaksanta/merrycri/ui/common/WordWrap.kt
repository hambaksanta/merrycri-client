// ui/common/WordWrap.kt
package com.hambaksanta.merrycri.ui.common

/**
 * [A] 한글 줄바꿈 다듬기. 안드로이드는 한글을 글자마다 끊을 수 있어서 좁은 칸에서
 * '친구를 불러주세' / '요'처럼 낱말 끝 한 글자만 다음 줄로 떨어지곤 한다.
 * 글자(한글·영문·숫자) 사이에 '여기서 줄 바꾸지 마' 표시(U+2060, 눈에 안 보임)를 넣어 낱말 단위로만 줄이 바뀌게 한다.
 * 이모지 같은 글자 사이에는 넣지 않는다 (여러 조각으로 된 이모지가 깨지지 않게). 글자가 잘리지는 않는다.
 */
object WordWrap {
    private const val WORD_JOINER = 0x2060
    private const val NO_BREAK_SPACE = 0x00A0

    /** 낱말 안에서는 줄을 안 바꾼다 (띄어쓰기에서만 바뀜) */
    fun words(text: CharSequence): String = join(text, keepSpaces = false)

    /** 통째로 한 덩어리: 띄어쓰기에서도 안 바꾼다 (칸보다 길 때만 어쩔 수 없이 바뀜) */
    fun together(text: CharSequence): String = join(text, keepSpaces = true)

    private fun join(text: CharSequence, keepSpaces: Boolean): String {
        val source = text.toString()
        val out = StringBuilder()
        var previous = -1
        var i = 0
        while (i < source.length) {
            val cp = source.codePointAt(i)
            if (previous >= 0 && Character.isLetterOrDigit(previous) && Character.isLetterOrDigit(cp)) {
                out.appendCodePoint(WORD_JOINER)
            }
            out.appendCodePoint(if (keepSpaces && cp == ' '.code) NO_BREAK_SPACE else cp)
            previous = cp
            i += Character.charCount(cp)
        }
        return out.toString()
    }
}
