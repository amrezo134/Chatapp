package com.creatix.chatapp.util

import android.content.Context
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/**
 * حماية الدخول بكود: لو اتفعّلت، أي دخول من جهاز جديد بيطلب كود من ٦ أرقام بيوصل لتطبيق رَسْل بريد.
 * العلامة محفوظة في users/{uid}.codeLogin (من غير قواعد جديدة)، والأجهزة الموثوقة محفوظة على الجهاز نفسه.
 * ملاحظة أمان: التحقق بيتم جوه التطبيق (مفيش سيرفر)، فده بيحمي من حد عارف الباسورد بس مش معاه تطبيق الإيميل.
 */
object LoginGuard {
    private const val PREFS = "login_guard"
    private const val TTL_MS = 10 * 60 * 1000L
    private const val MAX_TRIES = 5

    private var code = ""
    private var expires = 0L
    private var tries = 0

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun isTrusted(c: Context, uid: String) = prefs(c).getBoolean("trusted_$uid", false)
    fun setTrusted(c: Context, uid: String, v: Boolean) = prefs(c).edit().putBoolean("trusted_$uid", v).apply()

    private suspend fun userDoc(uid: String) = FirebaseFirestore.getInstance().collection("users").document(uid).get().await()

    suspend fun isEnabled(uid: String): Boolean = userDoc(uid).getBoolean("codeLogin") == true

    /** هل الحساب عامل رمز PIN في تطبيق رَسْل بريد (المفتاح العام متسجل)؟ */
    suspend fun hasMailPin(uid: String): Boolean =
        !userDoc(uid).getString("mailPub").isNullOrBlank()

    /** حساب جديد لسه ما اتفعّلش بكود (لازم يتفعّل قبل أي استخدام). */
    suspend fun markPending(uid: String) {
        FirebaseFirestore.getInstance().collection("users").document(uid).set(mapOf("pendingVerify" to true), SetOptions.merge()).await()
    }

    private suspend fun clearPending(uid: String) {
        FirebaseFirestore.getInstance().collection("users").document(uid).set(mapOf("pendingVerify" to false), SetOptions.merge()).await()
    }

    /** null = مفيش حاجة مطلوبة، غير كده سبب الكود. بيرمي Exception لو مقدرناش نقرا الإعداد (نقفل بدل ما نسمح). */
    suspend fun reasonForCode(c: Context, uid: String): String? {
        val d = userDoc(uid)
        if (d.getBoolean("pendingVerify") == true) return "تفعيل الحساب"
        // الحماية بخطوتين إجبارية: أي حساب لسه ما فعّلهاش لازم يعدي بكود مرة واحدة
        if (d.getBoolean("codeLogin") != true) return "تفعيل حماية الدخول"
        if (!isTrusted(c, uid)) return "دخول من جهاز جديد"
        return null
    }

    /** بعد كود صح لحساب جديد: نشيل علامة "مستني التفعيل". */
    suspend fun finishVerify(uid: String) { try { clearPending(uid) } catch (_: Exception) { } }

    suspend fun setEnabled(c: Context, uid: String, on: Boolean) {
        FirebaseFirestore.getInstance().collection("users").document(uid)
            .set(mapOf("codeLogin" to on), SetOptions.merge()).await()
        setTrusted(c, uid, on)
    }

    /** بيعمل كود جديد ويكتبه في صندوق رَسْل بريد بتاع الحساب (مشفر بمفتاح الميل لو الحساب عامل PIN للميل). */
    suspend fun issue(uid: String, purpose: String = "دخول من جهاز جديد") {
        val n = SecureRandom().nextInt(1_000_000)
        code = "%06d".format(n); expires = System.currentTimeMillis() + TTL_MS; tries = 0
        val fields = mutableMapOf<String, Any>("purpose" to purpose, "from" to "Chatapp", "at" to System.currentTimeMillis(), "used" to false)
        val col = FirebaseFirestore.getInstance().collection("mail").document(uid).collection("inbox")
        val pub = try { userDoc(uid).getString("mailPub") } catch (_: Exception) { null }
        if (!pub.isNullOrBlank()) {
            try {
                fields["ct"] = encryptForMailbox(pub, code)
                col.add(fields).await()
                return
            } catch (_: Exception) {
                // القواعد لسه ما اتنشرتش أو التشفير فشل: نكتب عادي عشان محدش يتقفل بره
            }
        }
        fields["code"] = code
        col.add(fields).await()
    }

    /** تشفير الكود بالمفتاح العام للميل (RSA-OAEP): تطبيق رَسْل بريد بس هو اللي يفكها بالـ PIN. */
    private fun encryptForMailbox(pubB64: String, plain: String): String {
        val spec = java.security.spec.X509EncodedKeySpec(android.util.Base64.decode(pubB64, android.util.Base64.NO_WRAP))
        val pub = java.security.KeyFactory.getInstance("RSA").generatePublic(spec)
        val cipher = javax.crypto.Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, pub)
        return android.util.Base64.encodeToString(cipher.doFinal(plain.toByteArray(Charsets.UTF_8)), android.util.Base64.NO_WRAP)
    }

    /** null = صح، غير كده رسالة الخطأ. */
    fun check(c: Context, uid: String, input: String): String? {
        if (code.isBlank()) return I18n.s(R.string.request_new_code)
        if (System.currentTimeMillis() > expires) { code = ""; return I18n.s(R.string.code_expired_10_minutes_request_new_one) }
        if (tries >= MAX_TRIES) { code = ""; return I18n.s(R.string.too_many_tries_request_new_code) }
        if (input.trim() != code) { tries++; return I18n.s(R.string.wrong_code) }
        code = ""
        setTrusted(c, uid, true)
        return null
    }
}
