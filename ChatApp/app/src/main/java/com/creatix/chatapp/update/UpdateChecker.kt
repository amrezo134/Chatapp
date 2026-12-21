package com.creatix.chatapp.update

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.creatix.chatapp.config.AppConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/** بيانات أحدث نسخة منشورة على GitHub (بنجيبها من الـ Worker عشان نتجنب حد الـ GitHub). */
data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val size: Long,
    val sha256: String,
    val notes: String
)

/**
 * التحديث من غير Google Play:
 * التطبيق بيسأل الـ Worker عن أحدث Release على GitHub، ولو فيه نسخة أحدث بينزّل الـ APK
 * بمحمّل التحميل بتاع أندرويد وبيفتح مُثبّت النظام. صفر تكلفة، ومفيش مكتبات جديدة.
 *
 * ملاحظة مهمة: أندرويد مش بيسمح بتثبيت صامت. المستخدم لازم يشوف شاشة التثبيت ويضغط تثبيت،
 * وأول مرة لازم يسمح للتطبيق إنه يثبّت ("السماح من المصدر ده").
 */
object UpdateChecker {

    private const val TAG = "UpdateChecker"

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    /** رقم النسخة المثبتة حاليًا على التليفون */
    fun installedVersionCode(context: Context): Int = try {
        val pi = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode.toInt()
        else @Suppress("DEPRECATION") pi.versionCode
    } catch (e: Exception) {
        0
    }

    /** أحدث نسخة من الـ Worker، أو null لو مفيش نت / مفيش تحديث / حصل خطأ. */
    suspend fun checkForUpdate(context: Context): UpdateInfo? = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("${AppConfig.WORKER_BASE_URL}/app/latest")
                .build()
            http.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val raw = resp.body?.string().orEmpty()
                val j = JSONObject(raw)
                val code = j.optInt("versionCode", 0)
                val url = j.optString("apkUrl")
                if (code <= installedVersionCode(context) || url.isBlank()) return@withContext null
                UpdateInfo(
                    versionCode = code,
                    versionName = j.optString("versionName"),
                    apkUrl = url,
                    size = j.optLong("size", 0L),
                    sha256 = j.optString("sha256"),
                    notes = j.optString("notes")
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "check failed: ${e.message}")
            null
        }
    }

    /** هل التليفون سامح للتطبيق ده إنه يثبّت تطبيقات؟ */
    fun canInstall(context: Context): Boolean = try {
        if (Build.VERSION.SDK_INT >= 26) context.packageManager.canRequestPackageInstalls() else true
    } catch (e: Exception) {
        false
    }

    /** بيفتح شاشة الإعدادات بالظبط على مفتاح "السماح من المصدر ده" للتطبيق */
    fun openInstallPermissionSettings(context: Context) {
        try {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Exception) {
                Log.w(TAG, "cannot open install settings")
            }
        }
    }

    private fun fileName(info: UpdateInfo) = "RASL-${info.versionName}.apk"

    /** بيبدأ التحميل بمحمّل التحميل بتاع النظام. بيرجع رقم التحميل أو null لو فشل. */
    fun startDownload(context: Context, info: UpdateInfo): Long? = try {
        cleanupOldApks(context)
        val request = DownloadManager.Request(Uri.parse(info.apkUrl))
            .setTitle(I18n.s(R.string.chatapp_update, info.versionName))
            .setDescription(I18n.s(R.string.downloading_new_version))
            .setMimeType("application/vnd.android.package-archive")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, fileName(info))
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        dm.enqueue(request)
    } catch (e: Exception) {
        Log.e(TAG, "download failed to start", e)
        null
    }

    /** بيستنى التحميل يخلص (بحد أقصى ١٠ دقايق). true لو نجح. */
    suspend fun awaitDownload(context: Context, downloadId: Long): Boolean = withContext(Dispatchers.IO) {
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        repeat(600) {
            val cursor = dm.query(DownloadManager.Query().setFilterById(downloadId))
            try {
                if (cursor != null && cursor.moveToFirst()) {
                    when (cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))) {
                        DownloadManager.STATUS_SUCCESSFUL -> return@withContext true
                        DownloadManager.STATUS_FAILED -> return@withContext false
                    }
                }
            } finally {
                cursor?.close()
            }
            delay(1000)
        }
        false
    }

    fun downloadedFile(context: Context, info: UpdateInfo): File? {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return null
        val f = File(dir, fileName(info))
        return if (f.exists() && f.length() > 0) f else null
    }

    suspend fun sha256Of(file: File): String = withContext(Dispatchers.IO) {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }

    /** بيمسح أي ملفات تحديث قديمة اتزلّت قبل كده، عشان الذاكرة ما تتكومش */
    fun cleanupOldApks(context: Context, keep: File? = null) {
        try {
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return
            dir.listFiles()?.forEach { f ->
                if (f.isFile && (f.name.startsWith("RASL-") || f.name.startsWith("Chatapp-")) && f.name.endsWith(".apk") && f.absolutePath != keep?.absolutePath) {
                    f.delete()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "cleanup failed: ${e.message}")
        }
    }

    /** بيفتح مُثبّت النظام على الملف اللي اتنزّل */
    fun install(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            // بعض أجهزة الأندرويد مش بتفتح ACTION_VIEW على ملف APK، فبنجرب الشكل القديم
            val fallback = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                data = uri
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(fallback)
        }
    }

    fun sizeLabel(bytes: Long): String =
        if (bytes <= 0) "" else I18n.s(R.string.size_mb).format(bytes / 1024.0 / 1024.0)
}
