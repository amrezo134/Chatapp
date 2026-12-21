package com.creatix.chatapp.data

import android.content.Context

/**
 * آخر ٥ إيموجي استخدمهم المستخدم جوه المحرر، الأحدث الأول، ومحفوظين على الجهاز
 * عشان يفضلوا موجودين بعد ما يقفل التطبيق. لو لسه استخدم أقل من ٥ بنكمّلهم
 * بإيموجي افتراضية.
 */
object EditorEmojiStore {
    private const val PREFS = "editor_emoji_prefs"
    private const val KEY = "recent_editor_emojis"
    private const val SEP = "\u0001"
    const val LIMIT = 5
    private val DEFAULTS = listOf("😀", "😂", "❤️", "👍", "🔥")

    fun recent(context: Context): List<String> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "").orEmpty()
        val saved = raw.split(SEP).filter { it.isNotBlank() }
        val out = saved.take(LIMIT).toMutableList()
        for (d in DEFAULTS) {
            if (out.size >= LIMIT) break
            if (d !in out) out.add(d)
        }
        return out
    }

    /** بيحط الإيموجي في أول القايمة وبيشيل التكرار، وبيرجّع القايمة الجديدة */
    fun push(context: Context, emoji: String): List<String> {
        if (emoji.isBlank()) return recent(context)
        val out = (listOf(emoji) + recent(context).filter { it != emoji }).take(LIMIT)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, out.joinToString(SEP)).apply()
        return out
    }
}
