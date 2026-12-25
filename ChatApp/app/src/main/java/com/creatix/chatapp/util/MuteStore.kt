package com.creatix.chatapp.util

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * كتم المحادثات: محفوظ على الجهاز بس (من غير أي قراءة أو كتابة على السيرفر).
 * المفاتيح: "u:<uid>" لشخص، "g:global_group" للجروب العام، "g:cg_<id>" لجروب خاص.
 */
object MuteStore {
    private const val PREFS = "mute_prefs"
    private const val KEY = "muted"
    private var loaded = false

    var muted by mutableStateOf<Set<String>>(emptySet())
        private set

    private fun ensure(context: Context) {
        if (loaded) return
        muted = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY, emptySet())?.toSet() ?: emptySet()
        loaded = true
    }

    fun isMuted(context: Context, key: String): Boolean {
        ensure(context); return key in muted
    }

    fun setMuted(context: Context, key: String, value: Boolean) {
        ensure(context)
        muted = if (value) muted + key else muted - key
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putStringSet(KEY, muted).apply()
    }

    fun userKey(uid: String) = "u:$uid"
    fun groupKey(topic: String) = "g:$topic"
}
