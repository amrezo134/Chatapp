package com.creatix.chatapp.ui

import android.content.Context
import java.security.MessageDigest
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * verifier لكلمات الاسترجاع بتاعة الحساب.
 *
 * الكلمات نفسها هي كلمات بريد رَسْل (12 كلمة) — مش كلمات جديدة.
 * بنتحقق منها مرة واحدة في MailPhrase (بفك تشفير mailPrivEnc)، وبعد كده بنحفظ
 * verifier بس (PBKDF2) عشان الفحص يبقى سريع من غير ما نلمس مفتاح الميل كل مرة.
 * الكلمات نفسها مش بتتخزن في أي مكان.
 */
object LockRecovery {
    private const val PREF = "lock_recovery"
    private const val ITERATIONS = 100_000

    private fun p(c: Context) = c.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun normalize(phrase: String): String =
        phrase.lowercase().trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")

    private fun hash(phrase: String, salt: String): String {
        val spec = PBEKeySpec(phrase.toCharArray(), salt.toByteArray(), ITERATIONS, 256)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun set(c: Context, phrase: String) {
        val salt = java.util.UUID.randomUUID().toString()
        p(c).edit()
            .putString("salt", salt)
            .putString("verifier", hash(normalize(phrase), salt))
            .putBoolean("confirmed", true)
            .commit()
    }

    fun isSet(c: Context) = p(c).getString("verifier", null) != null
    fun confirmed(c: Context) = p(c).getBoolean("confirmed", false)

    fun verify(c: Context, phrase: String): Boolean {
        val s = p(c)
        val verifier = s.getString("verifier", null) ?: return false
        val salt = s.getString("salt", "") ?: ""
        return MessageDigest.isEqual(verifier.toByteArray(), hash(normalize(phrase), salt).toByteArray())
    }

    /**
     * التحقق مع مراعاة إن الكلمات ممكن تكون اتجدّدت في بريد رَسْل.
     * لو الـ verifier المحفوظ بقى قديم، بنتحقق من mailPrivEnc مباشرة، ولو صح بنحدّث الـ verifier.
     */
    suspend fun verifyOrRefresh(c: Context, uid: String, phrase: String): Boolean {
        if (verify(c, phrase)) return true
        if (MailPhrase.verify(uid, phrase)) {
            set(c, phrase)
            return true
        }
        return false
    }

    fun clear(c: Context) { p(c).edit().clear().commit() }
}
