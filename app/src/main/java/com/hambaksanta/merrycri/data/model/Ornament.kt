// data/model/Ornament.kt
package com.hambaksanta.merrycri.data.model

/**
 * 트리 장식.
 * - ornaments/{ownerUid}/{writerUid}: 친구당 하나 (그 친구가 마지막으로 쓴 편지). 하루 한 통 제한·게임 자격에 쓴다
 * - ornamentLog/{ownerUid}/{letterId}: [A] 편지 한 통마다 하나. 트리 단계·단계별 앨범은 이걸로 센다 → [letterId]가 있음
 */
data class Ornament(
    val writerUid: String,
    val type: String,
    val slot: Int,
    val createdAt: Long,
    val letterId: String? = null,
)
