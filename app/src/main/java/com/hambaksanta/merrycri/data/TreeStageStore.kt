// data/TreeStageStore.kt
package com.hambaksanta.merrycri.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first

private val Context.treeStageStore by preferencesDataStore(name = "tree_stage")

/**
 * 내 트리 단계를 기기에 기억한다. 담당: A
 * - seen: 성장 연출로 마지막에 보여준 단계. 이보다 단계가 오르면 첫 화면 성장 연출(편지를 맞고 커짐)을 다시 보여준다
 * - notified: "트리에 뭔가 변화가…" 알림을 마지막으로 보낸 단계. 같은 단계로 두 번 알리지 않는다
 * 둘 다 처음(값 없음)에는 지금 단계를 기준으로 저장만 하고, 연출·알림은 하지 않는다.
 */
class TreeStageStore(context: Context) {
    private val store = context.applicationContext.treeStageStore

    suspend fun seenStage(uid: String): Int? = store.data.first()[seenKey(uid)]

    suspend fun setSeenStage(uid: String, stage: Int) {
        store.edit { it[seenKey(uid)] = stage }
    }

    /** [stage]가 지난번 알린 단계보다 높으면 기록하고 true(알림을 보낼 때). 처음이면 기록만 하고 false. */
    suspend fun markNotified(uid: String, stage: Int): Boolean {
        var grew = false
        store.edit { prefs ->
            val key = notifiedKey(uid)
            val previous = prefs[key]
            grew = previous != null && stage > previous
            if (previous == null || stage != previous) prefs[key] = stage
        }
        return grew
    }

    /** 트리를 삭제했을 때: 새 트리는 처음부터 다시 기억한다 */
    suspend fun clear(uid: String) {
        store.edit {
            it.remove(seenKey(uid))
            it.remove(notifiedKey(uid))
        }
    }

    private fun seenKey(uid: String) = intPreferencesKey("seen_$uid")
    private fun notifiedKey(uid: String) = intPreferencesKey("notified_$uid")
}
