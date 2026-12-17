package com.creatix.chatapp.call

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.creatix.chatapp.R

/** إشعار المكالمة الواردة (شكل مكالمة: رنة + شاشة كاملة لو النظام سمح) */
object CallNotifications {

    private const val CHANNEL_ID = "incoming_calls_channel"
    private const val CHANNEL_NAME = "المكالمات الواردة"
    const val NOTIFICATION_ID = 7712

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                val channel = NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "رنة المكالمات الجاية"
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0, 800, 600, 800, 600, 800)
                    setSound(
                        sound,
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    fun showIncoming(context: Context, channel: String, fromUid: String, fromName: String, video: Boolean) {
        ensureChannel(context)

        val open = CallActivity.incomingIntent(context)
        val fullScreen = PendingIntent.getActivity(
            context, NOTIFICATION_ID, open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // زر "رد": بيفتح شاشة المكالمة وهي بترد على طول
        val answer = PendingIntent.getActivity(
            context, NOTIFICATION_ID + 1, CallActivity.incomingIntent(context, autoAccept = true),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val decline = PendingIntent.getBroadcast(
            context, NOTIFICATION_ID,
            Intent(context, DeclineReceiver::class.java).apply {
                putExtra("peerUid", fromUid)
                putExtra("channel", channel)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = fromName.ifBlank { "مكالمة واردة" }
        val text = if (video) "مكالمة فيديو واردة" else "مكالمة صوتية واردة"

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(fullScreen)
            .setFullScreenIntent(fullScreen, true)
            .addAction(0, "رد", answer)
            .addAction(0, "رفض", decline)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            // إشعارات مش مسموح بيها
        }
        // رنة حقيقية على ستريم الرنين (بتحترم الصامت/الاهتزاز)
        CallRinger.start(context)
    }

    fun cancel(context: Context) {
        // بنوقف الرنة الأول قبل أي حاجة، عشان ما تفضلش شغالة بعد الرد أو الرفض
        CallRinger.stop()
        try {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
        } catch (e: Exception) {
        }
    }

    /** زر "رفض" في الإشعار */
    class DeclineReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            CallManager.decline(context)
            cancel(context)
            CallManager.reset()
        }
    }
}
