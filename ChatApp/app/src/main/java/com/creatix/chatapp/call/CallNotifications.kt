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
import com.creatix.chatapp.i18n.I18n

/** إشعار المكالمة الواردة (شكل مكالمة: رنة + شاشة كاملة لو النظام سمح) */
object CallNotifications {

    // قناة جديدة (v2): أندرويد مابيسمحش بتغيير صوت قناة موجودة، فلو استخدمنا القديمة
    // هيفضل يرن مرتين (صوت القناة + رنة التطبيق). القناة دي صامتة والرنة بتاعتنا لوحدها.
    private const val CHANNEL_ID = "incoming_calls_v2"
    private const val OLD_CHANNEL_ID = "incoming_calls_channel"
    const val NOTIFICATION_ID = 7712

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            try {
                // القناة القديمة كانت ليها صوت، وبنتخلص منها عشان مايفضلش يرن مرتين
                manager.deleteNotificationChannel(OLD_CHANNEL_ID)
            } catch (e: Exception) {
                // مش مشكلة لو مش موجودة
            }
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(com.creatix.chatapp.R.string.channel_incoming_calls),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = context.getString(com.creatix.chatapp.R.string.channel_incoming_calls_desc)
                    setSound(null, null)
                    enableVibration(false)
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

        val title = fromName.ifBlank { I18n.s(R.string.incoming_call) }
        val text = if (video) I18n.s(R.string.incoming_video_call) else I18n.s(R.string.incoming_voice_call)

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_rasl_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setSilent(true)
            .setSound(null)
            .setVibrate(null)
            .setDefaults(0)
            .setContentIntent(fullScreen)
            .setFullScreenIntent(fullScreen, true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // شكل مكالمة حقيقي على أندرويد ١٢+: زرا الرد والرفض جايين من CallStyle نفسه
            val caller = androidx.core.app.Person.Builder()
                .setName(title)
                .setImportant(true)
                .build()
            builder.setStyle(
                NotificationCompat.CallStyle.forIncomingCall(caller, decline, answer)
            )
        } else {
            builder.addAction(0, I18n.s(R.string.answer), answer)
                .addAction(0, I18n.s(R.string.decline), decline)
        }
        val notification = builder.build()

        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            // إشعارات مش مسموح بيها
        }
        // رنة حقيقية على ستريم الرنين (بتحترم الصامت/الاهتزاز)
        CallRinger.start(context)
    }

    /** بيشيل الإشعار بس من غير ما يوقف الرنة (شاشة المكالمة بتستخدمه وهي لسه بترن) */
    fun cancelNotificationOnly(context: Context) {
        try {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
        } catch (e: Exception) {
        }
    }

    fun cancel(context: Context) {
        // بنوقف الرنة الأول قبل أي حاجة، عشان ما تفضلش شغالة بعد الرد أو الرفض
        CallRinger.stop()
        cancelNotificationOnly(context)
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
