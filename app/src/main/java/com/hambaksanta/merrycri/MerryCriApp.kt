// MerryCriApp.kt
package com.hambaksanta.merrycri

import android.app.Application
import androidx.room.Room
import com.hambaksanta.merrycri.core.audio.AudioManager
import com.hambaksanta.merrycri.core.audio.MerryAudioManager
import com.hambaksanta.merrycri.data.FirebaseRepository
import com.hambaksanta.merrycri.data.SettingsStore
import com.hambaksanta.merrycri.data.room.GameRecordDatabase
import com.hambaksanta.merrycri.data.room.GameRecordRepository
import com.hambaksanta.merrycri.notify.NotificationHelper
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 앱 전체에서 하나씩만 쓰는 공통 서비스. 담당: B */
class MerryCriApp : Application() {
    lateinit var repository: FirebaseRepository
        private set
    lateinit var audio: AudioManager
        private set
    lateinit var settings: SettingsStore
        private set
    val gameRecords: GameRecordRepository by lazy {
        val database = Room.databaseBuilder(this, GameRecordDatabase::class.java, "game_records.db")
            .build()
        GameRecordRepository(database.gameRecordDao())
    }

    override fun onCreate() {
        super.onCreate()
        repository = FirebaseRepository(this)
        audio = MerryAudioManager(this)
        settings = SettingsStore(this)
        NotificationHelper.createChannel(this)
        repository.signIn { }
        applySavedAudioSettings()
    }

    /** [A] 설정 화면에서 저장한 소리 설정(배경음악·효과음 켜기/크기)을 앱을 켤 때 바로 적용한다 */
    private fun applySavedAudioSettings() {
        MainScope().launch {
            audio.setBgmVolume(settings.bgmVolume.first())
            // 켜기는 화면이 뜰 때(MainActivity.onStart → resume) 시작하므로, 여기서는 꺼 둔 경우만 반영한다
            // (알림 작업 때문에 앱이 뒤에서 켜졌을 때 음악이 혼자 나오지 않게)
            if (!settings.bgmOn.first()) audio.setBgmEnabled(false)
            audio.setSfxVolume(settings.sfxVolume.first())
            audio.setSfxEnabled(settings.sfxOn.first())
        }
    }
}
