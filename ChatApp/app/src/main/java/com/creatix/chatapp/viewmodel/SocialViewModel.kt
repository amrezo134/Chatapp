package com.creatix.chatapp.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.creatix.chatapp.data.ChatUser
import com.creatix.chatapp.repository.FriendRequest
import com.creatix.chatapp.repository.SocialRepository
import com.creatix.chatapp.repository.UsernameResult
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/** حالة اليوزرنيم وطلبات الصداقة والتثبيت (الجروب العام) */
class SocialViewModel : ViewModel() {
    private val repo = SocialRepository()
    private val db = FirebaseFirestore.getInstance()

    private val _me = MutableStateFlow<ChatUser?>(null)
    val me: StateFlow<ChatUser?> = _me
    /** null = لسه بنحمّل، true/false بعد ما نعرف */
    private val _hasUsername = MutableStateFlow<Boolean?>(null)
    val hasUsername: StateFlow<Boolean?> = _hasUsername

    private val _requests = MutableStateFlow<List<FriendRequest>>(emptyList())
    val requests: StateFlow<List<FriendRequest>> = _requests

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message
    fun clearMessage() { _message.value = null }

    private val _lookup = MutableStateFlow<UsernameResult?>(null)
    val lookup: StateFlow<UsernameResult?> = _lookup

    private val _pinned = MutableStateFlow<Map<String, Any?>?>(null)
    val pinned: StateFlow<Map<String, Any?>?> = _pinned

    private val _memberCount = MutableStateFlow<Long?>(null)
    val memberCount: StateFlow<Long?> = _memberCount

    private var started = false

    fun start(myUid: String) {
        if (started) return
        started = true
        viewModelScope.launch {
            // أول مرة: حوّل الشاتات القديمة لأصحاب
            repo.migrateExistingChats(myUid)
        }
        // إشعارات الجروب العام
        com.google.firebase.messaging.FirebaseMessaging.getInstance().subscribeToTopic("global_group")
        viewModelScope.launch { refreshMe(myUid) }
        viewModelScope.launch { repo.observeIncomingRequests(myUid).collect { _requests.value = it } }
        // أول مرة بس: لو العدّاد مش موجود نزرعه بـ 4 (عدد المستخدمين وقت إضافة الميزة). القواعد بتقبل 4 بس.
        viewModelScope.launch {
            try {
                val ref = db.collection("meta").document("stats")
                if (!ref.get().await().exists()) ref.set(mapOf("users" to 4L)).await()
            } catch (e: Exception) { /* ممكن حد تاني زرعه، عادي */ }
        }
        // الأدمن بس: بيعدّ مستندات users الحقيقية ويصحّح العدّاد (مرة كل ما الأدمن يفتح التطبيق)
        val adminEmail = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.email?.lowercase()
        if (adminEmail == SocialRepository.ADMIN_EMAIL) {
            viewModelScope.launch {
                try {
                    val n = db.collection("users").count()
                        .get(com.google.firebase.firestore.AggregateSource.SERVER).await().count
                    db.collection("meta").document("stats").set(mapOf("users" to n)).await()
                } catch (e: Exception) { e.printStackTrace() }
            }
        }
        db.collection("meta").document("stats").addSnapshotListener { d, e ->
            if (e == null) _memberCount.value = d?.getLong("users")
        }
        viewModelScope.launch { repo.observePinned().collect { _pinned.value = it } }
    }

    suspend fun refreshMe(myUid: String) {
        try {
            val u = db.collection("users").document(myUid).get().await().toObject(ChatUser::class.java)
            _me.value = u
            _hasUsername.value = !u?.username.isNullOrBlank()
        } catch (e: Exception) { /* بنسيب الحالة زي ما هي */ }
    }

    fun claim(myUid: String, raw: String) {
        viewModelScope.launch {
            val u = _me.value
            val err = repo.claimUsername(myUid, raw, u?.displayName ?: "", u?.photoUrl ?: "")
            if (err != null) _message.value = err else {
                refreshMe(myUid)
                _message.value = "تم حجز اليوزرنيم ✅"
            }
        }
    }

    fun search(raw: String) {
        viewModelScope.launch {
            _lookup.value = null
            val r = try { repo.lookupUsername(raw) } catch (e: Exception) { null }
            if (r == null) _message.value = "مفيش يوزرنيم بالاسم ده"
            _lookup.value = r
        }
    }
    fun clearLookup() { _lookup.value = null }

    fun sendRequest(context: Context, toUid: String) {
        val me = _me.value ?: return
        if (me.username.isBlank()) { _message.value = "اعمل يوزرنيم الأول"; return }
        // حد أقصى 20 طلب في اليوم (من جهة التطبيق)
        val prefs = context.getSharedPreferences("friend_requests", Context.MODE_PRIVATE)
        val today = System.currentTimeMillis() / 86_400_000L
        val count = if (prefs.getLong("day", 0L) == today) prefs.getInt("count", 0) else 0
        if (count >= 20) { _message.value = "وصلت للحد اليومي لطلبات الصداقة (20)"; return }
        viewModelScope.launch {
            val err = repo.sendRequest(me, toUid)
            if (err == null) {
                prefs.edit().putLong("day", today).putInt("count", count + 1).apply()
                _message.value = "اتبعت الطلب ✅"
                _lookup.value = null
            } else _message.value = err
        }
    }

    fun accept(myUid: String, req: FriendRequest) {
        viewModelScope.launch {
            try { repo.acceptRequest(myUid, req); _message.value = "بقيتوا أصحاب ✅" }
            catch (e: Exception) { _message.value = "ما قدرناش نقبل الطلب، جرب تاني" }
        }
    }
    fun decline(req: FriendRequest) {
        viewModelScope.launch { try { repo.declineRequest(req) } catch (e: Exception) { _message.value = "حصلت مشكلة، جرب تاني" } }
    }
    fun block(myUid: String, otherUid: String) {
        viewModelScope.launch {
            try { repo.block(myUid, otherUid); _message.value = "تم الحظر" }
            catch (e: Exception) { _message.value = "ما قدرناش نحظر، جرب تاني" }
        }
    }

    fun pin(messageId: String, text: String, senderName: String) {
        viewModelScope.launch {
            try { repo.pinGlobalMessage(messageId, text, senderName); _message.value = "تم التثبيت 📌" }
            catch (e: Exception) { _message.value = "التثبيت للأدمن بس" }
        }
    }
    fun unpin() { viewModelScope.launch { try { repo.unpinGlobalMessage() } catch (_: Exception) {} } }
}
