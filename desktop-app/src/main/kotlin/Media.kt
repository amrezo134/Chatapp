import java.io.File
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** خطأ في الوسائط برسالة عربية واضحة */
class MediaError(msg: String) : Exception(msg)

/**
 * وسائط الشات على الكمبيوتر: بتنزّل الملف بطلب موثّق (توكن الدخول) وبتفك تشفيره لو مشفّر،
 * وبتخزّن النسخة المفكوكة على الجهاز بس. مفيش أي رابط سيرفر بيظهر للمستخدم، وأسماء الملفات المحفوظة محايدة.
 */
object Media {
    private val dir = File(Store.dir, "media").also { it.mkdirs() }
    private val mem = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()

    fun isWorker(url: String) = url.contains("workers.dev/file/")
    fun encrypted(url: String) = url.contains("#e1|") || url.contains("#eg")
    fun isOnce(m: Msg) = m.fileType == "image" && m.fileName.startsWith("once_")

    private fun hash(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
        .joinToString("") { "%02x".format(it) }.take(40)

    private fun fetch(url: String): ByteArray {
        val headers = try { if (isWorker(url)) mapOf("Authorization" to "Bearer " + Auth.token()) else emptyMap() } catch (e: Exception) { throw MediaError("مفيش اتصال بالإنترنت، حاول تاني") }
        val (code, body) = try { Http.bytes("GET", url, null, headers) } catch (e: Exception) { throw MediaError("مفيش اتصال بالإنترنت، حاول تاني") }
        if (code == 404) throw MediaError("الملف مش موجود (ممكن يكون اتمسح)")
        if (code == 401 || code == 403) throw MediaError("مش مسموح بفتح الملف ده")
        if (code !in 200..299) throw MediaError("مش قدرنا ننزّل الملف")
        return body
    }

    /** الملف بعد فك التشفير (أو زي ما هو) */
    fun plainBytes(m: Msg): ByteArray {
        val url = m.fileUrl
        if (url.isEmpty()) throw MediaError("مفيش ملف في الرسالة دي")
        mem[url]?.let { return it }
        val out = if (encrypted(url)) {
            val base = url.substringBefore("#e")
            val tag = "e" + url.substringAfter("#e", "")
            if (tag.startsWith("eg")) throw MediaError("الملف مشفّر بمفتاح جروب، مش مدعوم على الكمبيوتر لسه")
            val key = E2ee.mediaKey(tag)
                ?: throw MediaError(if (!E2ee.enabled()) "الملف مشفّر. افتح التشفير من الزرار الأول" else "الملف مشفّر بمفتاح تاني")
            val raw = fetch(base)
            if (raw.size <= 12) throw MediaError("الملف تالف")
            try {
                val c = Cipher.getInstance("AES/GCM/NoPadding").apply {
                    init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, raw.copyOfRange(0, 12)))
                }
                c.doFinal(raw.copyOfRange(12, raw.size))
            } catch (e: Exception) { throw MediaError("مش قدرنا نفك تشفير الملف") }
        } else fetch(url)
        mem[url] = out
        return out
    }

    /** نوع الملف من أول بايتات (السيرفر بيمسح النوع لو مش آمن) */
    fun mimeOf(b: ByteArray, fileType: String): String {
        fun at(i: Int) = if (i < b.size) b[i].toInt() and 0xFF else -1
        fun str(a: Int, z: Int) = if (b.size < z) "" else String(b, a, z - a, Charsets.ISO_8859_1)
        if (at(0) == 0x89 && str(1, 4) == "PNG") return "image/png"
        if (at(0) == 0xFF && at(1) == 0xD8) return "image/jpeg"
        if (str(0, 3) == "GIF") return "image/gif"
        if (str(0, 4) == "RIFF" && str(8, 12) == "WEBP") return "image/webp"
        if (str(4, 8) == "ftyp") {
            val brand = str(8, 12)
            return when {
                brand.startsWith("qt") -> "video/quicktime"
                Regex("^(heic|heix|mif1)", RegexOption.IGNORE_CASE).containsMatchIn(brand) -> "image/heic"
                Regex("^(M4A|m4a)", RegexOption.IGNORE_CASE).containsMatchIn(brand) && fileType == "audio" -> "audio/mp4"
                else -> "video/mp4"
            }
        }
        if (at(0) == 0x1A && at(1) == 0x45 && at(2) == 0xDF && at(3) == 0xA3) return "video/webm"
        if (str(0, 4) == "OggS") return "audio/ogg"
        if (str(0, 3) == "ID3") return "audio/mpeg"
        if (str(0, 4) == "RIFF" && str(8, 12) == "WAVE") return "audio/wav"
        if (str(0, 4) == "%PDF") return "application/pdf"
        return when (fileType) {
            "image", "sticker" -> "image/jpeg"
            "video" -> "video/mp4"
            "audio" -> "audio/mp4"
            else -> "application/octet-stream"
        }
    }

    fun extFor(mime: String) = when (mime) {
        "image/png" -> "png"; "image/jpeg" -> "jpg"; "image/gif" -> "gif"; "image/webp" -> "webp"
        "image/heic" -> "heic"; "video/mp4" -> "mp4"; "video/webm" -> "webm"; "video/quicktime" -> "mov"
        "audio/mp4" -> "m4a"; "audio/mpeg" -> "mp3"; "audio/ogg" -> "ogg"; "audio/wav" -> "wav"
        "application/pdf" -> "pdf"; else -> "bin"
    }

    /** اسم محايد للملف المحفوظ (من غير اسم السيرفر ولا اسم المُرسِل) */
    fun neutralName(m: Msg, mime: String) = "Chatapp-" + System.currentTimeMillis() + "." + extFor(mime)

    /** بينزّل الملف (ويفك تشفيره) ويرجّع نسخة على الجهاز */
    fun localFile(m: Msg): File {
        val bytes = plainBytes(m)
        val mime = mimeOf(bytes, m.fileType)
        val f = File(dir, hash(m.fileUrl) + "." + extFor(mime))
        if (!f.exists() || f.length().toInt() != bytes.size) f.writeBytes(bytes)
        return f
    }

    /** ملف مؤقت باسم محايد عشان يتفتح بالبرنامج الافتراضي على ويندوز */
    fun tempFile(m: Msg): File {
        val bytes = plainBytes(m)
        val mime = mimeOf(bytes, m.fileType)
        val f = File(System.getProperty("java.io.tmpdir"), neutralName(m, mime))
        f.writeBytes(bytes)
        return f
    }

    fun saveAs(m: Msg, dest: File) {
        val bytes = plainBytes(m)
        dest.writeBytes(bytes)
    }

    fun openExternal(f: File) {
        try { java.awt.Desktop.getDesktop().open(f) } catch (e: Exception) { throw MediaError("مفيش برنامج على الجهاز بيفتح النوع ده") }
    }

    /** صور البروفايل: بتنزّل وتترجع كملف (بالتوكن لو من السيرفر) */
    fun photoFile(url: String): File? = try {
        if (url.isBlank()) null else {
            val bytes = fetch(url)
            val mime = mimeOf(bytes, "image")
            val f = File(dir, "avatar_" + hash(url) + "." + extFor(mime))
            if (!f.exists()) f.writeBytes(bytes)
            f
        }
    } catch (e: Exception) { null }
}
