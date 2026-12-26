package com.creatix.chatapp.util

import java.math.BigInteger
import java.security.MessageDigest

/**
 * بصمة الأمان: 60 رقم بيتحسبوا من مفتاحين الهوية (مفتاحي ومفتاح الطرف التاني).
 * الرقمين بيطلعوا نفس الحاجة على الجهازين، فلو واحد قال الرقم للتاني بصوته أو شافه بعينه
 * وأرقامهم زي بعض، يبقى مفيش حد حاطط مفتاح في النص. ولو الرقم اتغير بعد كده،
 * يبقى مفتاح الطرف اتغير فعلاً ولازم يتأكد تاني.
 *
 * الترتيب بيتحدد بالـ uid مش بالمين بدأ، عشان الطرفين يوصلوا لنفس الرقم.
 * ده رقم بتاعنا (rasl-sn1) ومش متوافق مع أرقام أمان سيجنال نفسها.
 */
object SafetyNumber {
    private const val CONTEXT = "rasl-sn1"
    private const val DIGITS = 60

    /** 60 رقم من غير مسافات */
    fun digits(myUid: String, myPubB64: String, theirUid: String, theirPubB64: String): String {
        val first = if (myUid <= theirUid) myUid to myPubB64 else theirUid to theirPubB64
        val second = if (myUid <= theirUid) theirUid to theirPubB64 else myUid to myPubB64
        val material = StringBuilder()
            .append(CONTEXT).append('|')
            .append(first.first).append('|')
            .append(first.second).append('|')
            .append(second.first).append('|')
            .append(second.second)
            .toString()
        val digest = MessageDigest.getInstance("SHA-512").digest(material.toByteArray(Charsets.UTF_8))
        val n = BigInteger(1, digest.copyOfRange(0, 30)).mod(BigInteger.TEN.pow(DIGITS))
        return n.toString().padStart(DIGITS, '0')
    }

    /** 12 مجموعة، كل واحدة 5 أرقام، أسهل في القراءة بصوت عالي */
    fun groups(digits: String): String = digits.chunked(5).joinToString(" ")
}
