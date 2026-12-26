import java.io.File
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.MGF1ParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.Properties
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec

/** تخزين محلي بسيط في مجلد المستخدم */
object Store {
    val dir: File = File(System.getProperty("user.home"), ".chatapp-desktop").also { it.mkdirs() }
    private fun propsFile(name: String) = File(dir, name)
    fun load(name: String): Properties = Properties().also { p -> val f = propsFile(name); if (f.exists()) f.inputStream().use { p.load(it) } }
    fun save(name: String, p: Properties) { propsFile(name).outputStream().use { p.store(it, null) } }
    fun cacheFile(key: String) = File(File(dir, "cache").also { it.mkdirs() }, key.replace(Regex("[^A-Za-z0-9_.-]"), "_") + ".json")
    /** بيمسح الكاش والوسائط المفكوكة (الوسائط متخزنة مفكوكة، فلازم تتمسح مع الخروج) */
    fun wipeCache() { File(dir, "cache").deleteRecursively(); File(dir, "media").deleteRecursively() }
}

/** نفس صيغة تشفير الموبايل (enc1) بالظبط: ECDH P-256 + AES-256-GCM، والنسخة الاحتياطية PBKDF2 */
object E2ee {
    const val PREFIX = "enc1:"
    private fun b64(b: ByteArray) = Base64.getEncoder().encodeToString(b)
    private fun unb64(s: String) = Base64.getDecoder().decode(s)
    private var priv: String? = null
    private var pub: String? = null
    private val peerCache = HashMap<String, String>()

    fun load(uid: String) {
        val p = Store.load("e2ee_$uid.properties")
        priv = p.getProperty("priv"); pub = p.getProperty("pub")
    }
    fun enabled() = priv != null && pub != null
    fun lock(uid: String) { priv = null; pub = null; peerCache.clear(); Store.dir.resolve("e2ee_$uid.properties").delete() }

    private fun aesKey(otherPubB64: String): SecretKeySpec {
        val kf = KeyFactory.getInstance("EC")
        val pr = kf.generatePrivate(PKCS8EncodedKeySpec(unb64(priv!!)))
        val pb = kf.generatePublic(X509EncodedKeySpec(unb64(otherPubB64)))
        val ka = KeyAgreement.getInstance("ECDH").apply { init(pr); doPhase(pb, true) }
        return SecretKeySpec(MessageDigest.getInstance("SHA-256").digest(ka.generateSecret()), "AES")
    }

    fun peerPub(uid: String): String? {
        peerCache[uid]?.let { return it }
        return try {
            val d = Fs.get("users/$uid/keys/pub")
            (d?.get("pub") as? String)?.also { peerCache[uid] = it }
        } catch (e: Exception) { null }
    }

    fun encrypt(peerPubB64: String, plain: String): String {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, aesKey(peerPubB64), GCMParameterSpec(128, iv)) }
        return PREFIX + pub + ":" + peerPubB64 + ":" + b64(iv + c.doFinal(plain.toByteArray(Charsets.UTF_8)))
    }

    /** null لو مش قادر يفكها */
    fun decrypt(text: String): String? {
        if (!enabled()) return null
        return try {
            val parts = text.removePrefix(PREFIX).split(":")
            if (parts.size != 3) return null
            val other = if (parts[0] == pub) parts[1] else if (parts[1] == pub) parts[0] else return null
            val raw = unb64(parts[2])
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, aesKey(other), GCMParameterSpec(128, raw.copyOfRange(0, 12))) }
            String(c.doFinal(raw.copyOfRange(12, raw.size)), Charsets.UTF_8)
        } catch (e: Exception) { null }
    }

    /** مفتاح فك تشفير مرفق في شات خاص: العلامة بتبقى e1|مفتاحي|مفتاحه. null لو التشفير مقفول أو مش بتاعي */
    fun mediaKey(tag: String): ByteArray? {
        if (!enabled() || !tag.startsWith("e1|")) return null
        val parts = tag.removePrefix("e1|").split("|")
        if (parts.size != 2) return null
        val other = if (parts[0] == pub) parts[1] else if (parts[1] == pub) parts[0] else return null
        return try { aesKey(other).encoded } catch (e: Exception) { null }
    }

    /** بيفتح التشفير بكلمة سر النسخة الاحتياطية (اللي اتعملت من الموبايل). بيرجّع null لو نجح أو رسالة خطأ */
    fun unlock(uid: String, password: String): String? {
        val d = try { Fs.get("users/$uid/keys/backup") } catch (e: Exception) { return friendlyError(e) }
            ?: return "مفيش نسخة احتياطية للمفتاح. اعملها من الموبايل الأول (الإعدادات > التشفير > نسخة احتياطية)"
        val salt = d["salt"] as? String; val iv = d["iv"] as? String; val ct = d["ct"] as? String; val pb = d["pub"] as? String
        if (salt == null || iv == null || ct == null || pb == null) return "النسخة الاحتياطية ناقصة"
        val pr = tryUnlock(password, unb64(salt), unb64(iv), unb64(ct), 600_000)
            ?: tryUnlock(password, unb64(salt), unb64(iv), unb64(ct), 120_000)
            ?: return "كلمة سر النسخة الاحتياطية غلط"
        priv = pr; pub = pb; peerCache.clear()
        val p = java.util.Properties(); p.setProperty("priv", pr); p.setProperty("pub", pb)
        Store.save("e2ee_$uid.properties", p)
        null
    }

    /** النسخ الجديدة بـ 600 ألف تكرار، والقديمة بـ 120 ألف */
    private fun tryUnlock(password: String, salt: ByteArray, iv: ByteArray, ct: ByteArray, iterations: Int): String? = try {
        val k = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(password.toCharArray(), salt, iterations, 256))
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, SecretKeySpec(k.encoded, "AES"), GCMParameterSpec(128, iv)) }
        String(c.doFinal(ct))
    } catch (e: Exception) { null }
}

/** تشفير كود التحقق لصندوق Creatix Mail (RSA-OAEP SHA-256) زي الموبايل والويب */
object MailBox {
    fun encryptCode(pubB64: String, code: String): String {
        val key = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(pubB64)))
        val c = Cipher.getInstance("RSA/ECB/OAEPPadding")
        c.init(Cipher.ENCRYPT_MODE, key, OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT))
        return Base64.getEncoder().encodeToString(c.doFinal(code.toByteArray(Charsets.UTF_8)))
    }
}
