package com.creatix.chatapp.data

/**
 * اقتباس رسالة عند الرد عليها (زي واتساب).
 *
 * مش عاملين عمود جديد في الداتابيز عشان منعملش migration على تاريخ المحادثات الموجود على
 * تليفونه — الاقتباس بيتخزن كأول سطر جوه نص الرسالة نفسها بعلامة ثابتة، والشاشة بتفصله
 * وبتعرضه في مربع صغير فوق الرد، والمساعد كمان بيشوفه في السياق.
 */
object AiQuote {
    private const val MARK = "«اقتباس»"

    fun encode(quoted: String, body: String): String {
        val line = quoted.lineSequence().firstOrNull()?.trim().orEmpty().take(200)
        return "$MARK $line\n\n$body"
    }

    /** بيرجع (نص الاقتباس أو null، نص الرسالة لوحده) */
    fun split(text: String): Pair<String?, String> {
        if (!text.startsWith(MARK)) return null to text
        val rest = text.removePrefix(MARK).trimStart()
        val i = rest.indexOf("\n\n")
        if (i <= 0) return null to text
        return rest.substring(0, i).trim() to rest.substring(i + 2)
    }
}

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
