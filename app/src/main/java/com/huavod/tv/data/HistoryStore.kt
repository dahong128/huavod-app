package com.huavod.tv.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class HistoryStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun save(
        id: String,
        title: String,
        poster: String?,
        sid: Int,
        nid: Int,
        epName: String
    ) {
        val current = list().filterNot { it.id == id }.toMutableList()
        current.add(
            0,
            HistoryItem(
                id = id,
                title = title,
                poster = poster,
                sid = sid,
                nid = nid,
                epName = epName,
                ts = System.currentTimeMillis()
            )
        )
        val trimmed = current.take(MAX_ITEMS)
        val arr = JSONArray()
        for (item in trimmed) {
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("poster", item.poster ?: "")
                    put("sid", item.sid)
                    put("nid", item.nid)
                    put("epName", item.epName)
                    put("ts", item.ts)
                }
            )
        }
        prefs.edit().putString(KEY_HISTORY, arr.toString()).apply()
    }

    fun list(): List<HistoryItem> {
        val raw = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val result = mutableListOf<HistoryItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").takeIf { it.isNotEmpty() } ?: continue
                result.add(
                    HistoryItem(
                        id = id,
                        title = obj.optString("title", ""),
                        poster = obj.optString("poster", "").takeIf { it.isNotEmpty() },
                        sid = obj.optInt("sid", 1),
                        nid = obj.optInt("nid", 1),
                        epName = obj.optString("epName", ""),
                        ts = obj.optLong("ts", 0L)
                    )
                )
            }
            result.sortedByDescending { it.ts }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun get(id: String): HistoryItem? = list().firstOrNull { it.id == id }

    fun savePos(id: String, sid: Int, nid: Int, posMs: Long) {
        if (posMs < 0L) return
        prefs.edit().putLong(posKey(id, sid, nid), posMs).apply()
    }

    fun getPos(id: String, sid: Int, nid: Int): Long = prefs.getLong(posKey(id, sid, nid), 0L)

    private fun posKey(id: String, sid: Int, nid: Int): String = "pos_${id}_${sid}_${nid}"

    companion object {
        private const val PREFS_NAME = "huavod_history"
        private const val KEY_HISTORY = "history_json"
        private const val MAX_ITEMS = 30
    }
}
