package com.creatix.chatapp.data

data class AiChatMessage(
    val id: String = System.nanoTime().toString(),
    val text: String = "",
    val isFromUser: Boolean = true,
    val isError: Boolean = false,
    val provider: String? = null,
    val timestamp: Long = System.currentTimeMillis(),
    /** صورة مرفقة (JPEG base64) لرسالة المستخدم الحالية بس، مش بتتخزن */
    val imageBase64: String? = null
)
