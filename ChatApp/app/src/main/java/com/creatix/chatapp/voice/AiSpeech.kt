package com.creatix.chatapp.voice

import android.content.Context
import android.media.MediaPlayer
import android.util.Log
import com.creatix.chatapp.config.AppConfig
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * قراءة ردود المساعد بصوت (Groq TTS عن طريق الـ Worker).
 *
 * - الرد بيتقسم لأجزاء أقل من 200 حرف (حد Groq) وبيتقرأ ورا بعضه.
 * - كل جزء بيتخزن على التليفون بمفتاح من نصه، فلو نفس الرد اتقرا تاني مش بيتحسب تاني.
 * - أي جزء فشل بيوقف القراءة ويرجع رسالة عربي واضحة.
 */
object AiSpeech {

    private const val TAG = "AiSpeech"
    const val MAX_CHUNK = 190

    private val JSON = "application/json; charset=utf-8".toMediaType()
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    /** حالة القراءة: أنهي رسالة، بتحمّل ولا بتشتغل، ورسالة الخطأ لو فيه */
    data class State(
        val messageId: String = "",
        val loading: Boolean = false,
        val playing: Boolean = false,
        val error: String = ""
    )

    class LimitError(message: String) : Exception(message)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private var player: MediaPlayer? = null

    /** زرار السماعة: بيشغّل القراءة، ولو نفس الرسالة شغالة بيوقفها */
    fun toggle(context: Context, messageId: String, text: String) {
        val st = _state.value
        if (st.messageId == messageId && (st.loading || st.playing)) {
            stop()
            return
        }
        stop()
        _state.value = State(messageId = messageId, loading = true)
        val app = context.applicationContext
        job = scope.launch {
            val err = speakInternal(app, messageId, text)
            _state.value = if (err != null) State(messageId = messageId, error = err) else State()
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        releasePlayer()
        _state.value = State()
    }

    /** للمكالمة الصوتية: بتستنى لحد ما الصوت يخلص، وبترجع رسالة الخطأ بالعربي أو null */
    suspend fun speakAwait(context: Context, text: String): String? {
        val app = context.applicationContext
        _state.value = State(messageId = "call", loading = true)
        val err = speakInternal(app, "call", text)
        _state.value = State()
        return err
    }

    private fun releasePlayer() {
        try { player?.stop() } catch (_: Exception) {}
        try { player?.release() } catch (_: Exception) {}
        player = null
    }

    private suspend fun speakInternal(context: Context, messageId: String, text: String): String? {
        // سقف بسيط: أطول رد بنقراه أول ١٢٠٠ حرف بس، عشان الرد الطويل مياكلش الحد اليومي كله
        val parts = chunks(text.take(1200))
        if (parts.isEmpty()) return null
        val files = ArrayList<File>()
        for (part in parts) {
            val f = cacheFile(context, part)
            if (!f.exists() || f.length() < 1000L) {
                try {
                    fetchChunk(part, f)
                } catch (e: LimitError) {
                    return e.message
                } catch (e: Exception) {
                    Log.w(TAG, "tts fetch failed: ${e.message}")
                    return "مش قادر أشغّل الصوت دلوقتي، جرّب تاني"
                }
            }
            files.add(f)
        }
        _state.value = State(messageId = messageId, playing = true)
        for (f in files) {
            if (!playFile(f)) break
        }
        return null
    }

    private suspend fun playFile(f: File): Boolean = suspendCancellableCoroutine { cont ->
        val mp = MediaPlayer()
        player = mp
        try {
            mp.setDataSource(f.absolutePath)
            mp.setOnCompletionListener { p ->
                try { p.release() } catch (_: Exception) {}
                if (player === p) player = null
                if (cont.isActive) cont.resume(true)
            }
            mp.setOnErrorListener { p, _, _ ->
                try { p.release() } catch (_: Exception) {}
                if (player === p) player = null
                if (cont.isActive) cont.resume(false)
                true
            }
            mp.prepare()
            mp.start()
            cont.invokeOnCancellation {
                try { mp.stop() } catch (_: Exception) {}
                try { mp.release() } catch (_: Exception) {}
            }
        } catch (e: Exception) {
            Log.w(TAG, "play failed: ${e.message}")
            try { mp.release() } catch (_: Exception) {}
            if (cont.isActive) cont.resume(false)
        }
    }

    private suspend fun fetchChunk(text: String, dest: File) = withContext(Dispatchers.IO) {
        val idToken = FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token ?: ""
        val body = JSONObject().put("text", text).toString()
        val request = Request.Builder()
            .url("${AppConfig.WORKER_BASE_URL}/ai/tts")
            .addHeader("Authorization", "Bearer $idToken")
            .post(body.toRequestBody(JSON))
            .build()
        http.newCall(request).execute().use { resp ->
            if (resp.code == 429) {
                val raw = resp.body?.string().orEmpty()
                val why = try { JSONObject(raw).optString("error") } catch (e: Exception) { "" }
                throw LimitError(
                    if (why == "rate_minute") "استنى دقيقة وجرّب تاني، الصوت بيتبعت على أجزاء"
                    else "الحد اليومي للصوت خلص. استنى شوية وجرّب تاني"
                )
            }
            if (!resp.isSuccessful) {
                val raw = resp.body?.string().orEmpty()
                val why = try { JSONObject(raw).optString("error") } catch (e: Exception) { "" }
                if (why == "tts not configured") throw LimitError("الصوت مش متظبط على السيرفر دلوقتي")
                throw Exception("TTS HTTP ${resp.code}: ${raw.take(150)}")
            }
            val bytes = resp.body?.bytes() ?: throw Exception("empty body")
            if (bytes.size < 1000) throw Exception("audio too short")
            dest.parentFile?.mkdirs()
            dest.writeBytes(bytes)
        }
    }

    /** مفتاح الكاش من نص الجزء نفسه: نفس الرد = نفس الملف = مش بيتحسب تاني */
    private fun cacheFile(context: Context, part: String): File {
        val dir = File(context.filesDir, "ai_tts")
        if (!dir.exists()) dir.mkdirs()
        val md = MessageDigest.getInstance("SHA-1")
        val hash = md.digest(part.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
        return File(dir, "$hash.wav")
    }

    /** تقسيم الرد لأجزاء تحت حد Groq (200 حرف) على حدود الجمل، وبعدين الكلمات */
    fun chunks(text: String, max: Int = MAX_CHUNK): List<String> {
        val clean = text
            .replace("\r", "")
            .replace(Regex("[*_`#>]+"), "")
            .replace(Regex("\n{2,}"), "\n")
            .trim()
        if (clean.isEmpty()) return emptyList()

        val sentences = ArrayList<String>()
        val cur = StringBuilder()
        for (ch in clean) {
            cur.append(ch)
            if (ch == '.' || ch == '!' || ch == '?' || ch == '؟' || ch == '\n' || ch == '،' || ch == '؛') {
                sentences.add(cur.toString())
                cur.setLength(0)
            }
        }
        if (cur.isNotBlank()) sentences.add(cur.toString())

        val out = ArrayList<String>()
        var buf = StringBuilder()
        for (raw in sentences) {
            var sentence = raw.trim()
            if (sentence.isEmpty()) continue
            while (sentence.length > max) {
                var cut = sentence.lastIndexOf(' ', max)
                if (cut < max / 2) cut = max
                if (buf.isNotEmpty()) {
                    out.add(buf.toString().trim())
                    buf = StringBuilder()
                }
                out.add(sentence.substring(0, cut).trim())
                sentence = sentence.substring(cut).trim()
            }
            if (sentence.isEmpty()) continue
            if (buf.length + sentence.length + 1 > max) {
                out.add(buf.toString().trim())
                buf = StringBuilder()
            }
            if (buf.isNotEmpty()) buf.append(' ')
            buf.append(sentence)
        }
        if (buf.isNotBlank()) out.add(buf.toString().trim())
        return out.filter { it.isNotBlank() }
    }
}
