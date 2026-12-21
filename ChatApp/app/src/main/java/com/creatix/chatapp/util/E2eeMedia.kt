package com.creatix.chatapp.util

import android.content.Context
import android.net.Uri
import com.creatix.chatapp.data.local.ChatDatabase
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * تشفير المرفقات (صور، فيديو، صوت، ملفات) في التشفير التجريبي.
 * الملف بيتشفّر قبل الرفع (AES-256-GCM بمفتاح الشات). الرابط بيتحط في آخره علامة:
 *  - شات خاص:  #e1|<مفتاح عام المرسل>|<مفتاح عام المستقبل>
 *  - جروب:     #eg<نسخة المفتاح>
 * التليفون اللي بيستقبل بينزّل الملف ويفكه ويحفظه في filesDir/e2ee_media، ويحط مسار الملف مكان الرابط.
 */
object E2eeMedia {
    private val http = OkHttpClient()
    private val inProgress = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    class Plan(val tag: String, val encrypt: (ByteArray) -> ByteArray)

    private fun aes(k: ByteArray, mode: Int, iv: ByteArray) =
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, SecretKeySpec(k, "AES"), GCMParameterSpec(128, iv)) }

    private fun encWith(k: ByteArray): (ByteArray) -> ByteArray = { plain ->
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        iv + aes(k, Cipher.ENCRYPT_MODE, iv).doFinal(plain)
    }

    /** خطة تشفير لشات خاص، أو null لو التشفير مش شغال أو الطرف التاني مفيش مفتاح عنده */
    suspend fun planPrivate(c: Context, otherUid: String): Plan? {
        if (!E2ee.enabled(c)) return null
        val other = E2ee.peerPub(c, otherUid) ?: return null
        val me = E2ee.myPub(c) ?: return null
        val k = E2ee.aesKey(c, other).encoded
        return Plan("#e1|$me|$other", encWith(k))
    }

    suspend fun planGroup(c: Context, gid: String): Plan? {
        if (!E2ee.enabled(c)) return null
        val (v, k) = E2eeGroup.prepareSend(c, gid) ?: return null
        return Plan("#eg$v", encWith(k))
    }

    private fun hash(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun fileFor(c: Context, url: String, fileName: String): File {
        val dir = File(c.applicationContext.filesDir, "e2ee_media").apply { mkdirs() }
        val ext = fileName.substringAfterLast('.', "bin").take(8).filter { it.isLetterOrDigit() }.ifBlank { "bin" }
        return File(dir, "${hash(url)}.$ext")
    }

    fun isEncrypted(url: String) = url.contains("#e1|") || url.contains("#eg")

    /** مسار الملف المفكوك لو موجود محليًا، وإلا null */
    fun localUri(c: Context, url: String, fileName: String): String? {
        if (!isEncrypted(url)) return null
        val f = fileFor(c, url, fileName)
        return if (f.exists() && f.length() > 0) Uri.fromFile(f).toString() else null
    }

    /** بيحفظ النسخة الأصلية للمرسل عشان ما ينزّلهاش تاني */
    fun saveLocalCopy(c: Context, taggedUrl: String, fileName: String, plain: ByteArray) {
        try {
            val f = fileFor(c, taggedUrl, fileName)
            f.writeBytes(plain)
            File(f.path + ".url").writeText(taggedUrl)
        } catch (e: Exception) { e.printStackTrace() }
    }

    /** الرابط الأصلي (المشفر) لملف محلي مفكوك، عشان النسخة الاحتياطية تحفظ الرابط مش المسار */
    fun originalUrl(localUri: String): String? = try {
        val f = File(Uri.parse(localUri).path ?: "")
        if (!f.path.contains("/e2ee_media/")) null else File(f.path + ".url").takeIf { it.exists() }?.readText()
    } catch (e: Exception) { null }

    private fun keyFor(c: Context, tag: String, gidForGroup: String?): ByteArray? {
        return if (tag.startsWith("e1|")) {
            val parts = tag.removePrefix("e1|").split("|")
            val me = E2ee.myPub(c)
            val other = if (parts.size == 2 && parts[0] == me) parts[1] else if (parts.size == 2 && parts[1] == me) parts[0] else return null
            E2ee.aesKey(c, other).encoded
        } else if (tag.startsWith("eg") && gidForGroup != null) {
            val v = tag.removePrefix("eg").toIntOrNull() ?: return null
            E2eeGroup.cached(c, gidForGroup, v)
        } else null
    }

    /** بينزّل ويفك تشفير ملف ويحدّث الرسالة في الكاش. gid = معرّف الجروب أو null للشات الخاص */
    suspend fun resolve(c: Context, chatKey: String, id: String, taggedUrl: String, fileName: String, gid: String?) {
        if (!isEncrypted(taggedUrl) || !inProgress.add("$chatKey/$id")) return
        try {
            val f = fileFor(c, taggedUrl, fileName)
            if (!(f.exists() && f.length() > 0)) {
                val base = taggedUrl.substringBefore("#e")
                val tag = "e" + taggedUrl.substringAfter("#e")
                val key = keyFor(c, tag, gid) ?: return
                val raw = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    http.newCall(Request.Builder().url(base).apply { AuthToken.headersFor(base).forEach { (k, v) -> header(k, v) } }.build()).execute().use { r ->
                        if (!r.isSuccessful) null else r.body?.bytes()
                    }
                } ?: return
                val plain = aes(key, Cipher.DECRYPT_MODE, raw.copyOfRange(0, 12)).doFinal(raw.copyOfRange(12, raw.size))
                f.writeBytes(plain)
                File(f.path + ".url").writeText(taggedUrl)
            }
            ChatDatabase.dao()?.updateFileUrl(chatKey, id, Uri.fromFile(f).toString())
        } catch (e: Exception) {
            e.printStackTrace()
        } finally { inProgress.remove("$chatKey/$id") }
    }

    /**
     * بينزّل الملف المشفّر ويفكّه ويرجّع الملف المفكوك جاهز للعرض/الحفظ،
     * أو الملف الموجود لو اتنزّل قبل كده. null معناها إن الفك محتاج مفتاح مش موجود.
     */
    suspend fun fetchToFile(c: Context, taggedUrl: String, fileName: String, gid: String? = null): File? {
        val f = fileFor(c, taggedUrl, fileName)
        if (f.exists() && f.length() > 0) return f
        return try {
            val base = taggedUrl.substringBefore("#e")
            val tag = "e" + taggedUrl.substringAfter("#e")
            val key = keyFor(c, tag, gid) ?: return null
            val raw = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                http.newCall(Request.Builder().url(base).apply { AuthToken.headersFor(base).forEach { (k, v) -> header(k, v) } }.build()).execute().use { r ->
                    if (!r.isSuccessful) null else r.body?.bytes()
                }
            } ?: return null
            if (raw.size <= 12) return null
            val plain = aes(key, Cipher.DECRYPT_MODE, raw.copyOfRange(0, 12)).doFinal(raw.copyOfRange(12, raw.size))
            f.writeBytes(plain)
            File(f.path + ".url").writeText(taggedUrl)
            f
        } catch (e: Exception) { null }
    }

    /** الرابط الأصلي المخزّن جنب ملف محلي، لو الملف نفسه اتشال من التليفون */
    fun originalFor(localPath: String): String? = try {
        File(localPath + ".url").takeIf { it.exists() }?.readText()
    } catch (e: Exception) { null }
}
