package com.creatix.chatapp.call

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** سجل المكالمات على الجهاز ده بس (SharedPreferences). آخر 100 مكالمة. */
object CallLog {
    data class Entry(
        val peerName: String,
        val video: Boolean,
        val incoming: Boolean,
        val outcome: String,
        val at: Long,
        val durationSec: Long,
        val peerUid: String = ""
    )

    private fun p(c: Context) = c.applicationContext.getSharedPreferences("call_log", Context.MODE_PRIVATE)

    fun add(c: Context, e: Entry) {
        val arr = JSONArray(p(c).getString("log", "[]"))
        val out = JSONArray()
        out.put(
            JSONObject().put("n", e.peerName).put("v", e.video).put("i", e.incoming)
                .put("o", e.outcome).put("t", e.at).put("d", e.durationSec).put("u", e.peerUid)
        )
        for (i in 0 until minOf(arr.length(), 99)) out.put(arr.get(i))
        p(c).edit().putString("log", out.toString()).apply()
    }

    fun all(c: Context): List<Entry> {
        val arr = JSONArray(p(c).getString("log", "[]"))
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Entry(
                o.optString("n"), o.optBoolean("v"), o.optBoolean("i"), o.optString("o"),
                o.optLong("t"), o.optLong("d"), o.optString("u")
            )
        }
    }

    fun clear(c: Context) { p(c).edit().remove("log").apply() }
}
