package com.creatix.chatapp.repository

import android.content.Context
import android.util.Log
import com.creatix.chatapp.data.AiChatMessage
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.creatix.chatapp.config.AppConfig
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.QuerySnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/**
 * مساعد ذكي: الأساسي عن طريق الـ Cloudflare Worker (Groq بس، مجاني
 * ومفيش API key جوه التطبيق)، وبوت محلي بالكلمات المفتاحية كاحتياطي لو الـ AI
 * مش متاح لأي سبب (مفيش نت، الخدمة مش متفعلة في الكونسول... إلخ).
 *
 * بيانات البوت الاحتياطي (كلمات مفتاحية -> رد) متخزنة في مشروع Firebase منفصل
 * تمامًا عن باقي التطبيق — اسمه train-38762 — عشان يبقى مخصص لبيانات البوت بس.
 * التطبيق بيسحبها مرة، بيكاشها 5 دقايق، وبيطابقها محليًا مع رسالة المستخدم.
 *
 * لازم تنادي AiChatRepository.init(context) مرة واحدة الأول (مثلاً في
 * onCreate بتاع MainActivity) قبل ما تستخدم شاشة البوت، عشان يوصل قاعدة
 * train-38762. لو نسيت تناديها، الاحتياطي هيرجع رسالة "مش جاهز لسه" بدل ما يكرش.
 */
/** رد المساعد + اسم المزود اللي رد فعلاً (للعرض والمقارنة). */
data class AiReply(val text: String, val provider: String, val usage: AiUsage? = null)

/** استخدام Groq الحقيقي من هيدرز الرد: الحد اليومي للطلبات والمتبقي (المفتاح كله، لكل مستخدمي التطبيق). */
data class AiUsage(
    val limit: Int,
    val remaining: Int,
    /** مدة لحد ما الحد يرجع زي ما Groq بيبعتها، مثال: "2m59.56s" */
    val reset: String = "",
    val savedAt: Long = System.currentTimeMillis()
)

object AiChatRepository {

    private data class KnowledgeEntry(val keywords: List<String>, val reply: String)

    // إعدادات مشروع train-38762 (نفس القيم اللي في admin-training.html، بس نسخة أندرويد)
    private const val TRAIN_APP_NAME = "trainKnowledge"
    private val trainOptions = FirebaseOptions.Builder()
        .setApiKey("AIzaSyD121a9FE6wOJQL135I7Sgg5gVLuAmlx10")
        .setApplicationId("1:284700909620:web:61e0e92394a05341bdaa61")
        .setProjectId("train-38762")
        .setStorageBucket("train-38762.firebasestorage.app")
        .setGcmSenderId("284700909620")
        .build()

    private var trainDb: FirebaseFirestore? = null

    // قاعدة احتياطية اختيارية لو train-38762 قربت تمتلئ يومًا ما (اختياري، مش مفعّلة لسه)
    private var overflowDb: FirebaseFirestore? = null

    /**
     * ينادَى مرة واحدة بس (مثلاً MainActivity.onCreate) قبل استخدام شاشة البوت.
     * آمن تنادها أكتر من مرة، مش هتعمل مشكلة.
     */
    fun init(context: Context) {
        if (trainDb != null) return
        try {
            val existing = FirebaseApp.getApps(context).firstOrNull { it.name == TRAIN_APP_NAME }
            val app = existing ?: FirebaseApp.initializeApp(context, trainOptions, TRAIN_APP_NAME)
            trainDb = FirebaseFirestore.getInstance(app)
        } catch (e: Exception) {
            trainDb = null
        }
    }

    /**
     * لو عايز تفعّل قاعدة احتياطية تانية غير train-38762 (لو دي قربت تمتلئ يومًا ما).
     * بتاخد نفس فكرة init() بس لمشروع تالت منفصل.
     */
    fun enableOverflowDatabase(options: FirebaseOptions, context: Context) {
        try {
            val overflowApp = FirebaseApp.initializeApp(context, options, "overflow")
            overflowDb = FirebaseFirestore.getInstance(overflowApp)
        } catch (e: Exception) {
            overflowDb = null
        }
    }

    private var cache: List<KnowledgeEntry>? = null
    private var lastFetchAt: Long = 0L

    // مدة صلاحية الكاش — بعدها التطبيق يجيب نسخة جديدة من Firestore تلقائي
    private const val CACHE_TTL_MS = 5 * 60 * 1000L // 5 دقايق

    private val GENERIC_FALLBACK: String get() =
        I18n.s(R.string.i_didnt_get_can_explain_bit_more)
    private val NOT_READY_FALLBACK: String get() =
        I18n.s(R.string.bot_still_getting_ready_try_again_in)

    /** لسه متاحة لو عايز تجبر تحديث فوري (مثلاً بعد إضافة سؤال وانت في وضع الاختبار). */
    fun invalidateCache() {
        cache = null
        lastFetchAt = 0L
    }

    private suspend fun loadKnowledge(): List<KnowledgeEntry>? {
        val isFresh = cache != null && (System.currentTimeMillis() - lastFetchAt) < CACHE_TTL_MS
        if (isFresh) return cache!!

        val db = trainDb ?: return null // init() لسه مانوديتش

        return withContext(Dispatchers.IO) {
            val entries = mutableListOf<KnowledgeEntry>()

            val primarySnapshot = db.collection("botKnowledge").get().await()
            entries += parseEntries(primarySnapshot)

            overflowDb?.let { odb ->
                try {
                    val overflowSnapshot = odb.collection("botKnowledge").get().await()
                    entries += parseEntries(overflowSnapshot)
                } catch (_: Exception) {
                    // لو الاحتياطية مش متاحة دلوقتي، نكمل بس بالأساسية
                }
            }

            cache = entries
            lastFetchAt = System.currentTimeMillis()
            entries
        }
    }

    private fun parseEntries(snapshot: QuerySnapshot): List<KnowledgeEntry> {
        return snapshot.documents.mapNotNull { doc ->
            val patterns = doc.getString("patterns") ?: return@mapNotNull null
            val reply = doc.getString("reply") ?: return@mapNotNull null
            val keywords = patterns.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            if (keywords.isEmpty() || reply.isBlank()) null else KnowledgeEntry(keywords, reply)
        }
    }

    // تبسيط للعربي: توحيد الألف والهمزات والتاء المربوطة وإزالة التشكيل، عشان المطابقة تبقى مرنة
    private fun normalizeArabic(text: String): String {
        return text
            .replace(Regex("[إأآا]"), "ا")
            .replace('ة', 'ه')
            .replace('ى', 'ي')
            .replace(Regex("[ًٌٍَُِّْ]"), "")
            .lowercase()
            .trim()
    }

    // ---------------- الذكاء الاصطناعي عن طريق الـ Cloudflare Worker بتاعك ----------------
    // الـ Worker بيستخدم Groq (مجاني من غير كارت).
    // الـ keys كلها على السيرفر، مفيش أي key جوه التطبيق.

    private const val HISTORY_LIMIT = 20
    // المساعد بيرد بلغة التطبيق اللي المستخدم اختارها (عربي/إنجليزي)
    private val SYSTEM_PROMPT: String
        get() = if (I18n.current() == I18n.EN)
            "You are a friendly assistant inside a chat app called RASL. " +
                "Reply in English, briefly, helpfully and in a friendly tone."
        else
            "أنت مساعد ذكي ودود جوه تطبيق دردشة اسمه RASL. " +
                "رد بالمصري بشكل مختصر ومفيد وودود."
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private val aiHttp = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(75, TimeUnit.SECONDS)
        .build()

    private suspend fun askAi(history: List<AiChatMessage>, providerHint: String?, systemExtra: String? = null): AiReply {
        // آخر 20 رسالة حقيقية (من غير رسائل الخطأ)، وأول رسالة لازم تكون من المستخدم
        val mapped = history
            .filter { it.text.isNotBlank() && !it.isError }
            .map { (if (it.isFromUser) "user" else "model") to it.text }
        val firstUserIdx = mapped.indexOfFirst { it.first == "user" }
        // لو في صورة في آخر رسالة: سياق أقصر (الصورة بـ 2048 توكن والحد 8000 توكن/دقيقة)
        val image = history.lastOrNull()?.takeIf { it.isFromUser }?.imageBase64
        val limit = if (image != null) 6 else HISTORY_LIMIT
        val msgs = if (firstUserIdx >= 0) mapped.drop(firstUserIdx).takeLast(limit) else emptyList()
        if (msgs.isEmpty()) throw Exception("no messages")
        val system = if (systemExtra.isNullOrBlank()) SYSTEM_PROMPT else SYSTEM_PROMPT + "\n" + systemExtra
        return callWorker(msgs, system, providerHint, image)
    }

    /** تحويل مقطع صوتي لنص (Groq Whisper عن طريق الـ Worker، مجاني). بيرجع النص أو يرمي خطأ. */
    suspend fun transcribe(file: java.io.File, mimeType: String = "audio/mp4"): String {
        val idToken = FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token ?: ""
        val request = Request.Builder()
            .url("${AppConfig.WORKER_BASE_URL}/ai/transcribe")
            .addHeader("Authorization", "Bearer $idToken")
            .addHeader("X-File-Name", file.name)
            .addHeader("X-File-Type", mimeType)
            .post(file.readBytes().toRequestBody(mimeType.toMediaType()))
            .build()
        return withContext(Dispatchers.IO) {
            aiHttp.newCall(request).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw Exception("Transcribe HTTP ${resp.code}: ${raw.take(200)}")
                JSONObject(raw).optString("text").trim()
            }
        }
    }

    private suspend fun callWorker(
        msgs: List<Pair<String, String>>,
        system: String,
        providerHint: String?,
        imageBase64: String? = null
    ): AiReply {
        val contents = JSONArray()
        msgs.forEachIndexed { i, (role, text) ->
            val parts = JSONArray().put(JSONObject().put("text", text))
            if (imageBase64 != null && i == msgs.lastIndex && role == "user") {
                parts.put(JSONObject().put("inlineData",
                    JSONObject().put("mimeType", "image/jpeg").put("data", imageBase64)))
            }
            contents.put(JSONObject().put("role", role).put("parts", parts))
        }
        val body = JSONObject()
            .put("contents", contents)
            .apply { if (providerHint != null) put("provider", providerHint) }
            .put(
                "systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system)))
            )
            .toString()

        val idToken = FirebaseAuth.getInstance().currentUser
            ?.getIdToken(false)?.await()?.token ?: ""
        val request = Request.Builder()
            .url("${AppConfig.WORKER_BASE_URL}/gemini/chat")
            .addHeader("Authorization", "Bearer $idToken")
            .post(body.toRequestBody(JSON_MEDIA))
            .build()

        return withContext(Dispatchers.IO) {
            aiHttp.newCall(request).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw Exception("Worker HTTP ${resp.code}: ${raw.take(300)}")
                val json = JSONObject(raw)
                val reply = json.optString("reply").trim()
                if (reply.isBlank()) throw Exception("Empty AI reply: ${raw.take(200)}")
                val u = json.optJSONObject("usage")
                val usage = if (u != null && u.optInt("limit") > 0) AiUsage(u.optInt("limit"), u.optInt("remaining"), u.optString("reset")) else null
                AiReply(reply, json.optString("provider", "worker"), usage)
            }
        }
    }

    /** ترجمة رسالة: لو عربي -> إنجليزي، غير كده -> عربي. بيستخدم الـ AI المجاني على الـ Worker. */
    suspend fun translate(text: String): String {
        val isArabic = text.any { it in '\u0600'..'\u06FF' }
        val target = if (isArabic) "English" else "Egyptian-friendly Arabic"
        val r = callWorker(
            listOf("user" to "Translate the following message to $target. Reply with the translation only.\n\n${text.take(2000)}"),
            "You are a precise translator. Output only the translation.",
            null
        )
        return r.text.trim()
    }

    /** عنوان قصير للمحادثة بيتولد بالـ AI نفسه من أول سؤال وأول رد. null لو فشل (بنكمل بعنوان مؤقت). */
    suspend fun generateTitle(userText: String, aiText: String): String? {
        return try {
            val prompt = "اكتب عنوان قصير جدًا (من 2 لـ 5 كلمات) بيلخص موضوع المحادثة دي، بنفس لغة المستخدم، " +
                "من غير علامات تنصيص ومن غير نقطة في الآخر، وارجع العنوان بس.\n\n" +
                "المستخدم: ${userText.take(400)}\nالمساعد: ${aiText.take(400)}"
            val r = callWorker(
                listOf("user" to prompt),
                "You write very short chat titles. Reply with the title only.",
                null
            )
            r.text.lineSequence().firstOrNull { it.isNotBlank() }
                ?.trim()?.trim('"', '\'', '«', '»', '*', '#', '.', ' ')
                ?.take(40)?.takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            Log.w("AiChat", "title generation failed: ${e.message}")
            null
        }
    }

    /**
     * نفس توقيع الدالة القديمة بالظبط عشان AiChatViewModel يفضل شغال من غير أي تعديل.
     * history: كل الرسائل لحد دلوقتي — Gemini بياخدها كلها كسياق محادثة.
     */
    suspend fun sendMessage(
        history: List<AiChatMessage>,
        providerHint: String? = null,
        systemExtra: String? = null
    ): Result<AiReply> =
        withContext(Dispatchers.IO) {
            val lastUserMsg = history.lastOrNull { it.isFromUser }?.text.orEmpty()
            if (lastUserMsg.isBlank() && history.lastOrNull()?.imageBase64 == null) {
                return@withContext Result.success(AiReply(GENERIC_FALLBACK, "keyword-bot"))
            }
            try {
                Result.success(askAi(history, providerHint, systemExtra))
            } catch (e: Exception) {
                Log.e("AiChat", "AI failed (${e.javaClass.simpleName}): ${e.message}", e)
 // أي مشكلة البوت المحلي بالكلمات المفتاحية
 val fallback = localBotReply(lastUserMsg)
 // سبب الفشل بيتسجل في Log بس (مبقاش بيظهر في الرد)
 fallback.map { AiReply(it, "keyword-bot") }
            }
        }

    /** البوت المحلي القديم (كلمات مفتاحية من train-38762) — احتياطي لو Gemini مش متاح. */
    private suspend fun localBotReply(lastUserMsg: String): Result<String> {
        return try {

            val knowledge = loadKnowledge()
                ?: return Result.success(NOT_READY_FALLBACK)

            val normMsg = normalizeArabic(lastUserMsg)

            var best: KnowledgeEntry? = null
            var bestScore = 0.0

            knowledge.forEach { entry ->
                var score = 0.0
                entry.keywords.forEach { rawKeyword ->
                    val k = normalizeArabic(rawKeyword)
                    if (k.isEmpty()) return@forEach
                    // كلمات أطول (5 حروف فأكتر) = أكثر تحديدًا = وزن أعلى، زي نظام الموقع بالظبط
                    val weight = if (k.length >= 5) 2.0 else 1.0
                    if (normMsg.contains(k)) score += weight
                }
                if (score > bestScore) {
                    bestScore = score
                    best = entry
                }
            }

            val reply = if (best != null && bestScore >= 1.0) best!!.reply else GENERIC_FALLBACK
            Result.success(reply)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
