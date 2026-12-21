package com.creatix.chatapp.util
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/** رسالة خطأ ودودة بالعربي: مفيش نصوص تقنية ولا أسماء سيرفرات بتظهر للمستخدم. */
fun friendlyError(e: Throwable?, fallback: String = I18n.s(R.string.something_went_wrong_try_again_4)): String {
    var t: Throwable? = e
    while (t != null) {
        val m = (t.message ?: "").lowercase()
        if (t is java.net.UnknownHostException || t is java.net.SocketTimeoutException || t is java.net.ConnectException ||
            t is javax.net.ssl.SSLException || t.javaClass.simpleName.contains("FirebaseNetwork") ||
            m.contains("unable to resolve host") || m.contains("network") || m.contains("timeout") || m.contains("unavailable") || m.contains("failed to connect"))
            return I18n.s(R.string.no_internet_check_connection_try_again)
        t = t.cause
    }
    // السيرفر رفض العملية (Firestore rules): رسالة واضحة بدل الخطأ التقني
    var q: Throwable? = e
    while (q != null) {
        val mm = (q.message ?: "").lowercase()
        if (mm.contains("permission_denied") || mm.contains("permission denied") || mm.contains("insufficient permissions"))
            return I18n.s(R.string.youre_not_allowed_do_in_group_permission)
        q = q.cause
    }
    val msg = e?.message.orEmpty()
    val hasArabic = msg.any { it in '\u0600'..'\u06FF' }
    if (!hasArabic || msg.length >= 160) return fallback
    // في العربي بنسيب رسايلنا زي ما هي
    if (I18n.current() == I18n.AR) return msg
    // في الإنجليزي: بنترجم الرسايل المعروفة، وأي نص عربي تاني بياخد الرسالة العامة
    return arabicServerMessage(msg) ?: fallback
}

/**
 * رسايل السيرفر (الـ Worker) بتيجي عربي، ولو التطبيق إنجليزي مينفعش تظهر عربي.
 * بنطابق الكلمات المفتاحية ونرجّع النص الإنجليزي المقابل، أو null لو مش معروفة.
 */
private fun arabicServerMessage(msg: String): String? = when {
    msg.contains("حجم الملف") || msg.contains("كبير") -> I18n.s(R.string.file_bigger_than_20_mb)
    msg.contains("الحد اليومي") || msg.contains("وصلت للحد") -> I18n.s(R.string.daily_voice_limit_used_up_wait_bit_try)
    msg.contains("كتير") || msg.contains("استنى") || msg.contains("حاول بعد") || msg.contains("جرب بعد") ||
        msg.contains("شوية") -> I18n.s(R.string.sent_too_many_notifications_wait_bit_try)
    msg.contains("مش جاهزة") || msg.contains("الخدمة") -> I18n.s(R.string.voice_isnt_set_up_server_right_now)
    msg.contains("مش مناسب") || msg.contains("مش لائق") -> I18n.s(R.string.if_sticker_isnt_appropriate_report_after_3)
    msg.contains("ملصق") || msg.contains("المكتبة") -> I18n.s(R.string.publishing_failed_try_again)
    msg.contains("الكود") -> I18n.s(R.string.wrong_code)
    msg.contains("الباسورد") || msg.contains("كلمة المرور") -> I18n.s(R.string.wrong_password)
    msg.contains("اليوزرنيم") || msg.contains("اسم المستخدم") -> I18n.s(R.string.username_taken_try_another)
    msg.contains("الحساب") -> I18n.s(R.string.something_went_wrong_try_again_4)
    else -> null
}
