package com.creatix.chatapp.util

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/**
 * الملفات اللي بتنزل على التليفون: الفيديو والمستندات والرسايل الصوتية.
 *
 * - الملف بيتحفظ في مجلد التطبيق (filesDir/media) باسم مشتق من الرابط، فبيفضل موجود
 *   بعد ما التطبيق يتقفل، وبيتفتح من جوه التطبيق من غير نت.
 * - التحميل بيبعت التقدّم أول بأول، ولو المستخدم لغى بيتوقف فورًا والملف الناقص بيتشال.
 * - حجم الملف بيتجاب من السيرفر مرة واحدة وبيتحفظ، عشان الزرار يقول الحجم قبل التنزيل.
 */
object DeviceMedia {

    private fun dir(context: Context): File = File(context.filesDir, "media").apply { mkdirs() }

    private fun key(url: String): String =
        MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }

    /** امتداد مقبول للملف من اسمه أو من نوعه */
    private fun extOf(fileName: String, fileType: String): String {
        val fromName = fileName.substringAfterLast('.', "")
        if (fromName.isNotBlank() && fromName.length <= 5) return "." + fromName.lowercase()
        return when (fileType) {
            "video" -> ".mp4"
            "audio" -> ".m4a"
            "image" -> ".jpg"
            else -> ".bin"
        }
    }

    fun fileFor(context: Context, url: String, fileName: String = "", fileType: String = ""): File =
        File(dir(context), key(url) + extOf(fileName, fileType))

    /**
     * المرفقات اللي المستخدم بعتها بتتحفظ على التليفون وبيتحط مسارها المحلي مكان الرابط،
     * فبنعرف نرجّع الملف ده على طول بدل ما نحاول ننزّله كأنه رابط على النت.
     */
    private fun localPathOf(url: String): File? = try {
        when {
            url.startsWith("file://") -> Uri.parse(url).path?.let { File(it) }
            url.startsWith("/") -> File(url)
            else -> null
        }
    } catch (_: Exception) { null }

    /** الملف موجود وكامل على التليفون؟ */
    fun saved(context: Context, url: String, fileName: String = "", fileType: String = ""): File? {
        localPathOf(url)?.let { if (it.exists() && it.length() > 0L) return it }
        val f = fileFor(context, url, fileName, fileType)
        return if (f.exists() && f.length() > 0L) f else null
    }

    // ---- الأحجام ----

    private fun prefs(context: Context) = context.getSharedPreferences("media_sizes", Context.MODE_PRIVATE)

    fun cachedSize(context: Context, url: String): Long = prefs(context).getLong(key(url), 0L)

    private fun saveSize(context: Context, url: String, size: Long) {
        if (size > 0) prefs(context).edit().putLong(key(url), size).apply()
    }

    /** حجم الملف من السيرفر (مرة واحدة، وبعدها من الكاش المحلي) */
    suspend fun remoteSize(context: Context, url: String): Long = withContext(Dispatchers.IO) {
        cachedSize(context, url).takeIf { it > 0 }?.let { return@withContext it }
        try {
            val b = Request.Builder().url(url).head()
            AuthToken.headersFor(url).forEach { (k, v) -> b.header(k, v) }
            okhttp3.OkHttpClient().newCall(b.build()).execute().use { r ->
                val len = r.header("Content-Length")?.toLongOrNull() ?: 0L
                if (len > 0) saveSize(context, url, len)
                len
            }
        } catch (_: Exception) { 0L }
    }

    /** نص الحجم بالعربي: ٤٩ م.ب / ٩٠٠ ك.ب */
    fun sizeLabel(bytes: Long): String = when {
        bytes <= 0L -> ""
        bytes >= 1024L * 1024L -> I18n.s(R.string.mb_value).format(bytes / 1048576.0)
        bytes >= 1024L -> I18n.s(R.string.kb_value).format(bytes / 1024.0)
        else -> I18n.s(R.string.bytes, bytes)
    }

    // ---- التنزيل ----

    /**
     * بينزّل الملف على التليفون وبيبعت التقدّم (0..1). لو الكوروتين اتلغى، التحميل بيقف
     * والملف الناقص بيتشال. بيرجع الملف لو نجح، أو null لو فشل.
     */
    suspend fun download(
        context: Context,
        url: String,
        fileName: String = "",
        fileType: String = "",
        onProgress: (Float) -> Unit = {},
        onError: (String) -> Unit = {}
    ): File? = withContext(Dispatchers.IO) {
        // ١) مسار محلي: لو الملف موجود بنرجعه، ولو اتشال بندوّر على الرابط الأصلي المحفوظ جنبه
        localPathOf(url)?.let { local ->
            if (local.exists() && local.length() > 0L) return@withContext local
            val orig = E2eeMedia.originalFor(local.path)
            if (orig != null) return@withContext download(context, orig, fileName, fileType, onProgress, onError)
            onError(I18n.s(R.string.dl_file_not_on_phone))
            return@withContext null
        }
        // ٢) ملف مشفّر: لازم ينزل ويفك قبل ما يتحفظ، وإلا بيتحفظ مشفّر ومش بيفتح
        if (E2eeMedia.isEncrypted(url)) {
            val f = E2eeMedia.fetchToFile(context, url, fileName)
            if (f != null) onProgress(1f) else onError(I18n.s(R.string.dl_cant_decrypt))
            return@withContext f
        }
        val dest = fileFor(context, url, fileName, fileType)
        if (dest.exists() && dest.length() > 0L) return@withContext dest
        val tmp = File(dest.absolutePath + ".part")
        try {
            val b = Request.Builder().url(url)
            AuthToken.headersFor(url).forEach { (k, v) -> b.header(k, v) }
            okhttp3.OkHttpClient().newCall(b.build()).execute().use { r ->
                if (!r.isSuccessful) {
                    onError(
                        when (r.code) {
                            401, 403 -> I18n.s(R.string.dl_server_refused, r.code)
                            404, 410 -> I18n.s(R.string.dl_not_on_server, r.code)
                            413 -> I18n.s(R.string.dl_too_big)
                            else -> I18n.s(R.string.dl_server_error, r.code)
                        }
                    )
                    return@withContext null
                }
                val total = r.body?.contentLength() ?: -1L
                if (total > 0) saveSize(context, url, total)
                val body = r.body ?: return@withContext null
                tmp.parentFile?.mkdirs()
                var done = 0L
                body.byteStream().use { input ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            done += n
                            if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                        }
                    }
                }
                onProgress(1f)
            }
            if (tmp.length() <= 0L) { tmp.delete(); onError(I18n.s(R.string.dl_empty_file)); return@withContext null }
            if (!tmp.renameTo(dest)) { tmp.copyTo(dest, overwrite = true); tmp.delete() }
            dest
        } catch (e: Exception) {
            tmp.delete()
            // الإلغاء مش خطأ: بنرميه زي ما هو عشان الواجهة تعرف إنه اتلغى
            if (e is kotlinx.coroutines.CancellationException) throw e
            onError(
                if (e is java.io.IOException) I18n.s(R.string.dl_no_network)
                else I18n.s(R.string.dl_failed_detail, e.message ?: e.javaClass.simpleName)
            )
            null
        }
    }

    /** أول فريم من فيديو محفوظ — بيتعرض كصورة مصغّرة قبل التشغيل */
    suspend fun firstFrame(context: Context, file: File): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val r = MediaMetadataRetriever()
            r.setDataSource(context, Uri.fromFile(file))
            val bmp = r.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            r.release()
            bmp
        } catch (_: Exception) { null }
    }
}
