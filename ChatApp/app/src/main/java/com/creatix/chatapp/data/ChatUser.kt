package com.creatix.chatapp.data

data class ChatUser(
    val uid: String = "",
    val displayName: String = "",
    val email: String = "",
    val photoUrl: String = "",
    val bio: String = "",
    val online: Boolean = false,
    val lastSeen: Long = 0L,
    val fcmToken: String = "",
    val username: String = "",
    /** بيتحط true مرة واحدة وقت التسجيل (للعدّاد meta/stats) */
    val counted: Boolean = false,
    /** إعدادات الخصوصية (التطبيق عند الطرف التاني بيحترمها) */
    val hideOnline: Boolean = false,
    /** مخبّي آخر ظهور: التطبيق عند الطرف التاني بيحترمها ومابيعرضش آخر ظهوره */
    val hideLastSeen: Boolean = false,
    val noReadReceipts: Boolean = false,
    val hidePhoto: Boolean = false,
    val noGroupAdds: Boolean = false
)
