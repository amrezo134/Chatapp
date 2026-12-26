package com.creatix.chatapp.util

import android.util.Log
import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.fingerprint.NumericFingerprintGenerator

/**
 * فحص بسيط لمكتبة سيجنال (libsignal): بيولّد هوية جديدة ويطبع بصمة أمان في اللوج.
 *
 * ده فحص إن المكتبة اتحمّلت واشتغلت على الجهاز، ومفيش أي رسالة بتعدي من هنا،
 * ومفيش أي مفتاح بيتخزن أو بيتبعت. لسه مرحلة تجربة.
 */
object LibsignalProbe {
    private const val TAG = "LibsignalProbe"

    /** بيرجّع البصمة اللي طلعت، أو null لو المكتبة مش شغالة */
    fun run(): String? = try {
        val pair = IdentityKeyPair.generate()
        val fingerprint = NumericFingerprintGenerator(5200).createFor(
            2,
            "rasl-probe-a".toByteArray(Charsets.UTF_8),
            pair.publicKey,
            "rasl-probe-b".toByteArray(Charsets.UTF_8),
            pair.publicKey
        )
        val text = fingerprint.displayableFingerprint.displayText
        Log.i(TAG, "libsignal loaded, fingerprint = $text")
        text
    } catch (t: Throwable) {
        Log.e(TAG, "libsignal probe failed", t)
        null
    }
}
