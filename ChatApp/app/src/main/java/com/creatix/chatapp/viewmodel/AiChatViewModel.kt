package com.creatix.chatapp.viewmodel

import com.creatix.chatapp.util.friendlyError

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
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

class AiChatViewModel : ViewModel() {

    private companion object {
        /** في المكالمة بس: ردود قصيرة عشان تتقري بسرعة وتدخل في حدود الـ TTS — بلغة التطبيق */
        val CALL_SYSTEM_EXTRA: String
            get() = if (I18n.current() == I18n.EN)
                "You are in a voice call. Keep the reply to one or two short sentences at most, " +
                    "in natural spoken English, with no punctuation marks, no markdown and no symbols, " +
                    "and nothing that wouldn't be said out loud."
            else
                "انت في مكالمة صوت. خلي ردك جملة أو جملتين قصيرين بالكتير، " +
                    "بأسلوب كلام مصري طبيعي، من غير نقاط ولا ماركداون ولا رموز، " +
                    "ومفيش أي حاجة مش هتتقال بصوت عالي."
    }

    private val greeting = AiChatMessage(
        text = I18n.s(R.string.hi_im_assistant_in_app_ask_anything),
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

    // ---- مكالمة صوت مع المساعد: كل تير بيتحفظ في محادثة عادية ----

    /** بتبدأ محادثة جديدة مخصصة للمكالمة، وتفضل محفوظة لو التطبيق اتقفل في نصها */
    fun startCallConversation() {
        val d = dao ?: return
        val cid = System.currentTimeMillis().toString() + "_v" + (System.nanoTime() % 100000)
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            d.upsertConversation(
                AiConversationEntity(
                    id = cid, ownerUid = uid, title = I18n.s(R.string.voice_call_assistant),
                    titleGenerated = true, createdAt = now, updatedAt = now
                )
            )
        }
        _conversationId.value = cid
        _messages.value = emptyList()
    }

    /**
     * تير واحد في المكالمة: تحويل الصوت لنص → رد المساعد → حفظ الاتنين.
     * بترجع نص الرد (اللي بيتقرا بصوت)، أو null لو مفيش كلام مفهوم.
     */
    suspend fun callTurn(audio: java.io.File): String? {
        val d = dao
        val cid = _conversationId.value
        val text = try {
            AiChatRepository.transcribe(audio)
        } catch (e: Exception) {
            null
        } finally {
            try { audio.delete() } catch (_: Exception) {}
        }
        if (text.isNullOrBlank()) return null

        val userMsg = AiChatMessage(text = text, isFromUser = true)
        _messages.value = _messages.value + userMsg
        if (d != null && cid != null) persist(cid, userMsg)

        val result = AiChatRepository.sendMessage(_messages.value, null, CALL_SYSTEM_EXTRA)
        return result.fold(
            onSuccess = { reply ->
                val m = AiChatMessage(text = reply.text, isFromUser = false, provider = reply.provider)
                _messages.value = _messages.value + m
                reply.usage?.let { saveUsage(it) }
                if (d != null && cid != null) persist(cid, m)
                // الرد يوصل كإشعار لو شاشة المساعد مش مفتوحة قدامه (زي أي رسالة تانية)
                appContext?.let { com.creatix.chatapp.services.AiReplyNotifier.notifyReply(it, reply.text) }
                reply.text
            },
            onFailure = { error ->
                val m = AiChatMessage(
                    text = friendlyError(error, I18n.s(R.string.something_went_wrong_try_again_4)),
                    isFromUser = false,
                    isError = true
                )
                _messages.value = _messages.value + m
                if (d != null && cid != null) persist(cid, m)
                null
            }
        )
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
    fun clearImage() { _pendingImage.value = null }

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
                if (t.isBlank()) _notice.value = I18n.s(R.string.i_didnt_catch_try_again) else _transcript.value = t
            } catch (e: Exception) {
                _notice.value = I18n.s(R.string.couldnt_turn_voice_into_text_try_again)
            } finally {
                _isTranscribing.value = false
                file.delete()
            }
        }
    }

    fun sendMessage(text: String, quote: String? = null) {
        val image = _pendingImage.value
        val typed = text.trim()
        val trimmed = if (typed.isBlank() && image != null) I18n.s(R.string.whats_in_photo) else typed
        if (trimmed.isBlank() || _isSending.value) return
        _pendingImage.value = null

        val shown = if (image != null) " $trimmed" else trimmed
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
                    text = friendlyError(error, I18n.s(R.string.something_went_wrong_try_again_4)),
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
