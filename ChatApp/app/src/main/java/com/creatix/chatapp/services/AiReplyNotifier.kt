package com.creatix.chatapp.services

import androidx.compose.ui.graphics.toArgb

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
import com.creatix.chatapp.util.friendlyError
import com.creatix.chatapp.i18n.I18n

/**
 * رد المساعد الذكي بيوصل كإشعار لما شاشة المساعد مش مفتوحة قدامه،
 * زي أي رسالة في أي محادثة تانية. الضغط على الإشعار بيفتح شاشة المساعد.
 */
object AiReplyNotifier {
    private const val CHANNEL_ID = "ai_replies_channel"

    fun notifyReply(context: Context, text: String) {
        val body = text.trim()
        if (body.isBlank()) return
        // شاشة المساعد مفتوحة قدامه: مفيش إشعار، الرد ظاهر في الشاشة أصلًا
        if (com.creatix.chatapp.ui.AppForeground.isForeground &&
            com.creatix.chatapp.ui.AppForeground.activeKey == "ai") return
        try {
            ensureChannel(context)
            val open = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MyFirebaseMessagingService.EXTRA_OPEN_AI, "1")
            }
            val pi = PendingIntent.getActivity(
                context, "ai_reply".hashCode(), open,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(NotifType.smallIcon(NotifType.TEXT))
                .setColor(com.creatix.chatapp.util.AccentPrefs.color.toArgb())
                .setContentTitle(I18n.s(R.string.assistant))
                .setContentText(body.take(160))
                .setStyle(NotificationCompat.BigTextStyle().bigText(body.take(600)))
                .setAutoCancel(true)
                .setContentIntent(pi)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            NotificationManagerCompat.from(context).notify("ai_reply".hashCode(), notification)
        } catch (e: SecurityException) {
            // المستخدم لسه ما ادّاش إذن الإشعارات
        } catch (e: Exception) {
            android.util.Log.w("AI", "ai notification failed: ${friendlyError(e)}")
        }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
                mgr.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        context.getString(com.creatix.chatapp.R.string.channel_ai_replies),
                        NotificationManager.IMPORTANCE_HIGH
                    )
                )
            }
        }
    }
}
