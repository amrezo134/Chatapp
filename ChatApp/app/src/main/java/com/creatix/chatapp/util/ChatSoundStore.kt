package com.creatix.chatapp.util

import android.content.Context
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/** صوت إشعار كل محادثة: محفوظ على الجهاز. 0 = عادي، 1 = رنين، 2 = منبه، 3 = صامت (اهتزاز بس) */
object ChatSoundStore {
    private fun p(c: Context) = c.applicationContext.getSharedPreferences("chat_sounds", Context.MODE_PRIVATE)
    fun get(c: Context, key: String): Int = p(c).getInt(key, 0)
    fun set(c: Context, key: String, v: Int) { p(c).edit().putInt(key, v).apply() }
    fun label(v: Int) = when (v) { 1 -> I18n.s(R.string.ringtone_3); 2 -> I18n.s(R.string.alarm); 3 -> I18n.s(R.string.silent_vibrate); else -> I18n.s(R.string.normal) }
}
