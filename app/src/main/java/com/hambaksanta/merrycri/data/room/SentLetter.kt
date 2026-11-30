// data/room/SentLetter.kt
package com.hambaksanta.merrycri.data.room

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 내가 친구에게 보낸 편지를 내 폰에만 남겨 두는 사본. 담당: C
 *
 * 서버(Firebase) 쪽 letters/{recipientUid}는 받는 사람만 읽을 수 있어서, 보낸 사람이 자기가 쓴 편지를
 * 다시 보려면 보낼 때 이렇게 로컬에 한 부 남겨 두는 수밖에 없다(이 기기에서, 재설치 전까지만 보인다).
 * 편지는 친구당 하루 한 통·장식 자리도 하나(ornaments/{owner}/{나}가 매번 덮어써짐)라서
 * recipientUid당 최신 한 통만 있으면 된다.
 */
@Entity(tableName = "sent_letters")
data class SentLetter(
    @PrimaryKey val recipientUid: String,
    val content: String,
    val ornamentType: String,
    val font: String,
    val createdAt: Long,
)
