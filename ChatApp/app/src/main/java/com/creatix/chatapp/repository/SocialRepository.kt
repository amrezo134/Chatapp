package com.creatix.chatapp.repository

import com.creatix.chatapp.data.ChatUser
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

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
        if (!USERNAME_REGEX.matches(name)) return "اليوزرنيم 3 لـ 20 حرف: حروف إنجليزي صغيرة وأرقام و _ و . بس"
        return try {
            val ref = db.collection("usernames").document(name)
            if (ref.get().await().exists()) return "اليوزرنيم ده مأخود، جرب غيره"
            val batch = db.batch()
            batch.set(ref, mapOf("uid" to uid, "displayName" to displayName, "photoUrl" to photoUrl))
            batch.set(db.collection("users").document(uid), mapOf("username" to name), SetOptions.merge())
            batch.commit().await()
            null
        } catch (e: Exception) {
            "ما قدرناش نحجز اليوزرنيم (ممكن يكون اتاخد دلوقتي). جرب تاني"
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

    /** يبعت طلب صداقة. بيرجع null لو نجح أو رسالة خطأ */
    suspend fun sendRequest(me: ChatUser, toUid: String): String? {
        if (toUid == me.uid) return "ده حسابك أنت"
        return try {
            val id = "${me.uid}_$toUid"
            val ref = db.collection("requests").document(id)
            val old = ref.get().await()
            val data = mapOf(
                "from" to me.uid, "to" to toUid, "status" to "pending",
                "fromName" to me.displayName, "fromUsername" to me.username, "fromPhoto" to me.photoUrl,
                "createdAt" to System.currentTimeMillis()
            )
            if (old.exists()) {
                when (old.getString("status")) {
                    "pending" -> return "الطلب اتبعت قبل كده وفي انتظار الرد"
                    "accepted" -> return "انتوا أصحاب بالفعل"
                    "declined" -> {
                        val days = (System.currentTimeMillis() - (old.getLong("declinedAt") ?: 0L)) / 86_400_000L
                        if (days < 7) return "الطلب اترفض قريب، تقدر تبعت تاني بعد ${7 - days} يوم"
                    }
                }
            }
            ref.set(data).await()
            null
        } catch (e: Exception) {
            "ما قدرناش نبعت الطلب (ممكن الشخص ده حاظرك)"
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
