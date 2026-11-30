// ui/common/InputBoxAlign.kt
package com.hambaksanta.merrycri.ui.common

import android.view.View
import com.google.android.material.textfield.TextInputLayout

/**
 * [A] 입력 칸 옆 버튼([추가], [저장])을 입력 상자 테두리와 위·아래가 딱 맞게 붙인다.
 * TextInputLayout은 상자 위에 떠 있는 안내 글자 자리와 아래 글자 수 자리를 따로 가져서,
 * XML 여백만으로는 폰마다 버튼이 상자보다 작거나 위아래로 어긋난다.
 * → 실제 상자(입력 칸) 자리를 재서 버튼 높이를 상자와 같게 하고, 위쪽 선을 상자 위쪽 선에 맞춘다.
 * 버튼과 입력 칸은 같은 부모 안에 있어야 한다.
 */
object InputBoxAlign {

    fun match(button: View, input: TextInputLayout) {
        val update = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> apply(button, input) }
        input.addOnLayoutChangeListener(update)
        button.addOnLayoutChangeListener(update)
    }

    private fun apply(button: View, input: TextInputLayout) {
        val box = input.editText ?: return
        if (box.height == 0 || button.height == 0) return
        val params = button.layoutParams ?: return
        if (params.height != box.height) {
            params.height = box.height
            // 배치 도중에 크기를 바꾸면 경고가 나므로 다음 차례에 (바뀐 뒤 다시 불려서 위치를 맞춘다)
            button.post { button.layoutParams = params }
            return
        }
        var boxTop = 0
        var view: View = box
        while (view !== input) {
            boxTop += view.top
            view = view.parent as? View ?: return
        }
        val dy = (input.top + boxTop - button.top).toFloat()
        if (button.translationY != dy) button.translationY = dy
    }
}
