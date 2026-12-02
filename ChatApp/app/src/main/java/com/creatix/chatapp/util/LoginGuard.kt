package com.creatix.chatapp.util

import android.content.Context
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom

/**
 * حماية الدخول بكود: لو اتفعّلت، أي دخول من جهاز جديد بيطلب كود من ٦ أرقام بيوصل لتطبيق Creatix Mail.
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
        if (d.getBoolean("codeLogin") == true && !isTrusted(c, uid)) return "دخول من جهاز جديد"
        return null
    }

    /** بعد كود صح لحساب جديد: نشيل علامة "مستني التفعيل". */
    suspend fun finishVerify(uid: String) { try { clearPending(uid) } catch (_: Exception) { } }

    suspend fun setEnabled(c: Context, uid: String, on: Boolean) {
        FirebaseFirestore.getInstance().collection("users").document(uid)
            .set(mapOf("codeLogin" to on), SetOptions.merge()).await()
        setTrusted(c, uid, on)
    }

    /** بيعمل كود جديد ويكتبه في صندوق Creatix Mail بتاع الحساب. */
    suspend fun issue(uid: String, purpose: String = "دخول من جهاز جديد") {
        val n = SecureRandom().nextInt(1_000_000)
        code = "%06d".format(n); expires = System.currentTimeMillis() + TTL_MS; tries = 0
        FirebaseFirestore.getInstance().collection("mail").document(uid).collection("inbox")
            .add(mapOf("code" to code, "purpose" to purpose, "from" to "Chatapp", "at" to System.currentTimeMillis(), "used" to false))
            .await()
    }

    /** null = صح، غير كده رسالة الخطأ. */
    fun check(c: Context, uid: String, input: String): String? {
        if (code.isBlank()) return "اطلب كود جديد"
        if (System.currentTimeMillis() > expires) { code = ""; return "الكود خلص (١٠ دقايق)، اطلب كود جديد" }
        if (tries >= MAX_TRIES) { code = ""; return "محاولات كتير، اطلب كود جديد" }
        if (input.trim() != code) { tries++; return "الكود غلط" }
        code = ""
        setTrusted(c, uid, true)
        return null
    }
}
