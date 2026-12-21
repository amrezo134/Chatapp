package com.creatix.chatapp.util

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/**
 * بيسجل آخر كراش في ملف على التليفون (من غير إنترنت ومن غير أي خدمة). أول ما التطبيق يفتح تاني
 * بيظهر نص الخطأ مع زرار "نسخ" عشان يتبعت للمطوّر ونعرف السبب بالظبط.
 */
object CrashReporter {
    private fun file(context: Context) = File(context.applicationContext.filesDir, "last_crash.txt")

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val text = "Thread: ${thread.name}\n" + android.util.Log.getStackTraceString(error)
                file(app).writeText(text.take(8000))
            } catch (_: Throwable) { }
            previous?.uncaughtException(thread, error)
        }
    }

    fun showIfAny(activity: Activity) {
        val f = file(activity)
        if (!f.exists()) return
        val text = try { f.readText() } catch (_: Exception) { return }
        if (text.isBlank()) { f.delete(); return }
        val tv = TextView(activity).apply {
            this.text = text
            textSize = 11f
            setTextIsSelectable(true)
            setPadding(32, 24, 32, 24)
        }
        val sv = ScrollView(activity).apply { addView(tv) }
        AlertDialog.Builder(activity)
            .setTitle(I18n.s(R.string.app_crashed_last_time))
            .setView(sv)
            .setPositiveButton(I18n.s(R.string.copy_error)) { _, _ ->
                val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("crash", text))
                Toast.makeText(activity, I18n.s(R.string.copied_send_developer), Toast.LENGTH_LONG).show()
                f.delete()
            }
            .setNegativeButton(I18n.s(R.string.ignore)) { _, _ -> f.delete() }
            .setOnCancelListener { f.delete() }
            .show()
    }
}
