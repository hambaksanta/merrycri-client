// ui/common/TabTop.kt
package com.hambaksanta.merrycri.ui.common

import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding

/**
 * [A] 모든 탭 화면 맨 위 여백을 트리 탭과 똑같이: 상태 표시줄 높이 + [extraTop].
 * 안드로이드 15부터는 화면이 상태 표시줄 뒤까지 그려져서, 상태 표시줄 높이를 따로 더하지 않으면
 * 친구·설정·게임 탭 제목이 트리 탭보다 위로 올라붙어 보였다.
 * 트리 탭은 TreeFragment가 같은 계산(tab_top_space + 상태 표시줄)을 직접 한다.
 */
object TabTop {

    /** [view]의 위쪽 안 여백 = 상태 표시줄 높이 + [extraTop](px) */
    fun apply(view: View, extraTop: Int) {
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            v.updatePadding(top = extraTop + statusBar(insets))
            insets
        }
        ViewCompat.requestApplyInsets(view)
    }

    fun statusBar(insets: WindowInsetsCompat): Int = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
}
