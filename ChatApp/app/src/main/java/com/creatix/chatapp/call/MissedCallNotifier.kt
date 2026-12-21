package com.creatix.chatapp.call

import com.creatix.chatapp.i18n.I18n
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.creatix.chatapp.MainActivity
import com.creatix.chatapp.R
import com.creatix.chatapp.services.MyFirebaseMessagingService

/**
 * إشعار المكالمات الفائتة: إشعار واحد لكل محادثة بيتحدث بعدّاد، والعدّاد بيتصفّر لما تفتح المحادثة.
 * الإشعار ده جوه نفس مجموعة إشعارات الشات عشان ينزل معاهم في بندل واحد.
 */
object MissedCallNotifier {

    private const val CHANNEL_ID = "missed_calls_v1"

    private fun p(c: Context) = c.applicationContext.getSharedPreferences("missed_calls", Context.MODE_PRIVATE)

    private fun idFor(peerUid: String) = ("missed:" + peerUid).hashCode()

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    I18n.s(R.string.channel_missed_calls),
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = I18n.s(R.string.channel_missed_calls_desc)
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    /** بيتنادى لما مكالمة واردة تنتهي من غير رد */
    fun show(context: Context, peerUid: String, peerName: String) {
        if (peerUid.isBlank()) return
        ensureChannel(context)
        val key = "n_$peerUid"
        val count = p(context).getInt(key, 0) + 1
        p(context).edit().putInt(key, count).apply()

        val open = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MyFirebaseMessagingService.EXTRA_OPEN_CHAT_UID, peerUid)
        }
        val pi = PendingIntent.getActivity(
            context, idFor(peerUid), open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val text = context.resources.getQuantityString(R.plurals.missed_calls, count, count)
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_rasl_notification)
            .setContentTitle(peerName.ifBlank { I18n.s(R.string.app_name) })
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setGroup(MyFirebaseMessagingService.NOTIF_GROUP)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(idFor(peerUid), n)
        } catch (_: SecurityException) { }
    }

    /** بيتنادى لما المستخدم يفتح المحادثة: الإشعار بيتشال والعدّاد بيتصفّر */
    fun clear(context: Context, peerUid: String) {
        if (peerUid.isBlank()) return
        p(context).edit().remove("n_$peerUid").apply()
        try { NotificationManagerCompat.from(context).cancel(idFor(peerUid)) } catch (_: Exception) { }
    }
}
