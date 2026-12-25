package com.creatix.chatapp.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log

/**
 * تطبيق رَسْل بريد: الكود بيوصل جواه، فلازم نتأكد إنه متسطب قبل ما نقول للمستخدم
 * "افتح البريد وشوف الكود". لو مش موجود بنوريه زرار ينزّل آخر نسخة من صفحة التحميل.
 */
object MailApp {

    const val PACKAGE = "com.creatix.chatmail"

    /** صفحة آخر نسخة من تطبيق البريد (بتفتح في المتصفح، مش تنزيل صامت) */
    const val DOWNLOAD_URL = "https://github.com/amrezo134/creatix-mail-downloads/releases/latest"

    private const val TAG = "MailApp"

    fun isInstalled(context: Context): Boolean = try {
        context.packageManager.getPackageInfo(PACKAGE, 0)
        true
    } catch (e: Exception) {
        false
    }

    /** بيفتح تطبيق البريد لو متسطب، ولو مش موجود بيفتح صفحة التحميل في المتصفح */
    fun open(context: Context) {
        val ctx = context.applicationContext
        val launch = ctx.packageManager.getLaunchIntentForPackage(PACKAGE)
        try {
            if (launch != null) {
                ctx.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            }
        } catch (e: Exception) {
            Log.w(TAG, "open failed: ${e.message}")
        }
        openDownloadPage(ctx)
    }

    /** زرار التنزيل: بيفتح صفحة آخر نسخة في المتصفح */
    fun openDownloadPage(context: Context) {
        val ctx = context.applicationContext
        try {
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(DOWNLOAD_URL))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            Log.w(TAG, "download page failed: ${e.message}")
        }
    }
}
