package com.creatix.chatapp.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.creatix.chatapp.data.AiChatMessage
import com.creatix.chatapp.data.local.AiConversationEntity
import com.creatix.chatapp.data.local.AiDao
import com.creatix.chatapp.data.local.AiDatabase
import com.creatix.chatapp.data.local.AiMessageEntity
import com.creatix.chatapp.repository.AiChatRepository
import com.creatix.chatapp.repository.AiUsage
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class AiChatViewModel : ViewModel() {

    private val greeting = AiChatMessage(
        text = "أهلاً! أنا مساعدك الذكي جوه التطبيق، اسألني أي حاجة 👋",
        isFromUser = false
    )

    private val _messages = MutableStateFlow<List<AiChatMessage>>(listOf(greeting))
    val messages: StateFlow<List<AiChatMessage>> = _messages.asStateFlow()

    private val _isSending = MutableStateFlow(false)
    val isSending: StateFlow<Boolean> = _isSending.asStateFlow()

    // المزود: "auto" = Groq وبعده Cloudflare تلقائي (الافتراضي)، "groq" أو "cloudflare" = مزود واحد بس من غير نزول للتاني
    private val _provider = MutableStateFlow("auto")
    val provider: StateFlow<String> = _provider.asStateFlow()
    fun selectProvider(p: String) { _provider.value = p }

    // ---- تاريخ المحادثات (محفوظ على التليفون) ----
    private val _conversationId = MutableStateFlow<String?>(null)
    val conversationId: StateFlow<String?> = _conversationId.asStateFlow()

    private val _conversations = MutableStateFlow<List<AiConversationEntity>>(emptyList())
    val conversations: StateFlow<List<AiConversationEntity>> = _conversations.asStateFlow()

    // ---- عداد الاستخدام اليومي (آخر رقم حقيقي جه من هيدرز Groq، محفوظ عشان يفضل ظاهر) ----
    private val _usage = MutableStateFlow<AiUsage?>(null)
    val usage: StateFlow<AiUsage?> = _usage.asStateFlow()

    private var dao: AiDao? = null
    private var uid: String = ""
    private var appContext: Context? = null

    /** بتتنادى مرة من الشاشة. آمن تتنادى أكتر من مرة. */
    fun init(context: Context) {
        if (dao != null) return
        appContext = context.applicationContext
        AiDatabase.init(context)
        dao = AiDatabase.dao()
        uid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        val d = dao ?: return
        viewModelScope.launch { d.observeConversations(uid).collect { _conversations.value = it } }
        val prefs = context.applicationContext.getSharedPreferences("ai_usage", Context.MODE_PRIVATE)
        val limit = prefs.getInt("limit", 0)
        if (limit > 0) _usage.value = AiUsage(
            limit, prefs.getInt("remaining", 0), prefs.getString("reset", "").orEmpty(), prefs.getLong("savedAt", 0L)
        )
    }

    private fun saveUsage(u: AiUsage) {
        _usage.value = u
        appContext?.getSharedPreferences("ai_usage", Context.MODE_PRIVATE)?.edit()
            ?.putInt("limit", u.limit)?.putInt("remaining", u.remaining)
            ?.putString("reset", u.reset)?.putLong("savedAt", u.savedAt)?.apply()
    }

    fun newConversation() {
        if (_isSending.value) return
        _conversationId.value = null
        _messages.value = listOf(greeting)
    }

    fun openConversation(id: String) {
        if (_isSending.value) return
        val d = dao ?: return
        viewModelScope.launch {
            val msgs = d.getMessages(id).map {
                AiChatMessage(
                    id = it.id, text = it.text, isFromUser = it.isFromUser,
                    isError = it.isError, provider = it.provider, timestamp = it.timestamp
                )
            }
            _conversationId.value = id
            _messages.value = msgs
        }
    }

    fun deleteConversation(id: String) {
        val d = dao ?: return
        viewModelScope.launch {
            d.deleteMessages(id)
            d.deleteConversation(id, uid)
            if (_conversationId.value == id) {
                _conversationId.value = null
                _messages.value = listOf(greeting)
            }
        }
    }

    /** حذف رسالة واحدة من الشاشة ومن الداتابيز المحلية (مش بيأثر على حاجة على السيرفر) */
    fun deleteMessage(id: String) {
        _messages.value = _messages.value.filterNot { it.id == id }
        val d = dao ?: return
        viewModelScope.launch { d.deleteMessage(id) }
    }

    private suspend fun persist(cid: String, m: AiChatMessage) {
        val d = dao ?: return
        d.insertMessage(
            AiMessageEntity(
                id = m.id, conversationId = cid, isFromUser = m.isFromUser, text = m.text,
                isError = m.isError, provider = m.provider, timestamp = m.timestamp
            )
        )
        d.touch(cid, System.currentTimeMillis())
    }

    // ---- صورة مرفقة جاهزة للإرسال (JPEG مصغّر، base64) ----
    private val _pendingImage = MutableStateFlow<String?>(null)
    val pendingImage: StateFlow<String?> = _pendingImage.asStateFlow()
    fun clearImage() { _pendingImage.value = null; pendingStickerNote = null }

    /** بيصغّر الصورة (أقصى 1024px، JPEG) عشان تقلل التوكنز وحجم الطلب */
    fun attachImage(context: Context, uri: android.net.Uri) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@launch
                val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@launch
                _pendingImage.value = bitmapToJpegBase64(bmp)
            } catch (e: Exception) { e.printStackTrace() }
        }
    }

    /** بيصغّر لـ 1024px وبيحط الصورة على خلفية بيضا (الشفافية كانت بتطلع سودا في JPEG) */
    private fun bitmapToJpegBase64(bmp: android.graphics.Bitmap): String {
        val scale = 1024f / maxOf(bmp.width, bmp.height).coerceAtLeast(1)
        val w = if (scale < 1f) (bmp.width * scale).toInt().coerceAtLeast(1) else bmp.width
        val h = if (scale < 1f) (bmp.height * scale).toInt().coerceAtLeast(1) else bmp.height
        val flat = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(flat)
        canvas.drawColor(android.graphics.Color.WHITE)
        canvas.drawBitmap(bmp, null, android.graphics.Rect(0, 0, w, h), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        val bos = java.io.ByteArrayOutputStream()
        flat.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, bos)
        return android.util.Base64.encodeToString(bos.toByteArray(), android.util.Base64.NO_WRAP)
    }

    // ---- ملصق مختار من الصندوق: صورة، أو فيديو (لقطة + تفريغ الصوت) ----
    private var pendingStickerNote: String? = null
    private val _stickerLoading = MutableStateFlow(false)
    val stickerLoading: StateFlow<Boolean> = _stickerLoading.asStateFlow()

    fun attachSticker(context: Context, sticker: com.creatix.chatapp.data.Sticker) {
        _stickerLoading.value = true
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            var tmp: java.io.File? = null
            try {
                val client = okhttp3.OkHttpClient()
                val bytes = client.newCall(okhttp3.Request.Builder().url(sticker.url).build()).execute().use { r ->
                    if (!r.isSuccessful) throw Exception("HTTP ${r.code}")
                    r.body?.bytes() ?: throw Exception("empty")
                }
                if (!sticker.isVideo) {
                    val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        ?: throw Exception("decode")
                    pendingStickerNote = "ده ملصق (ستيكر) بعتهولك."
                    _pendingImage.value = bitmapToJpegBase64(bmp)
                } else {
                    val f = java.io.File(context.cacheDir, "ai_sticker_${System.currentTimeMillis()}.mp4")
                    tmp = f
                    f.writeBytes(bytes)
                    val mmr = android.media.MediaMetadataRetriever()
                    val frame = try {
                        mmr.setDataSource(f.absolutePath)
                        mmr.getFrameAtTime(1_000_000L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                            ?: mmr.getFrameAtTime(0L)
                    } finally { try { mmr.release() } catch (_: Exception) {} }
                    if (frame == null) throw Exception("no frame")
                    var spoken = ""
                    if (f.length() < 24L * 1024 * 1024) {
                        spoken = try { AiChatRepository.transcribe(f, "video/mp4") } catch (_: Exception) { "" }
                    }
                    pendingStickerNote = "ده ملصق صوتي (فيديو قصير)، الصورة دي لقطة منه." +
                        if (spoken.isNotBlank()) " الكلام اللي اتقال فيه: \"$spoken\"" else " مفيش كلام واضح في صوته."
                    _pendingImage.value = bitmapToJpegBase64(frame)
                }
            } catch (e: Exception) {
                _notice.value = "ما قدرتش أحمّل الملصق، جرب تاني"
            } finally {
                tmp?.delete()
                _stickerLoading.value = false
            }
        }
    }

    // ---- تسجيل صوتي وتحويله لنص ----
    private val _isTranscribing = MutableStateFlow(false)
    val isTranscribing: StateFlow<Boolean> = _isTranscribing.asStateFlow()
    private val _transcript = MutableStateFlow<String?>(null)
    val transcript: StateFlow<String?> = _transcript.asStateFlow()
    fun consumeTranscript() { _transcript.value = null }
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()
    fun consumeNotice() { _notice.value = null }

    fun transcribe(file: java.io.File) {
        _isTranscribing.value = true
        viewModelScope.launch {
            try {
                val t = AiChatRepository.transcribe(file)
                if (t.isBlank()) _notice.value = "ما سمعتش كلام واضح، جرب تاني" else _transcript.value = t
            } catch (e: Exception) {
                _notice.value = "ما قدرتش أحوّل الصوت لنص، جرب تاني"
            } finally {
                _isTranscribing.value = false
                file.delete()
            }
        }
    }

    fun sendMessage(text: String, quote: String? = null) {
        val image = _pendingImage.value
        val typed = text.trim()
        val note = pendingStickerNote
        val trimmed = if (typed.isBlank() && image != null) {
            if (note != null) "$note ايه اللي فيه؟" else "ايه الموجود في الصورة دي؟"
        } else if (note != null && image != null) "$note $typed" else typed
        if (trimmed.isBlank() || _isSending.value) return
        _pendingImage.value = null
        pendingStickerNote = null

        val shown = if (image != null) "📷 $trimmed" else trimmed
        val userMsg = AiChatMessage(
            text = if (quote.isNullOrBlank()) shown else com.creatix.chatapp.data.AiQuote.encode(quote, shown),
            isFromUser = true, imageBase64 = image
        )
        _messages.value = _messages.value + userMsg
        _isSending.value = true

        viewModelScope.launch {
            val d = dao
            // أول رسالة في محادثة جديدة: ننشئ المحادثة بعنوان مؤقت (أول كلمات السؤال)
            var cid = _conversationId.value
            var isNew = false
            if (d != null && cid == null) {
                cid = System.currentTimeMillis().toString() + "_" + (System.nanoTime() % 100000)
                val now = System.currentTimeMillis()
                d.upsertConversation(
                    AiConversationEntity(
                        id = cid, ownerUid = uid, title = trimmed.take(30),
                        titleGenerated = false, createdAt = now, updatedAt = now
                    )
                )
                _conversationId.value = cid
                isNew = true
            }
            if (d != null && cid != null) persist(cid, userMsg)

            val history = _messages.value
            val hint: String? = null // Groq بس
            val result = AiChatRepository.sendMessage(history, hint)
            var aiText: String? = null
            var aiProvider: String? = null
            result.onSuccess { reply ->
                val m = AiChatMessage(text = reply.text, isFromUser = false, provider = reply.provider)
                _messages.value = _messages.value + m
                reply.usage?.let { saveUsage(it) }
                if (d != null && cid != null) persist(cid, m)
                aiText = reply.text
                aiProvider = reply.provider
            }.onFailure { error ->
                val m = AiChatMessage(
                    text = error.message ?: "حصل خطأ، حاول تاني",
                    isFromUser = false,
                    isError = true
                )
                _messages.value = _messages.value + m
                if (d != null && cid != null) persist(cid, m)
            }
            _isSending.value = false

            // عنوان تلقائي بالـ AI بعد أول رد حقيقي (مش رد البوت الاحتياطي)
            val reply = aiText
            if (d != null && cid != null && isNew && reply != null && aiProvider != "keyword-bot") {
                val title = AiChatRepository.generateTitle(trimmed, reply)
                if (title != null) d.updateTitle(cid, title, true)
            }
        }
    }
}
