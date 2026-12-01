// data/room/SentLetterDatabase.kt
package com.hambaksanta.merrycri.data.room

import androidx.room.Database
import androidx.room.RoomDatabase

/** 담당: C */
@Database(entities = [SentLetter::class], version = 1, exportSchema = false)
abstract class SentLetterDatabase : RoomDatabase() {
    abstract fun sentLetterDao(): SentLetterDao
}
