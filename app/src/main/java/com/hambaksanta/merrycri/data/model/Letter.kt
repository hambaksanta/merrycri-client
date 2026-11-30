// data/model/Letter.kt
package com.hambaksanta.merrycri.data.model

/** letters/{recipientUid}/{letterId}에서 읽어 오는 편지. */
data class Letter(
    val id: String = "",
    /** 보낸 사람 uid. 닉네임은 바뀔 수 있어 표시할 땐 이 uid로 현재 닉네임을 다시 조회한다. 담당: C */
    val senderUid: String = "",
    val senderNickname: String = "",
    val content: String = "",
    val ornamentType: String = "",
    val createdAt: Long = 0L,
    val opened: Boolean = false,
    /** 쓴 사람이 고른 글씨체(younglong·dujun). 예전 편지는 빈 값 → 영롱체. 담당: A */
    val font: String = "",
    /** 쓴 사람이 고른 엽서(mint·sky·butter·coral·pink). 예전 편지는 빈 값 → 장식에 어울리는 엽서. 담당: A */
    val postcard: String = "",
)
