package com.creatix.chatapp.data

data class ChatGroup(
    val id: String = "",
    val name: String = "",
    val ownerId: String = "",
    val memberIds: List<String> = emptyList(),
    val adminIds: List<String> = emptyList(),
    val photoUrl: String = "",
    val bio: String = "",
    val lastMessage: String = "",
    val lastTimestamp: Long = 0L,
    /** رسايل مثبتة (لحد 3): id, text, by */
    val pins: List<Map<String, String>> = emptyList(),
    val disappearMs: Long = 0L,
    val disappearSince: Long = 0L,
    val tags: Map<String, String> = emptyMap(),
    val onlyAdminsSend: Boolean = false,
    val inviteCode: String = "",
    val joinApproval: Boolean = true,
    /** اسم المجتمع اللي الجروب تابع له (فاضي = مفيش) */
    val community: String = "",

    // ------- أذونات المجموعة (زي واتساب): كل واحدة "all" أو "admins" -------
    /** مين يقدر يضيف أعضاء جدد — الافتراضي: الجميع */
    val permAddMembers: String = "all",
    /** مين يقدر يشارك كود/رابط الدعوة — الافتراضي: المشرفون فقط */
    val permInviteShare: String = "admins",
    /** مين يقدر يشارك سجل الرسايل القديم — الافتراضي: الجميع */
    val permSendHistory: String = "all",
    /** مين يقدر يعدّل إعدادات المجموعة (الاسم/الصورة/البايو/الأذونات) — الافتراضي: الجميع */
    val permEditSettings: String = "all",
    /** مين يقدر يعيّن أو يشيل مشرفين: "admins" = أي مشرف، "owner" = صاحب المجموعة — الافتراضي: أي مشرف */
    val permAppointAdmins: String = "admins",
    /** وقت انضمام كل عضو (uid -> millis) — بيستخدم في منع قراءة الرسايل القديمة */
    val memberSince: Map<String, Long> = emptyMap()
) {
    fun canAddMembers(uid: String): Boolean = isAdmin(uid) || permAddMembers != "admins"
    fun canShareInvite(uid: String): Boolean = isAdmin(uid) || permInviteShare != "admins"
    fun canEditSettings(uid: String): Boolean = isAdmin(uid) || permEditSettings != "admins"
    fun canAppointAdmins(uid: String): Boolean = isOwner(uid) || (permAppointAdmins != "owner" && isAdmin(uid))
    /** المشرفين بس يبعتوا = onlyAdminsSend، وبنحترم برضه الإذن الجديد لو متخزن */
    fun canSend(uid: String): Boolean = isAdmin(uid) || !onlyAdminsSend

    /** صاحب الجروب هو مشرف دايمًا حتى لو مش موجود صراحة في adminIds */
    fun isAdmin(uid: String): Boolean = uid.isNotBlank() && (uid == ownerId || adminIds.contains(uid))
    fun isOwner(uid: String): Boolean = uid.isNotBlank() && uid == ownerId
}
