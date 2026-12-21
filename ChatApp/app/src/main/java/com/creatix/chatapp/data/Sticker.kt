package com.creatix.chatapp.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/** ملصق جاهز: صورة شفافة، أو فيديو قصير بصوت (ملصق صوتي). */
data class Sticker(
    val id: String,
    val url: String,
    /** ملف على التليفون (للملصقات الخاصة). الرفع بيحصل أول مرة بس تبعته في شات. */
    val localPath: String = "",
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
                val localPath = o.optString("localPath")
                if (url.isBlank() && localPath.isBlank()) null else Sticker(
                    id = o.optString("id"),
                    url = url,
                    localPath = localPath,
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
        val list = (listOf(sticker) + load(context)).distinctBy { it.id }.take(MAX)
        save(context, list)
    }

    fun remove(context: Context, id: String) {
        load(context).firstOrNull { it.id == id }?.let {
            if (it.localPath.isNotBlank()) try { java.io.File(it.localPath).delete() } catch (_: Exception) { }
        }
        save(context, load(context).filterNot { it.id == id })
    }

    /** بيحفظ ملصق خاص على التليفون بس (من غير أي رفع). */
    fun addPrivate(context: Context, bytes: ByteArray, isVideo: Boolean, hasSound: Boolean): Sticker {
        val id = System.currentTimeMillis().toString()
        val dir = java.io.File(context.applicationContext.filesDir, "stickers").apply { mkdirs() }
        val f = java.io.File(dir, "$id.${if (isVideo) "mp4" else "png"}")
        f.writeBytes(bytes)
        val st = Sticker(id = id, url = "", localPath = f.absolutePath, isVideo = isVideo, hasSound = hasSound)
        add(context, st)
        return st
    }

    /**
     * لينك الملصق للإرسال. الملصق الخاص بيترفع أول مرة بس تبعته، وبعدها اللينك بيتحفظ فمش بيترفع تاني.
     * [upload] بترفع (بايتس، اسم، نوع) وترجع اللينك.
     */
    suspend fun ensureUrl(
        context: Context,
        sticker: Sticker,
        upload: suspend (ByteArray, String, String) -> String
    ): String {
        if (sticker.url.isNotBlank()) return sticker.url
        val f = java.io.File(sticker.localPath)
        val bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            if (f.exists()) f.readBytes() else null
        } ?: throw Exception(I18n.s(R.string.sticker_file_was_deleted_phone))
        val ext = if (sticker.isVideo) "mp4" else "png"
        val url = upload(bytes, "sticker_${sticker.id}.$ext", if (sticker.isVideo) "video/mp4" else "image/png")
        val updated = sticker.copy(url = url)
        save(context, load(context).map { if (it.id == sticker.id) updated else it })
        return url
    }

    private fun save(context: Context, list: List<Sticker>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(
                JSONObject()
                    .put("id", it.id)
                    .put("url", it.url)
                    .put("localPath", it.localPath)
                    .put("isVideo", it.isVideo)
                    .put("hasSound", it.hasSound)
                    .put("createdAt", it.createdAt)
            )
        }
        prefs(context).edit().putString(KEY, arr.toString()).apply()
    }
}
