package com.creatix.chatapp.util

import android.content.Context
import android.util.Base64
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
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
 */
object E2ee {
    @Volatile var appContext: Context? = null
    private const val PREFS = "e2ee_prefs"
    const val PREFIX = "enc1:"
    // نص بيظهر مكان الرسالة المشفرة لما المفتاح مش موجود على الجهاز (بيتغير مع اللغة)
    val LOCKED_TEXT: String get() = I18n.s(R.string.encrypted_message_key_isnt_phone)

    internal fun p(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    internal fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    internal fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)

    fun enabled(c: Context) = p(c).getBoolean("enabled", false) && p(c).contains("priv")
    fun setEnabled(c: Context, v: Boolean) { p(c).edit().putBoolean("enabled", v).apply() }
    fun myPub(c: Context): String? = p(c).getString("pub", null)

    fun ensureKeys(c: Context) {
        if (p(c).contains("priv")) return
        val kp = KeyPairGenerator.getInstance("EC").apply { initialize(java.security.spec.ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        p(c).edit().putString("priv", b64(kp.private.encoded)).putString("pub", b64(kp.public.encoded)).apply()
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

    internal fun aesKey(c: Context, otherPubB64: String): SecretKeySpec {
        val kf = KeyFactory.getInstance("EC")
        val priv = kf.generatePrivate(PKCS8EncodedKeySpec(unb64(p(c).getString("priv", "")!!)))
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
            if (parts.size != 3 || !p(c).contains("priv")) return LOCKED_TEXT
            val me = myPub(c)
            val other = if (parts[0] == me) parts[1] else if (parts[1] == me) parts[0] else return LOCKED_TEXT
            val raw = unb64(parts[2])
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, aesKey(c, other), GCMParameterSpec(128, raw.copyOfRange(0, 12)))
            }
            String(cipher.doFinal(raw.copyOfRange(12, raw.size)), Charsets.UTF_8)
        } catch (e: Exception) { LOCKED_TEXT }
    }

    // ---- نسخة احتياطية للمفتاح الخاص بكلمة سر بيختارها المستخدم ----
    private fun pwKey(pw: String, salt: ByteArray): SecretKeySpec {
        val k = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pw.toCharArray(), salt, 120_000, 256))
        return SecretKeySpec(k.encoded, "AES")
    }

    suspend fun backup(c: Context, uid: String, password: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, pwKey(password, salt), GCMParameterSpec(128, iv)) }
        val ct = cipher.doFinal(p(c).getString("priv", "")!!.toByteArray())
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
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, pwKey(password, unb64(salt)), GCMParameterSpec(128, unb64(iv))) }
            val priv = String(cipher.doFinal(unb64(ct)))
            p(c).edit().putString("priv", priv).putString("pub", pub).putBoolean("enabled", true).apply()
            true
        } catch (e: Exception) { false }
    }

    // ---- تشفير نسخة Drive الاحتياطية: المفتاح مشتق من المفتاح الخاص (بيرجع بكلمة سر نسخة المفتاح) ----
    private val BK_MAGIC = "E2BK1".toByteArray()

    private fun backupKey(c: Context): SecretKeySpec? {
        val priv = p(c).getString("priv", null) ?: return null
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
