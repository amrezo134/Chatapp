package com.creatix.chatapp.data

import com.google.firebase.Timestamp
import com.google.firebase.firestore.Exclude
import com.google.firebase.firestore.ServerTimestamp

data class Message(
    val id: String = "",
    val senderId: String = "",
    val receiverId: String = "",
    val text: String = "",
    val timestamp: Long = System.currentTimeMillis(),
    val seen: Boolean = false,
    val fileUrl: String = "",
    val fileName: String = "",
    val fileType: String = "", // image, video, audio, document, contact, poll, event, sticker
    val durationMs: Long = 0L,          // للصوت والفيديو
    val contactName: String = "",       // لمشاركة جهة اتصال
    val contactPhone: String = "",
    val pollQuestion: String = "",      // للاستطلاع
    val pollOptions: List<String> = emptyList(),
    val pollVotes: Map<String, Int> = emptyMap(), // userId -> optionIndex
    val eventTitle: String = "",        // للمناسبة
    val eventTimestamp: Long = 0L,
    val replyToId: String = "",
    val replyToText: String = "",
    val replyToSenderName: String = "",
    val edited: Boolean = false,
    val deleted: Boolean = false,
    val forwarded: Boolean = false,
    val reactions: Map<String, String> = emptyMap(), // userId -> emoji
    /** مين أكّد إن الرسالة وصلت لجهازه (المستلم بيكتب نفسه هنا) — منها بنعرف علامة «اتسلّمت» */
    val deliveredTo: List<String> = emptyList(),
    /** ينتهي على السيرفر بعد ٣٠ يوم لو الرسالة متسلّمتش (Firestore TTL على الحقل ده). */
    val expireAt: java.util.Date? = null,

    /**
     * وقت السيرفر لحظة تسجيل الرسالة — بيتكتب من Firestore نفسه مش من التليفون، وبنستخدمه
     * في ترتيب الرسايل بس عشان فرق الساعات بين الأجهزة ما يبوظش الترتيب. العرض على الشاشة
     * بيفضل بوقت التليفون (timestamp). بيبقى null في الرسايل القديمة ولو الكتابة لسه pending.
     */
    @get:ServerTimestamp
    val serverTimestamp: Timestamp? = null,

    /** محلي بس (مش بيتكتب في Firestore): الرسالة لسه ماوصلتش للسيرفر، بتظهر بعلامة ساعة */
    @get:Exclude
    val pending: Boolean = false
)

fun chatIdFor(uidA: String, uidB: String): String {
    return if (uidA < uidB) "${uidA}_${uidB}" else "${uidB}_${uidA}"
}

data class ChatPreview(
    val chatId: String = "",
    val otherUser: ChatUser = ChatUser(),
    val lastMessage: String = "",
    val lastTimestamp: Long = 0L,
    val unreadCount: Int = 0
)
