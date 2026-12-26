package com.creatix.chatapp.util

import android.content.Context
import android.util.Base64
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/**
 * تشفير تجريبي (E2EE) للرسايل النصية في الشات الخاص بس.
 * كل حساب ليه زوج مفاتيح EC (P-256) على الجهاز. المفتاح العام بيتنشر في users/{uid}/keys/pub.
 * المفتاح المشترك = ECDH بين مفتاحي الخاص ومفتاح العام للطرف التاني، والتشفير AES-256-GCM.
 * شكل الرسالة على السيرفر: enc1:<مفتاح عام للمرسل>:<مفتاح عام للمستقبل>:<iv+نص مشفر>
 *
 * المفتاح الخاص ومفاتيح الجروبات بيتخزنوا مشفّرين بمفتاح في Android Keystore (شوف [SecureStore]).
 */
object E2ee {
    @Volatile var appContext: Context? = null
    private const val PREFS = "e2ee_prefs"
    const val PREFIX = "enc1:"
    /** تكرارات اشتقاق مفتاح النسخة الاحتياطية من كلمة السر (كانت 120 ألف) */
    const val KDF_ITERATIONS = 600_000
    /** التكرارات القديمة: بنجربها لو النسخة اتعملت قبل التحديث */
    private const val KDF_ITERATIONS_OLD = 120_000
    // نص متغير مش ثابت: بيتقرأ بلغة الجهاز وقت الاستخدام
    val LOCKED_TEXT: String get() = I18n.s(R.string.encrypted_message_key_isnt_phone)

    internal fun p(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    internal fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    internal fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)

    /**
     * حالة المفتاح الخاص:
     * 0 = مش موجود، 1 = موجود ومقروء، 2 = موجود بس مش قادرين نفكه (مفتاح الـ Keystore ضاع)
     */
    internal fun privState(c: Context): Int {
        val prefs = p(c)
        if (!prefs.contains("priv")) return 0
        return if (SecureStore.get(prefs, "priv") != null) 1 else 2
    }

    internal fun privB64(c: Context): String? = SecureStore.get(p(c), "priv")

    private fun putPriv(c: Context, value: String) = SecureStore.put(p(c), "priv", value)

    fun enabled(c: Context) = p(c).getBoolean("enabled", false) && privState(c) == 1
    fun setEnabled(c: Context, v: Boolean) { p(c).edit().putBoolean("enabled", v).apply() }
    fun myPub(c: Context): String? = p(c).getString("pub", null)

    fun ensureKeys(c: Context) {
        // لو المفتاح موجود بس مش مقروء منسيبوش يتكتب فوقه بمفتاح جديد بالغلط
        if (privState(c) != 0) return
        val kp = KeyPairGenerator.getInstance("EC").apply { initialize(java.security.spec.ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        putPriv(c, b64(kp.private.encoded))
        p(c).edit().putString("pub", b64(kp.public.encoded)).apply()
    }

    suspend fun publish(c: Context, uid: String) {
        val pub = myPub(c) ?: return
        FirebaseFirestore.getInstance().collection("users").document(uid).collection("keys").document("pub")
            .set(mapOf("pub" to pub)).await()
    }

    /** المفتاح العام للطرف التاني (من الكاش أو السيرفر). null لو مش مفعّل التشفير عنده */
    suspend fun peerPub(c: Context, uid: String): String? {
        p(c).getString("peer_$uid", null)?.let { return it }
        return try {
            val d = FirebaseFirestore.getInstance().collection("users").document(uid).collection("keys").document("pub").get().await()
            d.getString("pub")?.also { p(c).edit().putString("peer_$uid", it).apply() }
        } catch (e: Exception) { null }
    }

    /** المفتاح العام للطرف التاني من الكاش بس، من غير شبكة (لازم للتحقق في مسار الإشعارات) */
    fun cachedPeerPub(c: Context, uid: String): String? = p(c).getString("peer_$uid", null)

    internal fun aesKey(c: Context, otherPubB64: String): SecretKeySpec {
        val kf = KeyFactory.getInstance("EC")
        val priv = kf.generatePrivate(PKCS8EncodedKeySpec(unb64(privB64(c)!!)))
        val pub = kf.generatePublic(X509EncodedKeySpec(unb64(otherPubB64)))
        val ka = KeyAgreement.getInstance("ECDH").apply { init(priv); doPhase(pub, true) }
        return SecretKeySpec(MessageDigest.getInstance("SHA-256").digest(ka.generateSecret()), "AES")
    }

    fun encrypt(c: Context, peerPubB64: String, plain: String): String {
        val me = myPub(c)!!
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, aesKey(c, peerPubB64), GCMParameterSpec(128, iv)) }
        return PREFIX + me + ":" + peerPubB64 + ":" + b64(iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8)))
    }

    /** بيفك التشفير لو الرسالة مشفرة، وإلا بيرجّع النص زي ما هو */
    fun decryptIfNeeded(text: String): String {
        if (!text.startsWith(PREFIX)) return text
        val c = appContext ?: return LOCKED_TEXT
        return try {
            val parts = text.removePrefix(PREFIX).split(":")
            if (parts.size != 3 || privB64(c) == null) return LOCKED_TEXT
            val me = myPub(c)
            val other = if (parts[0] == me) parts[1] else if (parts[1] == me) parts[0] else return LOCKED_TEXT
            val raw = unb64(parts[2])
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, aesKey(c, other), GCMParameterSpec(128, raw.copyOfRange(0, 12)))
            }
            String(cipher.doFinal(raw.copyOfRange(12, raw.size)), Charsets.UTF_8)
        } catch (e: Exception) { LOCKED_TEXT }
    }

    // ---- توقيع بمفتاح الهوية: بيتستخدم لتوثيق مين بعت رسالة الجروب ----

    fun signB64(c: Context, data: ByteArray): String? {
        val priv = privB64(c) ?: return null
        return try {
            val key = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(unb64(priv)))
            val s = Signature.getInstance("SHA256withECDSA").apply { initSign(key); update(data) }
            b64(s.sign())
        } catch (e: Exception) { null }
    }

    fun verifyB64(pubB64: String, data: ByteArray, sigB64: String): Boolean = try {
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(unb64(pubB64)))
        Signature.getInstance("SHA256withECDSA").apply { initVerify(key); update(data) }.verify(unb64(sigB64))
    } catch (e: Exception) { false }

    // ---- نسخة احتياطية للمفتاح الخاص بكلمة سر بيختارها المستخدم ----
    private fun pwKey(pw: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val k = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pw.toCharArray(), salt, iterations, 256))
        return SecretKeySpec(k.encoded, "AES")
    }

    suspend fun backup(c: Context, uid: String, password: String) {
        val priv = privB64(c) ?: return
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            .apply { init(Cipher.ENCRYPT_MODE, pwKey(password, salt, KDF_ITERATIONS), GCMParameterSpec(128, iv)) }
        val ct = cipher.doFinal(priv.toByteArray(Charsets.UTF_8))
        FirebaseFirestore.getInstance().collection("users").document(uid).collection("keys").document("backup")
            .set(mapOf("salt" to b64(salt), "iv" to b64(iv), "ct" to b64(ct), "pub" to (myPub(c) ?: ""))).await()
    }

    /** بيرجّع true لو الباسورد صح واتسترجع المفتاح */
    suspend fun restore(c: Context, uid: String, password: String): Boolean {
        val d = FirebaseFirestore.getInstance().collection("users").document(uid).collection("keys").document("backup").get().await()
        val salt = d.getString("salt") ?: return false
        val iv = d.getString("iv") ?: return false
        val ct = d.getString("ct") ?: return false
        val pub = d.getString("pub") ?: return false
        // النسخ الجديدة بـ 600 ألف تكرار، والقديمة بـ 120 ألف: بنجرب الاتنين
        val priv = decryptBackupPayload(password, unb64(salt), unb64(iv), unb64(ct), KDF_ITERATIONS)
            ?: decryptBackupPayload(password, unb64(salt), unb64(iv), unb64(ct), KDF_ITERATIONS_OLD)
            ?: return false
        putPriv(c, priv)
        p(c).edit().putString("pub", pub).putBoolean("enabled", true).apply()
        return true
    }

    private fun decryptBackupPayload(password: String, salt: ByteArray, iv: ByteArray, ct: ByteArray, iterations: Int): String? = try {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            .apply { init(Cipher.DECRYPT_MODE, pwKey(password, salt, iterations), GCMParameterSpec(128, iv)) }
        String(cipher.doFinal(ct), Charsets.UTF_8)
    } catch (e: Exception) { null }

    // ---- تشفير نسخة Drive الاحتياطية: المفتاح مشتق من المفتاح الخاص (بيرجع بكلمة سر نسخة المفتاح) ----
    private val BK_MAGIC = "E2BK1".toByteArray()

    private fun backupKey(c: Context): SecretKeySpec? {
        val priv = privB64(c) ?: return null
        return SecretKeySpec(MessageDigest.getInstance("SHA-256").digest("chatapp-backup-v1".toByteArray() + unb64(priv)), "AES")
    }

    fun isEncryptedBackup(b: ByteArray) = b.size > BK_MAGIC.size + 12 && b.copyOfRange(0, BK_MAGIC.size).contentEquals(BK_MAGIC)

    fun encryptBackup(c: Context, data: ByteArray): ByteArray {
        val k = backupKey(c) ?: return data
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val ci = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, k, GCMParameterSpec(128, iv)) }
        return BK_MAGIC + iv + ci.doFinal(data)
    }

    fun decryptBackup(c: Context, data: ByteArray): ByteArray? {
      return try {
        val k = backupKey(c) ?: return null
        val iv = data.copyOfRange(BK_MAGIC.size, BK_MAGIC.size + 12)
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, iv)) }
            .doFinal(data.copyOfRange(BK_MAGIC.size + 12, data.size))
    } catch (e: Exception) { null }
    }
}
