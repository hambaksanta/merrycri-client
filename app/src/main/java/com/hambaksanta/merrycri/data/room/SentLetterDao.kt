// data/room/SentLetterDao.kt
package com.hambaksanta.merrycri.data.room

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/** 담당: C */
@Dao
interface SentLetterDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(letter: SentLetter)

    @Query("SELECT * FROM sent_letters WHERE recipientUid = :recipientUid LIMIT 1")
    suspend fun find(recipientUid: String): SentLetter?
}
