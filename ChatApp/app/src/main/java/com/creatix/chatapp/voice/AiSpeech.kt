package com.creatix.chatapp.voice

import android.content.Context
import android.media.AudioAttributes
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
import kotlinx.coroutines.withTimeoutOrNull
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
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/**
 * قراءة ردود المساعد بصوت (Groq TTS عن طريق الـ Worker).
 *
 * - أول ضغطة على زرار السماعة بتنزّل صوت الرسالة وتخزّنه على التليفون، وأي ضغطة بعد كده
 *   بتشغّل الملف المحفوظ على طول من غير ما تكلّم Groq تاني (توفير للحد اليومي).
 * - الملف بيتخزن باسم مبني على (الرسالة + الصوت + ترتيب الجزء + نص الجزء)، فبيفضل موجود
 *   بعد ما التطبيق يتقفل، وبيتمسح مع مسح الملفات المؤقتة.
 * - أي فشل بيرجع رسالة عربي واضحة بدل ما يسكت.
 */
object AiSpeech {

    private const val TAG = "AiSpeech"
    const val MAX_CHUNK = 190

    /** الصوت المستخدم في القراءة، داخل في مفتاح الكاش */
    const val VOICE = "abdullah"

    /**
     * فولدر الكاش جوه filesDir عشان يعيش بعد إغلاق التطبيق.
     * النسخة v2 عشان أي ملفات قديمة اتحفظت بهيدر غلط في النسخ اللي فاتت ماتستخدمش تاني.
     */
    const val CACHE_DIR = "ai_tts_v2"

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

    /** صوت التليفون نفسه: بديل Groq لما مفيش نت أو لما الرد أطول من حد Groq */
    @Volatile private var tts: android.speech.tts.TextToSpeech? = null
    @Volatile private var ttsReady = false

    /** رسالة واضحة لو التليفون مفيش فيه صوت للغة التطبيق */
    val NO_ARABIC_VOICE: String get() =
        I18n.s(R.string.phone_has_no_english_voice_installed)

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
        try { tts?.stop() } catch (_: Exception) {}
        _state.value = State()
    }

    /** للمكالمة الصوتية: بتستنى لحد ما الصوت يخلص، وبترجع رسالة الخطأ بالعربي أو null */
    suspend fun speakAwait(context: Context, text: String): String? {
        val app = context.applicationContext
        _state.value = State(messageId = "call", loading = true)
        // صوت المكالمة بيتشغّل كصوت مكالمة عشان يطلع من الودن (أو السماعة) زي مكالمة عادية
        val err = speakInternal(app, "call-" + hash(text.take(400)), text, callAudio = true)
        _state.value = State()
        return err
    }

    /** بيتنادى من مسح الملفات المؤقتة */
    fun clearCache(context: Context) {
        try { cacheDir(context).deleteRecursively() } catch (e: Exception) {
            Log.w(TAG, "clearCache failed: ${e.message}")
        }
        // النسخة القديمة من الكاش كمان
        try { File(context.filesDir, "ai_tts").deleteRecursively() } catch (e: Exception) {}
    }

    fun cacheSize(context: Context): Long = try {
        val a = cacheDir(context).listFiles()?.sumOf { it.length() } ?: 0L
        val b = File(context.filesDir, "ai_tts").listFiles()?.sumOf { it.length() } ?: 0L
        a + b
    } catch (e: Exception) { 0L }

    private fun cacheDir(context: Context): File = File(context.filesDir, CACHE_DIR)

    private fun releasePlayer() {
        try { player?.stop() } catch (_: Exception) {}
        try { player?.release() } catch (_: Exception) {}
        player = null
    }

    private suspend fun speakInternal(
        context: Context,
        key: String,
        text: String,
        callAudio: Boolean = false
    ): String? {
        // سقف بسيط: أطول رد بنقراه أول ١٢٠٠ حرف بس، عشان الرد الطويل مياكلش الحد اليومي كله
        val clean = text.trim()
        if (clean.isEmpty()) return I18n.s(R.string.theres_no_text_i_can_read_in_message)
        // سقف بسيط: أطول رد بنقراه أول ١٢٠٠ حرف بس، عشان الرد الطويل مياكلش الحد اليومي كله
        // (قرار الردود الطويلة: صوت التليفون ولا Groq على أجزاء — مستني رد أمر)
        val parts = chunks(clean.take(1200))
        if (parts.isEmpty()) return I18n.s(R.string.theres_no_text_i_can_read_in_message)
        val files = ArrayList<File>()
        // الترتيب: الملف المحفوظ الأول (من غير نت ولا طلب)، وبعده Groq لو فيه نت، وبعده صوت التليفون
        val online = isOnline(context)
        for ((i, part) in parts.withIndex()) {
            val f = cacheFile(context, key, i, part)
            if (!f.exists() || f.length() < MIN_AUDIO_BYTES) {
                if (!online) {
                    // مفيش نت ومفيش ملف محفوظ: صوت التليفون على طول من غير ما نستنى مهلة اتصال
                    _state.value = State(messageId = key, playing = true)
                    return deviceSpeak(context, clean, callAudio)
                }
                try {
                    fetchChunk(part, f)
                } catch (e: LimitError) {
                    // حد Groq خلص (دقيقة أو يوم): صوت التليفون بيقرا الرد بدل ما نقف
                    Log.w(TAG, "groq limit: ${e.message}")
                    _state.value = State(messageId = key, playing = true)
                    return deviceSpeak(context, clean, callAudio)
                } catch (e: Exception) {
                    // مفيش نت أو السيرفر وقع: صوت التليفون
                    Log.w(TAG, "tts fetch failed, using device voice: ${e.message}")
                    _state.value = State(messageId = key, playing = true)
                    return deviceSpeak(context, clean, callAudio)
                }
            }
            files.add(f)
        }
        _state.value = State(messageId = key, playing = true)
        for (f in files) {
            val perr = playFile(f, callAudio)
            if (perr != null) return perr
        }
        return null
    }

    /**
     * القراءة بصوت التليفون نفسه (بدون إنترنت).
     * بيرجع رسالة عربي لو التليفون مفيش فيه صوت عربي أو المشغّل رفض.
     */
    private suspend fun deviceSpeak(context: Context, text: String, callAudio: Boolean): String? {
        val engine = ensureEngine(context) ?: return NO_ARABIC_VOICE
        val arabic = java.util.Locale("ar")
        val available = try { engine.isLanguageAvailable(arabic) } catch (e: Exception) { -2 }
        if (available < android.speech.tts.TextToSpeech.LANG_AVAILABLE) return NO_ARABIC_VOICE
        return withContext(Dispatchers.Main) {
            try {
                engine.setLanguage(arabic)
                engine.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(if (callAudio) AudioAttributes.USAGE_VOICE_COMMUNICATION else AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
            } catch (e: Exception) {
                Log.w(TAG, "tts setup failed: ${e.message}")
                return@withContext I18n.s(R.string.sound_wont_play_phone)
            }
            val utteranceId = "ai-" + System.currentTimeMillis()
            val result = withTimeoutOrNull(120_000L) {
                suspendCancellableCoroutine<String?> { cont ->
                    var answered = false
                    fun finish(err: String?) {
                        if (answered) return
                        answered = true
                        if (cont.isActive) cont.resume(err)
                    }
                    engine.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                        override fun onStart(id: String?) { }
                        override fun onDone(id: String?) { finish(null) }
                        @Deprecated("Deprecated in Java")
                        override fun onError(id: String?) { finish(I18n.s(R.string.sound_wont_play_phone)) }
                        override fun onError(id: String?, errorCode: Int) { finish(I18n.s(R.string.sound_wont_play_phone)) }
                    })
                    val queued = engine.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, utteranceId)
                    if (queued != android.speech.tts.TextToSpeech.SUCCESS) finish(I18n.s(R.string.sound_wont_play_phone))
                    cont.invokeOnCancellation { try { engine.stop() } catch (_: Exception) {} }
                }
            }
            result ?: I18n.s(R.string.reading_taking_longer_than_usual_try_again)
        }
    }

    /** فيه نت فعلاً؟ (شبكة متصلة ومتحقق منها) */
    private fun isOnline(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            val net = cm.activeNetwork
            if (net == null) false else {
                val caps = cm.getNetworkCapabilities(net)
                caps != null &&
                    caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            }
        } catch (e: Exception) {
            true // لو مقدرناش نعرف، بنجرّب الشبكة عادي
        }
    }

    /** بيفتح محرّك صوت التليفون أول مرة ويستنى لحد ما يبقى جاهز */
    private suspend fun ensureEngine(context: Context): android.speech.tts.TextToSpeech? {
        tts?.let { if (ttsReady) return it }
        return withTimeoutOrNull(8_000L) {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine { cont ->
                    var engine: android.speech.tts.TextToSpeech? = null
                    engine = android.speech.tts.TextToSpeech(context.applicationContext) { status ->
                        ttsReady = status == android.speech.tts.TextToSpeech.SUCCESS
                        if (cont.isActive) cont.resume(if (ttsReady) engine else null)
                    }
                    tts = engine
                }
            }
        }
    }

    /** بيشغّل ملف صوتي، وبيرجع رسالة عربي لو الملف مش سليم أو المشغّل رفضه */
    private suspend fun playFile(f: File, callAudio: Boolean = false): String? = suspendCancellableCoroutine { cont ->
        val mp = MediaPlayer()
        player = mp
        val startedAt = System.currentTimeMillis()
        var answered = false
        fun answer(err: String?) {
            if (answered) return
            answered = true
            if (cont.isActive) cont.resume(err)
        }
        fun fail(msg: String) {
            // الملف وحش؟ نمسحه عشان الضغطة الجاية تنزّله من جديد
            try { f.delete() } catch (_: Exception) {}
            answer(msg)
        }
        try {
            if (callAudio) {
                mp.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
            }
            mp.setDataSource(f.absolutePath)
            mp.setOnCompletionListener { p ->
                val took = System.currentTimeMillis() - startedAt
                try { p.release() } catch (_: Exception) {}
                if (player === p) player = null
                if (took < 400L) fail(I18n.s(R.string.audio_file_came_out_broken_tap_again)) else answer(null)
            }
            mp.setOnErrorListener { p, what, extra ->
                Log.w(TAG, "media error what=$what extra=$extra")
                try { p.release() } catch (_: Exception) {}
                if (player === p) player = null
                fail(I18n.s(R.string.sound_wont_play_phone))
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
            if (player === mp) player = null
            fail(I18n.s(R.string.sound_wont_play_phone))
        }
    }

    private suspend fun fetchChunk(text: String, dest: File) = withContext(Dispatchers.IO) {
        val idToken = FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token ?: ""
        val body = JSONObject().put("text", text).put("voice", VOICE).toString()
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
                    if (why == "rate_minute") I18n.s(R.string.wait_minute_try_again_voice_sent_in_parts)
                    else I18n.s(R.string.daily_voice_limit_used_up_wait_bit_try)
                )
            }
            if (!resp.isSuccessful) {
                val raw = resp.body?.string().orEmpty()
                val why = try { JSONObject(raw).optString("error") } catch (e: Exception) { "" }
                if (why == "tts not configured") throw LimitError(I18n.s(R.string.voice_isnt_set_up_server_right_now))
                throw Exception("TTS HTTP ${resp.code}: ${raw.take(150)}")
            }
            val raw = resp.body?.bytes() ?: throw Exception("empty body")
            if (raw.size < MIN_AUDIO_BYTES) throw Exception("audio too short: ${raw.size}")
            if (!looksLikeAudio(raw)) throw Exception("not audio: " + raw.take(8).joinToString(",") { it.toString() })
            // لو السيرفر رجّع WAV بحجم 0xFFFFFFFF، أندرويد بيرفض يشغّله، فبنكتب الحجم الصح
            val bytes = fixWavSizes(raw)
            dest.parentFile?.mkdirs()
            // بنكتب في ملف مؤقت وبعدين نغيّر اسمه، عشان ملف نصّ نصّ مايتشغلش
            val tmp = File(dest.absolutePath + ".part")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(dest)) { dest.writeBytes(bytes); tmp.delete() }
        }
    }

    /** أقل حجم ممكن لملف صوت حقيقي */
    private const val MIN_AUDIO_BYTES = 900L

    /** فحص سريع إن اللي رجع فعلاً صوت (mp3 / wav / ogg) مش صفحة خطأ ولا JSON */
    private fun looksLikeAudio(b: ByteArray): Boolean {
        if (b.size < 64) return false
        fun at(i: Int) = b[i].toInt() and 0xFF
        val mp3 = (at(0) == 0xFF && (at(1) and 0xE0) == 0xE0) ||
                (at(0) == 0x49 && at(1) == 0x44 && at(2) == 0x33) // ID3
        val wav = at(0) == 0x52 && at(1) == 0x49 && at(2) == 0x46 && at(3) == 0x46 // RIFF
        val ogg = at(0) == 0x4F && at(1) == 0x67 && at(2) == 0x67 && at(3) == 0x53 // OggS
        val flac = at(0) == 0x66 && at(1) == 0x4C && at(2) == 0x61 && at(3) == 0x43 // fLaC
        return mp3 || wav || ogg || flac
    }

    /**
     * بيكتب الحجم الحقيقي في هيدر RIFF وفي chunk البيانات.
     * Groq بيرجّع WAV متدفق بحجم 0xFFFFFFFF، والـ MediaPlayer بيسكت عليه من غير خطأ.
     */
    private fun fixWavSizes(src: ByteArray): ByteArray {
        if (src.size < 44) return src
        fun at(i: Int) = src[i].toInt() and 0xFF
        if (!(at(0) == 0x52 && at(1) == 0x49 && at(2) == 0x46 && at(3) == 0x46)) return src
        val out = src.copyOf()
        fun put32(off: Int, v: Int) {
            out[off] = (v and 0xFF).toByte()
            out[off + 1] = ((v ushr 8) and 0xFF).toByte()
            out[off + 2] = ((v ushr 16) and 0xFF).toByte()
            out[off + 3] = ((v ushr 24) and 0xFF).toByte()
        }
        fun get32(off: Int): Int =
            (out[off].toInt() and 0xFF) or ((out[off + 1].toInt() and 0xFF) shl 8) or
                    ((out[off + 2].toInt() and 0xFF) shl 16) or ((out[off + 3].toInt() and 0xFF) shl 24)

        put32(4, out.size - 8)
        var i = 12
        while (i + 8 <= out.size) {
            val id = String(out, i, 4, Charsets.US_ASCII)
            val sz = get32(i + 4)
            if (id == "data") { put32(i + 4, out.size - (i + 8)); break }
            if (sz < 0 || sz > out.size) break
            i += 8 + sz + (sz and 1)
        }
        return out
    }

    /** مفتاح الكاش: الرسالة + الصوت + ترتيب الجزء + نص الجزء */
    private fun cacheFile(context: Context, key: String, index: Int, part: String): File {
        val dir = cacheDir(context)
        if (!dir.exists()) dir.mkdirs()
        val name = sha1("$VOICE|$key|$index|$part")
        return File(dir, "$name.wav")
    }

    private fun hash(s: String): String = sha1(s).take(16)

    private fun sha1(s: String): String {
        val md = MessageDigest.getInstance("SHA-1")
        return md.digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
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
