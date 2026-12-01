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
}
