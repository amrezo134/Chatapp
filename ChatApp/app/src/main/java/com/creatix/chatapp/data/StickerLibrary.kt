package com.creatix.chatapp.data

import com.creatix.chatapp.config.AppConfig
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.text.Normalizer
import java.util.concurrent.TimeUnit
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/** ملصق في المكتبة العامة. الكلمات (tags) عملها Groq مرة واحدة وقت النشر. */
data class LibrarySticker(
    val id: String,
    val url: String,
    val ownerUid: String,
    val caption: String,
    val tags: List<String>,
    val thumb: String = ""
)

/**
 * المكتبة العامة للملصقات. كل حاجة عن طريق الـ Worker (التطبيق مش بيقرا ولا بيكتب Firestore للمكتبة).
 * البحث بيتم هنا على الجهاز بالكلمات، ولو معملش نتيجة بنسأل الـ Worker عن كلمات قريبة مرة واحدة.
 */
object StickerLibrary {

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(75, TimeUnit.SECONDS)
        .build()

    private var cache: List<LibrarySticker>? = null
    private var cacheAt = 0L
    private const val CACHE_MS = 3 * 60 * 1000L

    /** بيتظبط من Application عشان نقدر نحفظ آخر قايمة على التليفون وتشتغل أوفلاين */
    @Volatile var appContext: android.content.Context? = null

    private fun listFile(): java.io.File? =
        appContext?.let { java.io.File(it.filesDir, "sticker_list.json") }

    /** آخر قايمة محفوظة على التليفون (بتتقرا لما مفيش نت) */
    private fun readSavedList(): String? = try {
        listFile()?.takeIf { it.exists() }?.readText()?.takeIf { it.isNotBlank() }
    } catch (e: Exception) { null }

    private fun saveList(raw: String) {
        try { listFile()?.writeText(raw) } catch (_: Exception) { }
    }

    private fun parse(raw: String): List<LibrarySticker> {
        val arr = JSONObject(raw).optJSONArray("items")
        val out = ArrayList<LibrarySticker>()
        if (arr != null) for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val tags = o.optJSONArray("tags")
            out.add(
                LibrarySticker(
                    id = o.optString("id"), url = o.optString("url"), ownerUid = o.optString("ownerUid"),
                    caption = o.optString("caption"), thumb = o.optString("thumb"),
                    tags = (0 until (tags?.length() ?: 0)).map { tags!!.getString(it) }
                )
            )
        }
        return out
    }

    private suspend fun token(): String =
        FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token
            ?: throw Exception(I18n.s(R.string.sign_in_first))

    private fun errorOf(raw: String, code: Int): Exception {
        val msg = try { JSONObject(raw).optString("error") } catch (_: Exception) { "" }
        return Exception(msg.ifBlank { I18n.s(R.string.something_went_wrong_try_again_3, code) })
    }

    private suspend fun call(req: Request.Builder): String = withContext(Dispatchers.IO) {
        http.newCall(req.addHeader("Authorization", "Bearer ${token()}").build()).execute().use { r ->
            val raw = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw errorOf(raw, r.code)
            raw
        }
    }

    /**
     * قايمة المكتبة العامة. لو مفيش نت بنرجّع آخر قايمة محفوظة على التليفون،
     * والصور نفسها في كاش الصور — فالمكتبة بتفتح أوفلاين بعد أول مرة.
     */
    suspend fun list(force: Boolean = false): List<LibrarySticker> {
        val c = cache
        if (!force && c != null && System.currentTimeMillis() - cacheAt < CACHE_MS) return c
        val raw = try {
            call(Request.Builder().url("${AppConfig.WORKER_BASE_URL}/sticker/list").get())
        } catch (e: Exception) {
            val saved = readSavedList() ?: throw e
            val offline = parse(saved)
            cache = offline
            cacheAt = System.currentTimeMillis()
            return offline
        }
        val out = parse(raw)
        saveList(raw)
        cache = out
        cacheAt = System.currentTimeMillis()
        return out
    }

    /** بينشر PNG في المكتبة. بيرمي Exception برسالة عربي واضحة لو الحد اليومي خلص أو الصورة مش مناسبة. */
    suspend fun publish(png: ByteArray): LibrarySticker {
        val raw = call(
            Request.Builder().url("${AppConfig.WORKER_BASE_URL}/sticker/publish")
                .post(png.toRequestBody("image/png".toMediaType()))
        )
        cache = null
        val o = JSONObject(raw)
        return LibrarySticker(
            id = o.optString("id"), url = o.optString("url"),
            ownerUid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty(),
            caption = o.optString("caption"), tags = emptyList()
        )
    }

    /** بينشر ملصق فيديو: لقطة PNG للبحث والعرض + ملف mp4. */
    suspend fun publishVideo(poster: ByteArray, mp4: ByteArray): LibrarySticker {
        val body = okhttp3.MultipartBody.Builder().setType(okhttp3.MultipartBody.FORM)
            .addFormDataPart("frame", "frame.png", poster.toRequestBody("image/png".toMediaType()))
            .addFormDataPart("video", "sticker.mp4", mp4.toRequestBody("video/mp4".toMediaType()))
            .build()
        val raw = call(Request.Builder().url("${AppConfig.WORKER_BASE_URL}/sticker/publish").post(body))
        cache = null
        val o = JSONObject(raw)
        return LibrarySticker(
            id = o.optString("id"), url = o.optString("url"),
            ownerUid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty(),
            caption = o.optString("caption"), tags = emptyList(), thumb = o.optString("thumb")
        )
    }

    private fun postJson(path: String, body: JSONObject) = Request.Builder()
        .url("${AppConfig.WORKER_BASE_URL}$path")
        .post(body.toString().toRequestBody("application/json".toMediaType()))

    suspend fun report(id: String) { call(postJson("/sticker/report", JSONObject().put("id", id))); cache = null }

    suspend fun delete(id: String) { call(postJson("/sticker/delete", JSONObject().put("id", id))); cache = null }

    private suspend fun expand(q: String): List<String> = try {
        val arr = JSONObject(call(postJson("/sticker/expand", JSONObject().put("q", q)))).optJSONArray("words")
        (0 until (arr?.length() ?: 0)).map { arr!!.getString(it) }
    } catch (_: Exception) { emptyList() }

    /** توحيد الكتابة: حروف صغيرة، من غير تشكيل، وأ/إ/آ = ا، ة = ه، ى = ي. */
    fun norm(s: String): String {
        val d = Normalizer.normalize(s.lowercase().trim(), Normalizer.Form.NFD)
            .filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
        return d.replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ة', 'ه').replace('ى', 'ي')
    }

    private fun score(item: LibrarySticker, words: List<String>): Int {
        val hay = (item.tags + item.caption).map { norm(it) }
        var n = 0
        for (w in words) {
            if (w.isBlank()) continue
            if (hay.any { it == w }) n += 3
            else if (hay.any { it.contains(w) || (it.length >= 3 && w.contains(it)) }) n += 1
        }
        return n
    }

    private fun rank(items: List<LibrarySticker>, words: List<String>): List<LibrarySticker> =
        items.map { it to score(it, words) }.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }

    /** بحث بالكلمات. لو مفيش نتيجة بنجرب كلمات قريبة من Groq (محدود بحد يومي على الـ Worker). */
    suspend fun search(items: List<LibrarySticker>, query: String): List<LibrarySticker> {
        val q = norm(query)
        if (q.isBlank()) return items
        val words = q.split(Regex("\\s+")).filter { it.isNotBlank() }
        val first = rank(items, words)
        if (first.isNotEmpty()) return first
        val extra = expand(query.trim()).map { norm(it) }
        return if (extra.isEmpty()) emptyList() else rank(items, words + extra)
    }
}
