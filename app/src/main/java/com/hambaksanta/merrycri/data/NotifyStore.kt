// data/NotifyStore.kt
package com.hambaksanta.merrycri.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore

private val Context.notifyStore by preferencesDataStore(name = "notify_state")

/**
 * 알림을 한 번만 보내기 위해 '이미 본 것'을 기기에 기억한다. 담당: A
 * - 친구: 이미 아는 친구 uid 목록. 새 uid가 생기면 새 친구
 * - 순위: 내 트리에서 친구별 최고점. 기존보다 오르면 새 기록
 * 둘 다 처음(값 없음)에는 지금 상태를 저장만 하고 알리지 않는다.
 */
class NotifyStore(context: Context) {
    private val store = context.applicationContext.notifyStore

    /** 처음 보는 친구 uid만 돌려주고, 전체를 '아는 친구'로 저장한다. 처음이면 빈 목록 */
    suspend fun takeNewFriends(uid: String, friendUids: Set<String>): Set<String> {
        var fresh = emptySet<String>()
        store.edit { prefs ->
            val key = stringSetPreferencesKey("friends_$uid")
            val known = prefs[key]
            fresh = if (known == null) emptySet() else friendUids - known
            prefs[key] = known.orEmpty() + friendUids
        }
        return fresh
    }

    /** 최고점이 오른 사람(writerUid → 점수)만 돌려주고 저장한다. 처음이면 빈 목록 */
    suspend fun takeRaisedScores(uid: String, bests: Map<String, Int>): Map<String, Int> {
        var raised = emptyMap<String, Int>()
        store.edit { prefs ->
            val key = stringSetPreferencesKey("scores_$uid")
            val previous = prefs[key]
            val known = previous.orEmpty().mapNotNull { entry ->
                val score = entry.substringAfterLast(':').toIntOrNull() ?: return@mapNotNull null
                entry.substringBeforeLast(':') to score
            }.toMap()
            raised = if (previous == null) emptyMap() else bests.filter { (writer, best) -> best > (known[writer] ?: 0) }
            prefs[key] = (known + bests).map { (writer, best) -> "$writer:$best" }.toSet()
        }
        return raised
    }
}
