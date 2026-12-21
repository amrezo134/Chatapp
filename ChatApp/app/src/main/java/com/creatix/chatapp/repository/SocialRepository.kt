package com.creatix.chatapp.repository

import com.creatix.chatapp.data.ChatUser
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/** طلب صداقة جاي ليا */
data class FriendRequest(
    val id: String = "",
    val from: String = "",
    val to: String = "",
    val status: String = "pending",
    val fromName: String = "",
    val fromUsername: String = "",
    val fromPhoto: String = "",
    val createdAt: Long = 0L,
    val declinedAt: Long = 0L
)

/** نتيجة البحث عن يوزرنيم */
data class UsernameResult(val username: String, val uid: String, val displayName: String, val photoUrl: String)

/**
 * اليوزرنيم + طلبات الصداقة + الحظر. كله من التطبيق نفسه (من غير Cloud Functions)
 * والحماية الحقيقية في firestore.rules.
 */
class SocialRepository {
    private val db = FirebaseFirestore.getInstance()

    companion object {
        val USERNAME_REGEX = Regex("^[a-z0-9_.]{3,20}$")
        const val ADMIN_EMAIL = "amrezo134@chat.com"
        fun normalize(raw: String) = raw.trim().removePrefix("@").lowercase()
    }

    /** يحجز اليوزرنيم (دايم ومينفعش يتغير). بيرجع null لو نجح، أو رسالة الخطأ */
    suspend fun claimUsername(uid: String, raw: String, displayName: String, photoUrl: String): String? {
        val name = normalize(raw)
        if (!USERNAME_REGEX.matches(name)) return I18n.s(R.string.username_3_20_characters_lowercase_english)
        return try {
            val ref = db.collection("usernames").document(name)
            if (ref.get().await().exists()) return I18n.s(R.string.username_taken_try_another)
            val batch = db.batch()
            batch.set(ref, mapOf("uid" to uid, "displayName" to displayName, "photoUrl" to photoUrl))
            batch.set(db.collection("users").document(uid), mapOf("username" to name), SetOptions.merge())
            batch.commit().await()
            null
        } catch (e: Exception) {
            I18n.s(R.string.couldnt_reserve_username_may_have_just)
        }
    }

    suspend fun lookupUsername(raw: String): UsernameResult? {
        val name = normalize(raw)
        if (!USERNAME_REGEX.matches(name)) return null
        val doc = db.collection("usernames").document(name).get().await()
        if (!doc.exists()) return null
        return UsernameResult(
            name, doc.getString("uid") ?: return null,
            doc.getString("displayName") ?: "", doc.getString("photoUrl") ?: ""
        )
    }

    /** قراءة مستند من غير ما نفشل لو القواعد رفضت (المستند مش موجود = null) */
    private suspend fun docOrNull(ref: DocumentReference): DocumentSnapshot? = try {
        ref.get().await()
    } catch (e: FirebaseFirestoreException) {
        if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) null else throw e
    }

    /**
     * يبعت طلب صداقة. بيرجّع null لو نجح، أو رسالة عربية للحالة الحقيقية.
     *
     * ملاحظة مهمة: مستند users مش بيخزّن حقل uid، فـ me.uid اللي جاي من toObject() بيكون فاضي،
     * وده اللي كان بيخلي إضافة نفسك تعدّي من غير الفحص وتوصل لقواعد Firestore وترجع permission denied
     * والرسالة القديمة كانت بتقول "ممكن حظرك" من غير ما تعرف السبب. دلوقتي بناخد الـ uid من الجلسة.
     */
    suspend fun sendRequest(me: ChatUser, toUid: String): String? {
        val myUid = FirebaseAuth.getInstance().currentUser?.uid?.takeIf { it.isNotBlank() } ?: me.uid
        if (myUid.isBlank()) return I18n.s(R.string.sign_in_again)
        if (toUid.isBlank()) return I18n.s(R.string.no_one_has_username)
        if (toUid == myUid) return I18n.s(R.string.cant_add_yourself_friend)
        val myUsername = me.username.ifBlank {
            try { db.collection("users").document(myUid).get().await().getString("username").orEmpty() } catch (e: Exception) { "" }
        }
        if (myUsername.isBlank()) return I18n.s(R.string.set_username_first)
        return try {
            if (db.collection("users").document(myUid).collection("friends").document(toUid).get().await().exists())
                return I18n.s(R.string.youre_already_friends)
            if (db.collection("users").document(myUid).collection("blocked").document(toUid).get().await().exists())
                return I18n.s(R.string.blocked_person_unblock_them_in_settings)
            val mine = docOrNull(db.collection("requests").document("${myUid}_$toUid"))
            if (mine != null && mine.exists()) when (mine.getString("status")) {
                "pending" -> return I18n.s(R.string.request_already_sent_waiting_reply)
                "accepted" -> return I18n.s(R.string.youre_already_friends)
                "declined" -> {
                    val days = (System.currentTimeMillis() - (mine.getLong("declinedAt") ?: 0L)) / 86_400_000L
                    if (days < 7) return I18n.s(R.string.request_was_declined_recently_can_try, 7 - days)
                }
            }
            val theirs = docOrNull(db.collection("requests").document("${toUid}_$myUid"))
            if (theirs != null && theirs.exists() && theirs.getString("status") == "pending")
                return I18n.s(R.string.they_sent_friend_request_open_friend)
            db.collection("requests").document("${myUid}_$toUid").set(mapOf(
                "from" to myUid, "to" to toUid, "status" to "pending",
                "fromName" to me.displayName, "fromUsername" to myUsername, "fromPhoto" to me.photoUrl,
                "createdAt" to System.currentTimeMillis()
            )).await()
            null
        } catch (e: FirebaseFirestoreException) {
            android.util.Log.w("SocialRepository", "sendRequest failed: ${e.code} ${e.message}")
            when (e.code) {
                FirebaseFirestoreException.Code.PERMISSION_DENIED -> I18n.s(R.string.cant_send_friend_request_person)
                FirebaseFirestoreException.Code.UNAVAILABLE,
                FirebaseFirestoreException.Code.DEADLINE_EXCEEDED -> I18n.s(R.string.no_connection_try_again)
                else -> I18n.s(R.string.something_went_wrong_try_again)
            }
        } catch (e: Exception) {
            I18n.s(R.string.something_went_wrong_try_again)
        }
    }

    fun observeIncomingRequests(myUid: String): Flow<List<FriendRequest>> = callbackFlow {
        val l: ListenerRegistration = db.collection("requests")
            .whereEqualTo("to", myUid).whereEqualTo("status", "pending")
            .addSnapshotListener { s, e ->
                if (e != null) { trySend(emptyList()); return@addSnapshotListener }
                trySend(s?.documents?.mapNotNull { d ->
                    d.toObject(FriendRequest::class.java)?.copy(id = d.id)
                } ?: emptyList())
            }
        awaitClose { l.remove() }
    }

    suspend fun acceptRequest(myUid: String, req: FriendRequest) {
        val batch = db.batch()
        batch.update(db.collection("requests").document(req.id), "status", "accepted")
        batch.set(db.collection("users").document(myUid).collection("friends").document(req.from),
            mapOf("since" to System.currentTimeMillis()))
        batch.set(db.collection("users").document(req.from).collection("friends").document(myUid),
            mapOf("since" to System.currentTimeMillis()))
        batch.commit().await()
    }

    suspend fun declineRequest(req: FriendRequest) {
        db.collection("requests").document(req.id)
            .update(mapOf("status" to "declined", "declinedAt" to System.currentTimeMillis())).await()
    }

    /** حظر: بيمسح الصداقة من الطرفين ويمنع أي طلب جديد منه */
    suspend fun block(myUid: String, otherUid: String, name: String = "") {
        val batch = db.batch()
        batch.set(db.collection("users").document(myUid).collection("blocked").document(otherUid),
            mapOf("at" to System.currentTimeMillis(), "name" to name.take(60)))
        batch.delete(db.collection("users").document(myUid).collection("friends").document(otherUid))
        batch.delete(db.collection("users").document(otherUid).collection("friends").document(myUid))
        batch.commit().await()
    }

    /** إبلاغ عن مستخدم: بيتسجل للأدمن بس (القراية ممنوعة على أي حد من التطبيق) */
    suspend fun report(myUid: String, targetUid: String, reason: String) {
        db.collection("reports").add(
            mapOf("reporter" to myUid, "target" to targetUid, "reason" to reason.take(100),
                "at" to System.currentTimeMillis())
        ).await()
    }

    /** قائمة الأصحاب: بتتابع مستند كل صاحب (الاسم/الصورة/أونلاين) */
    fun observeFriends(myUid: String): Flow<List<ChatUser>> = callbackFlow {
        val profiles = mutableMapOf<String, ChatUser>()
        val listeners = mutableMapOf<String, ListenerRegistration>()
        val friendsListener = db.collection("users").document(myUid).collection("friends")
            .addSnapshotListener { s, e ->
                if (e != null) return@addSnapshotListener
                val ids = s?.documents?.map { it.id }?.toSet() ?: emptySet()
                (listeners.keys - ids).toList().forEach { listeners.remove(it)?.remove(); profiles.remove(it) }
                if (ids.isEmpty()) trySend(emptyList())
                ids.filter { it !in listeners }.forEach { id ->
                    listeners[id] = db.collection("users").document(id).addSnapshotListener { d, err ->
                        if (err != null) return@addSnapshotListener
                        d?.toObject(ChatUser::class.java)?.let { profiles[id] = it }
                        trySend(profiles.values.sortedBy { it.displayName.lowercase() })
                    }
                }
            }
        awaitClose { friendsListener.remove(); listeners.values.forEach { it.remove() } }
    }

    /** المستخدمين القدام: كل شخص عنده معاه شات بيتحول لصاحب (مرة واحدة عند الدخول) */
    suspend fun migrateExistingChats(myUid: String) {
        try {
            val chats = db.collection("chats").whereArrayContains("participants", myUid).get().await()
            for (c in chats.documents) {
                @Suppress("UNCHECKED_CAST")
                val other = (c.get("participants") as? List<String>)?.firstOrNull { it != myUid } ?: continue
                val mine = db.collection("users").document(myUid).collection("friends").document(other)
                if (mine.get().await().exists()) continue
                val blocked = db.collection("users").document(myUid).collection("blocked").document(other).get().await()
                if (blocked.exists()) continue
                val batch = db.batch()
                batch.set(mine, mapOf("since" to System.currentTimeMillis(), "legacy" to true))
                batch.set(db.collection("users").document(other).collection("friends").document(myUid),
                    mapOf("since" to System.currentTimeMillis(), "legacy" to true))
                batch.commit().await()
            }
        } catch (e: Exception) { e.printStackTrace() }
    }

    /** تثبيت رسالة في الجروب العام (الأدمن بس، والقواعد بتمنع أي حد تاني) */
    suspend fun pinGlobalMessage(messageId: String, text: String, senderName: String) {
        db.collection("groups").document("global_group").set(
            mapOf("pinned" to mapOf("messageId" to messageId, "text" to text.take(300),
                "senderName" to senderName, "pinnedAt" to System.currentTimeMillis())),
            SetOptions.merge()
        ).await()
    }

    suspend fun unpinGlobalMessage() {
        db.collection("groups").document("global_group")
            .update("pinned", com.google.firebase.firestore.FieldValue.delete()).await()
    }

    fun observePinned(): Flow<Map<String, Any?>?> = callbackFlow {
        val l = db.collection("groups").document("global_group").addSnapshotListener { s, e ->
            if (e != null) return@addSnapshotListener
            @Suppress("UNCHECKED_CAST")
            trySend(s?.get("pinned") as? Map<String, Any?>)
        }
        awaitClose { l.remove() }
    }
}
