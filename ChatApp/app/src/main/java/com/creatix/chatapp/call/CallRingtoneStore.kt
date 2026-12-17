package com.creatix.chatapp.call

import android.content.Context
import android.media.RingtoneManager
import android.net.Uri

/**
 * نغمة رنين المكالمات الواردة: محفوظة على الجهاز (مفيش سيرفر ولا فلوس).
 * الافتراضي = نغمة رنين النظام، والمستخدم يقدر يختار أي نغمة من نغمات التليفون.
 */
object CallRingtoneStore {

    private const val PREFS = "call_ringtone"
    private const val KEY = "uri"

    private fun p(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun defaultUri(): Uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)

    fun uri(c: Context): Uri {
        val saved = p(c).getString(KEY, null) ?: return defaultUri()
        return try {
            Uri.parse(saved)
        } catch (e: Exception) {
            defaultUri()
        }
    }

    fun set(c: Context, uri: Uri) {
        p(c).edit().putString(KEY, uri.toString()).apply()
    }

    fun clear(c: Context) {
        p(c).edit().remove(KEY).apply()
    }

    /** اسم النغمة الحالية لعرضه في الإعدادات */
    fun label(c: Context): String = try {
        val u = uri(c)
        RingtoneManager.getRingtone(c.applicationContext, u)?.getTitle(c.applicationContext)
            ?: "نغمة النظام"
    } catch (e: Exception) {
        "نغمة النظام"
    }

    /** كل نغمات الرنين الموجودة على التليفون (العنوان + اللينك) */
    fun available(c: Context): List<Pair<String, Uri>> = try {
        val rm = RingtoneManager(c.applicationContext)
        rm.setType(RingtoneManager.TYPE_RINGTONE)
        val total = rm.getCursor()?.use { it.count } ?: 0
        (0 until total).mapNotNull { i ->
            val u = rm.getRingtoneUri(i) ?: return@mapNotNull null
            val title = try {
                rm.getRingtone(i)?.getTitle(c.applicationContext)
            } catch (e: Exception) {
                null
            } ?: "نغمة"
            title to u
        }
    } catch (e: Exception) {
        emptyList()
    }
}
