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
    // رسائلنا إحنا بالعربي بنسيبها، أي نص إنجليزي تقني بنبدله بالرسالة العامة
    return if (msg.any { it in '\u0600'..'\u06FF' } && msg.length < 160) msg else fallback
}
