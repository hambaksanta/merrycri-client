// ui/intro/IntroHandoff.kt
package com.hambaksanta.merrycri.ui.intro

/**
 * 첫 화면 → 트리 탭으로 눈보라를 이어 주는 한 번짜리 표시. 담당: A
 * 첫 화면은 눈보라가 화면을 다 덮은 순간 바로 트리 탭으로 넘어가고(중간 화면 없음),
 * 트리 탭이 같은 눈보라로 시작해 내 트리를 불러오면 걷어 낸다.
 */
object IntroHandoff {
    /** 첫 화면과 트리 탭이 같은 진하기로 덮어야 이어 붙인 자리가 보이지 않는다 */
    const val WHITEOUT_MAX = 0.92f

    @Volatile
    private var stormPending = false

    fun handStorm() {
        stormPending = true
    }

    /** 트리 탭이 한 번만 가져간다 (탭을 오갈 때 다시 눈보라가 치지 않게) */
    fun takeStorm(): Boolean {
        val pending = stormPending
        stormPending = false
        return pending
    }
}
