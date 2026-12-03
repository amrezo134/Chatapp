package com.creatix.chatapp.util

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** تثبيت وأرشفة المحادثات: محفوظ على الجهاز بس (من غير أي قراءة أو كتابة على السيرفر). نفس مفاتيح MuteStore. */
class ChatFlagStore(private val prefsName: String) {
    private var loaded = false
    var keys by mutableStateOf<Set<String>>(emptySet())
        private set

    private fun ensure(context: Context) {
        if (loaded) return
        keys = context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .getStringSet("keys", emptySet())?.toSet() ?: emptySet()
        loaded = true
    }

    fun load(context: Context) = ensure(context)

    fun set(context: Context, key: String, value: Boolean) {
        ensure(context)
        keys = if (value) keys + key else keys - key
        context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .edit().putStringSet("keys", keys).apply()
    }
}

object ChatFlags {
    val pinned = ChatFlagStore("pin_prefs")
    val archived = ChatFlagStore("archive_prefs")
    val favorites = ChatFlagStore("fav_prefs")
    val unreadMarks = ChatFlagStore("unread_mark_prefs")
    val locked = ChatFlagStore("lock_prefs")
    /** قوايم مخصصة: العناصر بصيغة "اسم القايمة\u0001مفتاح المحادثة" */
    val lists = ChatFlagStore("lists_prefs")
    fun listNames(): List<String> = lists.keys.map { it.substringBefore('\u0001') }.distinct().sorted()
    fun inList(name: String, key: String) = "$name\u0001$key" in lists.keys

    /** مسودة الرسالة لكل محادثة (على الجهاز) */
    fun draft(context: Context, key: String): String =
        context.applicationContext.getSharedPreferences("draft_prefs", Context.MODE_PRIVATE).getString(key, "") ?: ""
    fun setDraft(context: Context, key: String, text: String) {
        val e = context.applicationContext.getSharedPreferences("draft_prefs", Context.MODE_PRIVATE).edit()
        if (text.isBlank()) e.remove(key) else e.putString(key, text)
        e.apply()
    }
}
