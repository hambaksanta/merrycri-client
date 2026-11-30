// data/room/SentLetterStore.kt
package com.hambaksanta.merrycri.data.room

import android.content.Context
import androidx.room.Room

/**
 * 보낸 편지 로컬 캐시의 진입점. 앱 전체 공통 서비스(MerryCriApp, B 담당)에 손대지 않으려고
 * 이 object가 자기 DB를 직접 들고 있는다(앱 전체에서 지연 생성, 하나만). 담당: C
 */
object SentLetterStore {
    @Volatile
    private var database: SentLetterDatabase? = null

    private fun db(context: Context): SentLetterDatabase =
        database ?: synchronized(this) {
            database ?: Room.databaseBuilder(
                context.applicationContext,
                SentLetterDatabase::class.java,
                "sent_letters.db",
            ).build().also { database = it }
        }

    /** 편지를 보내는 데 성공했을 때만 호출한다. 실패해도(로컬 저장 자체가 실패해도) 편지 전송 자체는 이미 끝난 뒤다. */
    suspend fun save(context: Context, recipientUid: String, content: String, ornamentType: String, font: String) {
        db(context).sentLetterDao().upsert(
            SentLetter(
                recipientUid = recipientUid,
                content = content,
                ornamentType = ornamentType,
                font = font,
                createdAt = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun find(context: Context, recipientUid: String): SentLetter? =
        db(context).sentLetterDao().find(recipientUid)
}
