package com.creatix.chatapp.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** ملصق جاهز: صورة شفافة، أو فيديو قصير بصوت (ملصق صوتي). */
data class Sticker(
    val id: String,
    val url: String,
    val isVideo: Boolean = false,
    val hasSound: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

/**
 * ملصقات المستخدم محفوظة على التليفون بس، في SharedPreferences بصيغة JSON.
 *
 * مقصود إنها مش في Room ولا في Firestore:
 * - مفيش أي migration على قاعدة رسايل الشات (قاعدة ai_chat.db والكاش ليهم قواعد صارمة).
 * - مفيش قواعد Firestore جديدة، فالميزة تشتغل من غير ما ننشر rules.
 * - الملف نفسه (الصورة/الفيديو) مرفوع على R2، فالرسالة بتوصل للطرف التاني عادي.
 */
object StickerStore {

    private const val PREFS = "stickers"
    private const val KEY = "items"
    private const val MAX = 150

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context): List<Sticker> = try {
        val raw = prefs(context).getString(KEY, null) ?: ""
        if (raw.isBlank()) emptyList() else {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val url = o.optString("url")
                if (url.isBlank()) null else Sticker(
                    id = o.optString("id"),
                    url = url,
                    isVideo = o.optBoolean("isVideo"),
                    hasSound = o.optBoolean("hasSound"),
                    createdAt = o.optLong("createdAt")
                )
            }
        }
    } catch (e: Exception) {
        emptyList()
    }

    fun add(context: Context, sticker: Sticker) {
        val list = (listOf(sticker) + load(context)).distinctBy { it.url }.take(MAX)
        save(context, list)
    }

    fun remove(context: Context, id: String) {
        save(context, load(context).filterNot { it.id == id })
    }

    private fun save(context: Context, list: List<Sticker>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(
                JSONObject()
                    .put("id", it.id)
                    .put("url", it.url)
                    .put("isVideo", it.isVideo)
                    .put("hasSound", it.hasSound)
                    .put("createdAt", it.createdAt)
            )
        }
        prefs(context).edit().putString(KEY, arr.toString()).apply()
    }
}
