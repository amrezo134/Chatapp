package com.creatix.chatapp.ui

import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * التحقق من كلمات الاسترجاع بتاعة بريد رَسْل (12 كلمة) من جوه Chatapp.
 *
 * التطبيق بيقرا users/{uid}.mailPrivEnc (المستخدم يقدر يقرا مستنده)، وبيجرّب يفك تشفير
 * مفتاح الميل بالكلمات. لو التاج (GCM tag) طلع صح، يبقى الكلمات صح.
 * مفتاح الميل اللي بيتفك مش بيتحفظ ولا بيتستخدم في أي حاجة — بيتشال من الذاكرة فورًا.
 *
 * نفس المعاملات اللي في تطبيق بريد رَسْل: PBKDF2WithHmacSHA256، 100 ألف دورة، مفتاح 256،
 * AES/GCM/NoPadding، الـ blob = base64(salt 16 + iv 12 + ciphertext).
 */
object MailPhrase {
    private const val ITERATIONS = 100_000

    private fun doc(uid: String) = FirebaseFirestore.getInstance().collection("users").document(uid)

    /** هل الحساب ده عنده كلمات استرجاع من بريد رَسْل أصلًا؟ */
    suspend fun available(uid: String): Boolean = try {
        !doc(uid).get().await().getString("mailPrivEnc").isNullOrBlank()
    } catch (e: Exception) {
        false
    }

    suspend fun verify(uid: String, phrase: String): Boolean = try {
        val blob = doc(uid).get().await().getString("mailPrivEnc")
        if (blob.isNullOrBlank()) false else {
            val raw = android.util.Base64.decode(blob, android.util.Base64.NO_WRAP)
            if (raw.size < 16 + 12 + 16) false else {
                val salt = raw.copyOfRange(0, 16)
                val iv = raw.copyOfRange(16, 28)
                val ct = raw.copyOfRange(28, raw.size)
                val spec = PBEKeySpec(
                    LockRecovery.normalize(phrase).toCharArray(), salt, ITERATIONS, 256
                )
                val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
                // لو التاج غلط بيرمي AEADBadTagException، وده اللي بنعتمد عليه
                cipher.doFinal(ct)
                true
            }
        }
    } catch (e: Exception) {
        false
    }
}
