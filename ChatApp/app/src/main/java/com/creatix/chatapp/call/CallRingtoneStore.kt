package com.creatix.chatapp.call

import android.content.Context
import android.media.RingtoneManager
import android.net.Uri
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/**
 * نغمة رنين المكالمات الواردة: محفوظة على الجهاز (مفيش سيرفر ولا فلوس).
 * الافتراضي = نغمة رنين النظام، والمستخدم يقدر يختار أي نغمة من نغمات التليفون.
 */
object CallRingtoneStore {

    private const val PREFS = "call_ringtone"
    private const val KEY = "uri"

    private fun p(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** الرنة الافتراضية بقت نغمة التطبيق نفسه (مدمجة جوه الـAPK)، ولو مش موجودة نرجع لنغمة النظام */
    fun defaultUri(c: Context): Uri {
        val resId = c.resources.getIdentifier("ringtone_chatapp", "raw", c.packageName)
        return if (resId != 0) {
            Uri.parse("android.resource://${c.packageName}/$resId")
        } else {
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        }
    }

    fun uri(c: Context): Uri {
        val saved = p(c).getString(KEY, null) ?: return defaultUri(c)
        return try {
            Uri.parse(saved)
        } catch (e: Exception) {
            defaultUri(c)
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
        if (u.toString().startsWith("android.resource://")) {
            I18n.s(R.string.chatapp_ringtone)
        } else {
            RingtoneManager.getRingtone(c.applicationContext, u)?.getTitle(c.applicationContext) ?: I18n.s(R.string.chatapp_ringtone)
        }
    } catch (e: Exception) {
        I18n.s(R.string.chatapp_ringtone)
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
            } ?: I18n.s(R.string.ringtone)
            title to u
        }
    } catch (e: Exception) {
        emptyList()
    }
}
