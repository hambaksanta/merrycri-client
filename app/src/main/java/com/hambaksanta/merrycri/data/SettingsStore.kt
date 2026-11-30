// data/SettingsStore.kt
package com.hambaksanta.merrycri.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

/** 기기별 설정: 데모 모드, BGM·효과음 켜기. 담당: B */
class SettingsStore(private val context: Context) {
    private val demoModeKey = booleanPreferencesKey("demo_mode")
    private val bgmKey = booleanPreferencesKey("bgm_on")
    private val bgmVolumeKey = floatPreferencesKey("bgm_volume")
    private val sfxKey = booleanPreferencesKey("sfx_on")
    private val sfxVolumeKey = floatPreferencesKey("sfx_volume") // [A] 설정 화면 효과음 크기
    private val nicknameKey = stringPreferencesKey("nickname")
    private val friendCodeKey = stringPreferencesKey("friend_code")

    /** 켜면 12/25 전에도 선물이 열린다 (채점·시연용). */
    val demoMode: Flow<Boolean> = context.dataStore.data.map { it[demoModeKey] ?: false }
    val bgmOn: Flow<Boolean> = context.dataStore.data.map { it[bgmKey] ?: true }
    /** 배경음악 크기(0~1). 기본값 1(최대) */
    val bgmVolume: Flow<Float> = context.dataStore.data.map { it[bgmVolumeKey] ?: 1f }
    val sfxOn: Flow<Boolean> = context.dataStore.data.map { it[sfxKey] ?: true }
    /** [A] 효과음 크기(0~1). 기본값 1(최대) */
    val sfxVolume: Flow<Float> = context.dataStore.data.map { it[sfxVolumeKey] ?: 1f }
    val nickname: Flow<String?> = context.dataStore.data.map { it[nicknameKey] }
    val friendCode: Flow<String?> = context.dataStore.data.map { it[friendCodeKey] }

    suspend fun setDemoMode(on: Boolean) = context.dataStore.edit { it[demoModeKey] = on }
    suspend fun setBgmOn(on: Boolean) = context.dataStore.edit { it[bgmKey] = on }
    suspend fun setBgmVolume(volume: Float) = context.dataStore.edit { it[bgmVolumeKey] = volume.coerceIn(0f, 1f) }
    suspend fun setSfxOn(on: Boolean) = context.dataStore.edit { it[sfxKey] = on }
    suspend fun setSfxVolume(volume: Float) = context.dataStore.edit { it[sfxVolumeKey] = volume.coerceIn(0f, 1f) }
    suspend fun setNickname(nickname: String) {
        context.dataStore.edit { it[nicknameKey] = nickname }
    }

    suspend fun saveUserProfile(nickname: String, friendCode: String) {
        context.dataStore.edit {
            it[nicknameKey] = nickname
            it[friendCodeKey] = friendCode
        }
    }

    /** [A] 트리 삭제 후: 기기에 남은 내 닉네임·친구 코드·받은 편지 기록을 지운다 (소리·데모 설정은 그대로) */
    suspend fun clearUserProfile(uid: String) {
        context.dataStore.edit {
            it.remove(nicknameKey)
            it.remove(friendCodeKey)
            it.remove(stringSetPreferencesKey("letter_arrivals_$uid"))
        }
    }

    /** 첫 목록을 기준으로 저장하고, 이후에 도착한 편지가 있는지 반환한다. */
    suspend fun recordLetterArrivals(uid: String, arrivals: Map<String, Long>): Boolean {
        val key = stringSetPreferencesKey("letter_arrivals_$uid")
        var hasNewLetter = false
        context.dataStore.edit { preferences ->
            val previous = preferences[key]
            val latestByWriter = previous.orEmpty().mapNotNull { entry ->
                val timestamp = entry.substringAfterLast(':').toLongOrNull()
                    ?: return@mapNotNull null
                entry.substringBeforeLast(':') to timestamp
            }.toMap().toMutableMap()
            arrivals.forEach { (writerUid, timestamp) ->
                if (timestamp > (latestByWriter[writerUid] ?: 0L)) {
                    latestByWriter[writerUid] = timestamp
                    hasNewLetter = previous != null
                }
            }
            preferences[key] = latestByWriter.map { (writerUid, timestamp) ->
                "$writerUid:$timestamp"
            }.toSet()
        }
        return hasNewLetter
    }
}
