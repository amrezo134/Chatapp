package com.creatix.chatapp.util

import android.Manifest
import android.app.DownloadManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/**
 * أدوات تحميل الملفات المرسلة (صور / فيديو / مستندات / صوت) لمجلد التنزيلات بتاع الجهاز.
 */

/** اسم عام للملف: مبنستخدمش جزء من رابط السيرفر خالص */
fun fileNameFromUrl(url: String, fallback: String): String = fallback

/** اسم تنزيل محايد: Chatapp-تاريخ.امتداد (الامتداد بس من الاسم الأصلي) */
private fun sanitizeFileName(name: String): String {
    val ext = name.substringAfterLast('.', "").filter { it.isLetterOrDigit() }.take(5).lowercase()
    val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())
    return "RASL-$stamp" + if (ext.isNotEmpty()) ".$ext" else ""
}

/** بينزل الملف فعليًا عن طريق DownloadManager (بيظهر في شريط الإشعارات وفي مجلد "التنزيلات") */
fun downloadFileToDevice(context: Context, url: String, fileName: String) {
    if (url.isBlank()) return
    val safeName = sanitizeFileName(fileName)
    if (url.startsWith("file:")) {
        // ملف محلي (مرفق مفكوك التشفير): ننسخه لمجلد التنزيلات الخاص بالتطبيق
        try {
            val src = java.io.File(Uri.parse(url).path ?: return)
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return
            val dst = java.io.File(dir, safeName)
            src.copyTo(dst, overwrite = true)
            Toast.makeText(context, I18n.s(R.string.saved_in, dst.absolutePath), Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(context, I18n.s(R.string.couldnt_save_file, friendlyError(e)), Toast.LENGTH_SHORT).show()
        }
        return
    }
    try {
        val request = DownloadManager.Request(Uri.parse(url))
            .setTitle(com.creatix.chatapp.i18n.I18n.s(com.creatix.chatapp.R.string.app_name))
            .setDescription(I18n.s(R.string.downloading_file))
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, safeName)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(true)
        com.creatix.chatapp.util.AuthToken.headersFor(url).forEach { (k, v) -> request.addRequestHeader(k, v) }
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        manager.enqueue(request)
        Toast.makeText(context, I18n.s(R.string.downloading_file_downloads), Toast.LENGTH_SHORT).show()
    } catch (e: Exception) {
        Toast.makeText(context, I18n.s(R.string.couldnt_download_file, friendlyError(e)), Toast.LENGTH_SHORT).show()
    }
}

/**
 * Composable helper بيرجعلك دالة download(url, fileName) جاهزة تستخدمها في onClick لأي زرار تحميل.
 * بتطلب صلاحية التخزين تلقائيًا لو الجهاز أندرويد 9 أو أقل (API < 29)، وبعدين تبدأ التحميل.
 */
@Composable
fun rememberFileDownloader(): (String, String) -> Unit {
    val context = LocalContext.current
    var pendingDownload by remember { mutableStateOf<Pair<String, String>?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val pending = pendingDownload
        pendingDownload = null
        if (granted && pending != null) {
            downloadFileToDevice(context, pending.first, pending.second)
        } else if (!granted) {
            Toast.makeText(context, I18n.s(R.string.storage_permission_needed_download_file), Toast.LENGTH_SHORT).show()
        }
    }

    return { url, fileName ->
        val needsPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            pendingDownload = url to fileName
            permissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            downloadFileToDevice(context, url, fileName)
        }
    }
}
