package com.creatix.chatapp.call

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log

/**
 * شبكة أمان لوقت الرنة: لما مكالمة واردة تبدأ ترن، بنسجّل منبه بعد نفس مدة الرنة.
 * لو التطبيق نفسه قتل قبل ما وقت الرنة يخلص، المنبه بيصحى، وبيسجّل المكالمة فائتة
 * ويطلع إشعارها — عشان المكالمة الفائتة ما تضيعش لو التطبيق اتقفل.
 *
 * عشان مايحصلش عدّ مزدوج: كل مكالمة ليها مفتاح، وأول واحد بيوصل بيسجّلها (CallOutcomeGuard).
 */
object RingSafety {

    private const val TAG = "RingSafety"

    fun schedule(context: Context, callId: String, peerUid: String, peerName: String, delayMs: Long) {
        if (callId.isBlank() || peerUid.isBlank()) return
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = pending(context, callId, peerUid, peerName)
        val at = System.currentTimeMillis() + delayMs
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                // مش دقيق بالضرورة، وده مقبول: المسار الأساسي جوه التطبيق، وده احتياطي بس
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            } else {
                am.set(AlarmManager.RTC_WAKEUP, at, pi)
            }
        } catch (e: Exception) {
            Log.w(TAG, "schedule failed: ${e.message}")
        }
    }

    fun cancel(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        try {
            am.cancel(pending(context, "", "", ""))
        } catch (e: Exception) {
            Log.w(TAG, "cancel failed: ${e.message}")
        }
    }

    private fun pending(context: Context, callId: String, peerUid: String, peerName: String): PendingIntent {
        val i = Intent(context, RingTimeoutReceiver::class.java).apply {
            putExtra("callId", callId)
            putExtra("peerUid", peerUid)
            putExtra("peerName", peerName)
        }
        return PendingIntent.getBroadcast(
            context, 0, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

/** أول مرة بيوصل فيها إن المكالمة دي خلصت؛ بيمنع تسجيلها مرتين */
object CallOutcomeGuard {
    private fun p(c: Context) = c.applicationContext.getSharedPreferences("call_outcomes", Context.MODE_PRIVATE)

    fun claim(context: Context, callId: String): Boolean {
        if (callId.isBlank()) return true
        val seen = p(context).getString("ids", "").orEmpty()
        val list = seen.split(",").filter { it.isNotBlank() }
        if (list.contains(callId)) return false
        val next = (list + callId).takeLast(60).joinToString(",")
        p(context).edit().putString("ids", next).apply()
        return true
    }
}

/**
 * بيتنادى لما وقت الرنة يخلص والتطبيق مش شغال (أو الرنة فضلت مفتوحة).
 * بيسجّل المكالمة فائتة ويطلع الإشعار، مرة واحدة بس.
 */
class RingTimeoutReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val callId = intent.getStringExtra("callId").orEmpty()
        val peerUid = intent.getStringExtra("peerUid").orEmpty()
        val peerName = intent.getStringExtra("peerName").orEmpty()
        if (peerUid.isBlank()) return
        // لو التطبيق لسه شغال وماسك المكالمة، هو اللي بيتصرف
        if (CallManager.state.value.phase == CallManager.Phase.RINGING ||
            CallManager.state.value.phase == CallManager.Phase.CONNECTED
        ) return
        if (!CallOutcomeGuard.claim(context, callId)) return
        try {
            CallLog.add(
                context,
                CallLog.Entry(peerName, video = false, incoming = true, outcome = "missed",
                    at = System.currentTimeMillis(), durationSec = 0L, peerUid = peerUid)
            )
        } catch (e: Exception) {
            Log.w("RingTimeout", "log failed: ${e.message}")
        }
        MissedCallNotifier.show(context, peerUid, peerName)
        CallNotifications.cancel(context)
    }
}
