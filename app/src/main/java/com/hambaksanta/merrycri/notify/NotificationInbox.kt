// notify/NotificationInbox.kt
package com.hambaksanta.merrycri.notify

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * 앱 안 '알림함'. 담당: A
 * 푸시 알림(NotificationHelper)으로 보내는 알림을 기기에 같이 적어 두고, 트리 탭 왼쪽 위 [알림] 종에서 모아 본다.
 * - 알림 권한을 꺼 둬서 푸시가 안 떴어도 알림함에는 남는다
 * - 알림함을 열면 전부 '확인함'으로 바뀌고, 종의 숫자와 휴대폰 알림창·앱 아이콘 뱃지도 사라진다
 * - 최근 [MAX_ITEMS]개까지만 보관
 */
object NotificationInbox {
    /** 알림 종류. 알림함에서 앞에 붙는 그림 */
    enum class Kind(val emoji: String) {
        GIFT("🎁"), LETTER("💌"), GROW("🎄"), FRIEND("🤝"), SCORE("🏆"), DDAY("📅"), OTHER("🔔");

        companion object {
            fun of(name: String?): Kind = entries.firstOrNull { it.name == name } ?: OTHER
        }
    }

    data class Item(
        val id: Long,
        val kind: Kind,
        val title: String,
        val body: String,
        val time: Long,
        val read: Boolean,
    )

    private const val PREFS = "notification_inbox"
    private const val KEY_ITEMS = "items"
    private const val MAX_ITEMS = 50

    private val _unread = MutableStateFlow(-1)
    /** 아직 확인 안 한 알림 수 (처음 읽기 전에는 -1). 종 위 숫자에 쓴다 */
    val unread: StateFlow<Int> = _unread.asStateFlow()

    private val lock = Any()

    /** 새 알림 한 개를 맨 앞에 적는다 */
    fun add(context: Context, kind: Kind, title: CharSequence, body: CharSequence) {
        synchronized(lock) {
            val now = System.currentTimeMillis()
            val items = load(context).toMutableList()
            val id = maxOf(now, (items.firstOrNull()?.id ?: 0L) + 1)
            items.add(0, Item(id, kind, title.toString(), body.toString(), now, read = false))
            save(context, items.take(MAX_ITEMS))
        }
    }

    /** 최근 알림부터 */
    fun items(context: Context): List<Item> = synchronized(lock) { load(context) }

    /** 알림함을 열었을 때: 전부 확인함 + 휴대폰 알림창의 우리 앱 알림(앱 아이콘 뱃지)도 지운다 */
    fun markAllRead(context: Context) {
        synchronized(lock) {
            val items = load(context)
            if (items.any { !it.read }) save(context, items.map { it.copy(read = true) })
        }
        NotificationHelper.clearAll(context)
    }

    /** 트리를 삭제했을 때: 예전 트리의 알림은 모두 지운다 */
    fun clear(context: Context) {
        synchronized(lock) { save(context, emptyList()) }
        NotificationHelper.clearAll(context)
    }

    /** 앱이 켜질 때·화면에 돌아올 때 숫자를 다시 읽는다 (다른 곳에서 알림이 더해졌을 수 있음) */
    fun refresh(context: Context) {
        synchronized(lock) { _unread.value = load(context).count { !it.read } }
    }

    private fun load(context: Context): List<Item> {
        val raw = prefs(context).getString(KEY_ITEMS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            List(array.length()) { i ->
                val o = array.getJSONObject(i)
                Item(
                    id = o.optLong("id"),
                    kind = Kind.of(o.optString("kind")),
                    title = o.optString("title"),
                    body = o.optString("body"),
                    time = o.optLong("time"),
                    read = o.optBoolean("read"),
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun save(context: Context, items: List<Item>) {
        val array = JSONArray()
        items.forEach { item ->
            array.put(
                JSONObject()
                    .put("id", item.id)
                    .put("kind", item.kind.name)
                    .put("title", item.title)
                    .put("body", item.body)
                    .put("time", item.time)
                    .put("read", item.read),
            )
        }
        prefs(context).edit().putString(KEY_ITEMS, array.toString()).apply()
        _unread.value = items.count { !it.read }
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
