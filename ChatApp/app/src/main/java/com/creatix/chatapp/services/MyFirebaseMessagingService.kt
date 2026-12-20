package com.creatix.chatapp.services

import com.creatix.chatapp.util.friendlyError

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import kotlinx.coroutines.launch
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import com.creatix.chatapp.MainActivity
import com.creatix.chatapp.R
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import java.util.concurrent.ConcurrentHashMap
import com.creatix.chatapp.i18n.I18n

/**
 * الخدمة دي بتشتغل لوحدها حتى لو التطبيق مقفول تمامًا،
 * وبتستقبل أي إشعار جاي من Firebase Cloud Messaging.
 */
class MyFirebaseMessagingService : FirebaseMessagingService() {

    companion object {
        const val CHANNEL_ID = "chat_messages_channel"

        /** مفتاح التجميع: كل إشعارات الشات (رسايل ومكالمات فائتة) تحت بندل واحد */
        const val NOTIF_GROUP = "com.creatix.chatapp.chats"

        /** إشعار الملخّص بتاع البندل */
        const val SUMMARY_ID = 7700
        const val EXTRA_OPEN_CHAT_UID = "openChatWithUid"
        const val EXTRA_OPEN_GROUP_KEY = "openGroupKey"
        const val EXTRA_OPEN_AI = "openAiChat"
        private const val EXTRA_SENDER_KEY = "senderKey"

        // بنخزن هنا كل الرسائل اللي لسه معروضة كإشعار لكل شخص،
        // عشان لو جالنا رسالتين من نفس الشخص نجمعهم في إشعار واحد بدل ما يبقوا اتنين
        private val pendingMessages = ConcurrentHashMap<String, MutableList<String>>()

        /** بتتنادى لما المستخدم يفتح المحادثة (بالضغط على الإشعار أو من جوه التطبيق)
         *  عشان نمسح الرسائل المتجمعة ونقفل إشعارها */
        fun clearConversation(context: Context, senderKey: String) {
            if (senderKey.isBlank()) return
            pendingMessages.remove(senderKey)
            NotificationManagerCompat.from(context).cancel(senderKey.hashCode())
            // البندل مايفضلش فاضي ومعلّق في الشريط
            if (pendingMessages.isEmpty()) {
                try { NotificationManagerCompat.from(context).cancel(SUMMARY_ID) } catch (_: Exception) { }
            }
        }

        /**
         * لازم القناة دي تتعمل أول ما التطبيق يفتح (مش بس لما إشعار يوصل وهو فاتح)،
         * عشان لما إشعار notification+data يوصل والتطبيق مقفول، النظام يقدر يعرضه
         * على القناة دي مباشرة من غير ما يشغّل onMessageReceived أصلاً.
         */
        fun ensureNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(com.creatix.chatapp.R.string.channel_messages),
                    NotificationManager.IMPORTANCE_HIGH
                )
                manager.createNotificationChannel(channel)
                val attrs = android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION).build()
                listOf(
                    Triple("chat_snd_1", context.getString(com.creatix.chatapp.R.string.channel_messages_ringtone), android.media.RingtoneManager.TYPE_RINGTONE),
                    Triple("chat_snd_2", context.getString(com.creatix.chatapp.R.string.channel_messages_alarm), android.media.RingtoneManager.TYPE_ALARM),
                    Triple("chat_snd_3", context.getString(com.creatix.chatapp.R.string.channel_messages_silent), -1)
                ).forEach { (id, name, type) ->
                    val ch = NotificationChannel(id, name, NotificationManager.IMPORTANCE_HIGH)
                    if (type == -1) { ch.setSound(null, null); ch.enableVibration(true) }
                    else ch.setSound(android.media.RingtoneManager.getDefaultUri(type), attrs)
                    manager.createNotificationChannel(ch)
                }
            }
        }
        /**
         * اشتراك الجروب العام في الـ topic. بيتنادى مع كل فتح للتطبيق ومع تجديد التوكن،
         * فلو أول اشتراك فشل (مفيش نت مثلًا) بيتظبط في الفتحة اللي بعدها.
         * ولو فشل بنسجله في debug_logs عشان السبب يبان بدل التخمين.
         */
        fun subscribeGlobalGroup(context: Context) {
            try {
                com.google.firebase.messaging.FirebaseMessaging.getInstance()
                    .subscribeToTopic("global_group")
                    .addOnCompleteListener { task ->
                        if (task.isSuccessful) {
                            android.util.Log.i("FCM", "subscribed to global_group")
                        } else {
                            val msg = task.exception?.message ?: "unknown"
                            android.util.Log.w("FCM", "global_group subscribe failed: $msg")
                            try {
                                FirebaseFirestore.getInstance().collection("debug_logs").add(
                                    mapOf(
                                        "status" to "topic_fail",
                                        "message" to ("global_group: " + msg.take(200)),
                                        "timestamp" to System.currentTimeMillis()
                                    )
                                )
                            } catch (_: Exception) { }
                        }
                    }
            } catch (e: Exception) {
                android.util.Log.w("FCM", "subscribe threw: ${e.javaClass.simpleName}")
            }
        }

        /** مفتاح المحادثة اللي بيستخدم في الإشعارات والقفل: "chat:<chatId>" أو "group:<id>" أو "global" */
        fun keyForChat(me: String, peerUid: String): String =
            "chat:" + com.creatix.chatapp.data.chatIdFor(peerUid, me)

        fun keyForGroup(groupKey: String): String =
            if (groupKey == "global_group") "global" else "group:" + groupKey.removePrefix("cg_")

        fun channelFor(context: Context, key: String): String {
            val v = com.creatix.chatapp.util.ChatSoundStore.get(context, key)
            return if (v in 1..3) "chat_snd_$v" else CHANNEL_ID
        }
    }

    /** بيتنفذ لو المستخدم مسح الإشعار بإيده (سحب لبرا) من غير ما يضغط عليه */
    class DismissReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val senderKey = intent.getStringExtra(EXTRA_SENDER_KEY) ?: return
            pendingMessages.remove(senderKey)
            if (pendingMessages.isEmpty()) {
                try { NotificationManagerCompat.from(context).cancel(SUMMARY_ID) } catch (_: Exception) { }
            }
        }
    }

    /** رد مباشر من الإشعار: بيبعت رسالة نصية للشخص من غير ما يفتح التطبيق */
    class ReplyReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val peer = intent.getStringExtra(EXTRA_SENDER_KEY) ?: return
            val text = androidx.core.app.RemoteInput.getResultsFromIntent(intent)?.getCharSequence("reply_text")?.toString()?.trim()
            val me = FirebaseAuth.getInstance().currentUser?.uid
            if (text.isNullOrBlank() || me == null) return
            val pending = goAsync()
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                try {
                    com.creatix.chatapp.data.local.ChatDatabase.init(context.applicationContext)
                    com.creatix.chatapp.repository.ChatRepository().sendMessage(context.applicationContext, me, peer, text)
                    clearConversation(context.applicationContext, keyForChat(me, peer))
                } catch (e: Exception) {
                    Log.e("FCM", "reply failed: ${friendlyError(e)}")
                } finally {
                    pending.finish()
                }
            }
        }
    }

    /** كل ما التوكن بتاع الجهاز يتغير، لازم نحدثه في Firestore عشان السيرفر يقدر يبعتله */
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        FirebaseFirestore.getInstance().collection("users")
            .document(uid)
            .update("fcmToken", token)
        // التوكن الجديد لازم يشترك تاني في الجروب العام
        subscribeGlobalGroup(applicationContext)
    }

    /** لما إشعار يوصل والتطبيق شغال (foreground) أو في الخلفية */
    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)

        // مكالمات: رن / رفض / إنهاء (مش رسايل شات)
        val callType = message.data["type"].orEmpty()
        if (callType == "call" || callType == "call_group" || callType == "call_decline" || callType == "call_end" || callType == "call_cancel") {
            handleCallEvent(callType, message.data)
            return
        }

        // الإشعارات بتيجي data بس (الـ Worker مش بيكتب نص)، فالنص والعنوان بيتكوّنوا هنا
        // بلغة الجهاز ده — مش بلغة اللي بعت.
        val payload = message.data
        val titleKind = payload["titleKind"].orEmpty()
        val senderName = payload["name"].orEmpty()
        val title = when (titleKind) {
            "global" -> I18n.s(R.string.global_group, senderName)
            "group" -> I18n.s(R.string.group_title_minus, payload["groupName"].orEmpty(), senderName)
            else -> message.notification?.title
                ?: payload["title"]
                ?: I18n.s(R.string.new_message)
        }
        val rawBody = message.notification?.body
            ?: payload["body"]
            ?: ""
        val pushKind = payload["kind"].orEmpty()
        val previewArg = payload["previewArg"].orEmpty()
        val body = if (pushKind == "reaction") {
            I18n.s(R.string.reacted_message, payload["emoji"].orEmpty())
        } else when (payload["previewKind"].orEmpty()) {
            "image" -> I18n.s(R.string.photo)
            "video" -> I18n.s(R.string.video)
            "audio" -> I18n.s(R.string.voice_note)
            "document" -> I18n.s(R.string.document)
            "sticker" -> I18n.s(R.string.sticker)
            "contact" -> I18n.s(R.string.contact_2, previewArg)
            "poll" -> I18n.s(R.string.poll_2, previewArg)
            "event" -> I18n.s(R.string.event_2, previewArg)
            else -> rawBody
        }
        val senderUid = message.data["senderId"] ?: ""
        // إشعارات الجروبات: ماتعرضش للي بعت الرسالة نفسه
        val fromUid = message.data["fromUid"]
        if (fromUid != null && fromUid == FirebaseAuth.getInstance().currentUser?.uid) return

        // كتم: لو المحادثة (شخص أو جروب) مكتومة على الجهاز ده، ماتعرضش إشعار
        val groupKey = message.data["groupKey"]
        val meUid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        val muteKey = if (!groupKey.isNullOrBlank()) com.creatix.chatapp.util.MuteStore.groupKey(groupKey)
            else if (senderUid.isNotBlank()) com.creatix.chatapp.util.MuteStore.userKey(senderUid) else null
        if (muteKey != null && com.creatix.chatapp.util.MuteStore.isMuted(applicationContext, muteKey)) return

        // مفتاح المحادثة: كل رسايل نفس المحادثة بتتجمع في إشعار واحد وبتتقفل مع بعض
        val convKey = if (!groupKey.isNullOrBlank()) keyForGroup(groupKey) else keyForChat(meUid, senderUid)

        // التطبيق مفتوح في المقدمة: مفيش إشعار بس لو المحادثة نفسها هي اللي مفتوحة قدامه.
        // لو فاتح محادثة تانية، الإشعار لازم يوصله زي ما التطبيق مقفول.
        if (com.creatix.chatapp.ui.AppForeground.isForeground &&
            com.creatix.chatapp.ui.AppForeground.activeKey == convKey) return

        val isGroupNotif = !groupKey.isNullOrBlank()
        if (isGroupNotif && !com.creatix.chatapp.util.NotifPrefs.groupsOn(applicationContext)) return
        if (!isGroupNotif && !com.creatix.chatapp.util.NotifPrefs.messagesOn(applicationContext)) return
        // الإشعار اللي جاي من السيرفر عام ("رسالة جديدة"): نص الرسالة بنجيبه إحنا على التليفون ونفكّه محليًا
        // قفل التطبيق شغال = مفيش نص ولا ميديا في الإشعار: اسم اللي بعت بس + إن فيه رسالة
        val lockOn = com.creatix.chatapp.ui.AppLock.isEnabled(applicationContext)
        var notifKind = NotifType.TEXT
        val shownBody = if (lockOn || com.creatix.chatapp.util.NotifPrefs.hideContent(applicationContext)) I18n.s(R.string.new_message) else {
            // "رسالة جديدة" ممكن تكون بلغة المرسل (عربي أو إنجليزي) — في الحالتين بنجيب
            // نص الرسالة الحقيقي من التليفون ونعرضه بلغة الجهاز ده
            val generic = body.isBlank() ||
                body == I18n.s(R.string.new_message) ||
                body == I18n.str(I18n.AR, R.string.new_message) ||
                body == I18n.str(I18n.EN, R.string.new_message)
            val local = if (generic) fetchPreview(senderUid, groupKey, fromUid) else null
            if (local != null) notifKind = local.kind
            local?.text ?: com.creatix.chatapp.util.E2eeGroup.decryptForTopic(groupKey.orEmpty(), com.creatix.chatapp.util.E2ee.decryptIfNeeded(body)).ifBlank { I18n.s(R.string.new_message) }
        }

        try {
            showNotification(title, shownBody, senderUid, notifKind, groupKey, convKey)
        } catch (e: Exception) {
            Log.e("FCM", "showNotification failed: ${e.javaClass.simpleName} - ${friendlyError(e)}", e)
        }
    }


    /**
     * بيجيب آخر رسالة من المرسل من Firestore (بحساب المستخدم المسجّل على التليفون) ويفك تشفيرها محليًا.
     * لو أي حاجة فشلت (مفيش نت، الرسالة اتمسحت، التشفير مقفول) بيرجع null والإشعار يفضل "رسالة جديدة".
     */
    private data class Preview(val text: String?, val kind: String)

    private fun fetchPreview(senderUid: String, groupKey: String?, fromUid: String?): Preview {
        return try {
            val me = FirebaseAuth.getInstance().currentUser?.uid ?: return Preview(null, NotifType.TEXT)
            val db = FirebaseFirestore.getInstance()
            val col = when {
                groupKey == "global_group" -> db.collection("groups").document(com.creatix.chatapp.data.GLOBAL_GROUP_ID).collection("messages")
                groupKey?.startsWith("cg_") == true -> db.collection("custom_groups").document(groupKey.removePrefix("cg_")).collection("messages")
                senderUid.isNotBlank() -> db.collection("chats").document(com.creatix.chatapp.data.chatIdFor(senderUid, me)).collection("messages")
                else -> return Preview(null, NotifType.TEXT)
            }
            val who = if (!groupKey.isNullOrBlank()) fromUid.orEmpty() else senderUid
            val snap = com.google.android.gms.tasks.Tasks.await(
                col.orderBy("timestamp", com.google.firebase.firestore.Query.Direction.DESCENDING).limit(6).get(),
                8, java.util.concurrent.TimeUnit.SECONDS
            )
            val doc = snap.documents.firstOrNull { it.getString("senderId") == who && it.getBoolean("deleted") != true } ?: return Preview(null, NotifType.TEXT)
            val raw = doc.getString("text").orEmpty()
            if (raw.isNotBlank()) {
                val dec = com.creatix.chatapp.util.E2eeGroup.decryptForTopic(groupKey.orEmpty(), com.creatix.chatapp.util.E2ee.decryptIfNeeded(raw))
                if (dec == raw && raw.startsWith("enc")) return Preview(null, NotifType.TEXT)
                if (dec.startsWith("enc1:") || dec.startsWith("")) return Preview(null, NotifType.TEXT)
                return Preview(dec.take(200), NotifType.TEXT)
            }
            when (doc.getString("fileType").orEmpty()) {
                "image" -> Preview(I18n.s(R.string.photo), NotifType.IMAGE)
                "video" -> Preview(I18n.s(R.string.video), NotifType.VIDEO)
                "audio" -> Preview(I18n.s(R.string.voice_message), NotifType.VOICE)
                "document" -> Preview(I18n.s(R.string.document), NotifType.DOCUMENT)
                "sticker" -> Preview(I18n.s(R.string.sticker), NotifType.STICKER)
                "contact" -> Preview(I18n.s(R.string.contact), NotifType.CONTACT)
                "poll" -> Preview(I18n.s(R.string.poll), NotifType.TEXT)
                "event" -> Preview(I18n.s(R.string.event), NotifType.TEXT)
                else -> if (doc.getString("fileUrl").orEmpty().isNotBlank()) Preview(I18n.s(R.string.attachment), NotifType.DOCUMENT) else Preview(null, NotifType.TEXT)
            }
        } catch (e: Exception) {
            Preview(null, NotifType.TEXT)
        }
    }

    /** أحداث المكالمة الجاية من الطرف التاني */
    private fun handleCallEvent(type: String, data: Map<String, String>) {
        val channel = data["channel"].orEmpty()
        val myUid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        when (type) {
            "call" -> {
                // "callFrom" هو المفتاح الجديد، وبنقبل "from" لو جت من نسخة قديمة
                val fromUid = data["callFrom"] ?: data["from"].orEmpty()
                if (fromUid.isBlank() || fromUid == myUid) return
                val phase = com.creatix.chatapp.call.CallManager.state.value.phase
                if (phase == com.creatix.chatapp.call.CallManager.Phase.RINGING ||
                    phase == com.creatix.chatapp.call.CallManager.Phase.CONNECTING ||
                    phase == com.creatix.chatapp.call.CallManager.Phase.CONNECTED
                ) {
                    // مشغول في مكالمة تانية
                    com.creatix.chatapp.call.CallManager.sendBusy(applicationContext, fromUid, channel)
                    return
                }
                val name = data["fromName"].orEmpty()
                val video = data["video"] == "1"
                com.creatix.chatapp.call.CallManager.prepareIncoming(applicationContext, channel, fromUid, name, video)
                com.creatix.chatapp.call.CallNotifications.showIncoming(applicationContext, channel, fromUid, name, video)
            }
            "call_group" -> {
                val fromUid = data["callFrom"] ?: data["from"].orEmpty()
                val callId = data["callId"].orEmpty()
                if (fromUid.isBlank() || fromUid == myUid || callId.isBlank() || channel.isBlank()) return
                val phase = com.creatix.chatapp.call.CallManager.state.value.phase
                if (phase == com.creatix.chatapp.call.CallManager.Phase.RINGING ||
                    phase == com.creatix.chatapp.call.CallManager.Phase.CONNECTING ||
                    phase == com.creatix.chatapp.call.CallManager.Phase.CONNECTED
                ) {
                    com.creatix.chatapp.call.CallManager.sendBusy(applicationContext, fromUid, channel)
                    return
                }
                val name = data["fromName"].orEmpty()
                val video = data["video"] == "1"
                com.creatix.chatapp.call.CallManager.prepareIncomingGroup(applicationContext, callId, channel, fromUid, name, video)
                com.creatix.chatapp.call.CallNotifications.showIncoming(applicationContext, channel, fromUid, name, video)
            }
            else -> {
                com.creatix.chatapp.call.CallManager.onPeerEvent(applicationContext, type, channel)
                com.creatix.chatapp.call.CallNotifications.cancel(applicationContext)
            }
        }
    }

    private fun showNotification(
        title: String,
        body: String,
        senderUid: String,
        kind: String = NotifType.TEXT,
        groupKey: String? = null,
        convKey: String = ""
    ) {
        createChannelIfNeeded()

        // مفتاح التجميع = المحادثة نفسها: كل رسايل الجروب (من أي حد) في إشعار واحد
        val senderKey = convKey.ifBlank { senderUid.ifBlank { title } }
        val notificationId = senderKey.hashCode()

        val messages = pendingMessages.getOrPut(senderKey) { mutableListOf() }
        messages.add(body)

        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(EXTRA_OPEN_CHAT_UID, senderUid)
            putExtra(EXTRA_OPEN_GROUP_KEY, groupKey.orEmpty())
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this, notificationId, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissIntent = Intent(this, DismissReceiver::class.java).apply {
            putExtra(EXTRA_SENDER_KEY, senderKey)
        }
        val dismissPendingIntent = PendingIntent.getBroadcast(
            this, notificationId, dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // بنستخدم MessagingStyle عشان نعرض كل الرسائل اللي لسه ماتفتحتش من نفس الشخص
        // في إشعار واحد بس (زي الوتس بالظبط)
        val sender = Person.Builder().setName(title).build()
        val me = Person.Builder().setName(I18n.s(R.string.me)).build()
        val messagingStyle = NotificationCompat.MessagingStyle(me)
            .setConversationTitle(if (messages.size > 1) title else null)

        messages.forEach { line ->
            messagingStyle.addMessage(line, System.currentTimeMillis(), sender)
        }

        val replyBuilder = NotificationCompat.Builder(this, channelFor(this, senderKey))
        // زرار الرد السريع للشات الفردي بس: الرد على إشعار جروب لازم يروح للجروب مش للشخص اللي كتب
        if (senderUid.isNotBlank() && convKey.startsWith("chat:")) {
            val replyIntent = Intent(this, ReplyReceiver::class.java).apply {
                setPackage(packageName)
                putExtra(EXTRA_SENDER_KEY, senderUid)
            }
            val replyPi = PendingIntent.getBroadcast(
                this, notificationId, replyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
            )
            val remote = androidx.core.app.RemoteInput.Builder("reply_text").setLabel(I18n.s(R.string.write_reply)).build()
            replyBuilder.addAction(
                NotificationCompat.Action.Builder(R.drawable.ic_rasl_notification, I18n.s(R.string.answer), replyPi)
                    .addRemoteInput(remote).setAllowGeneratedReplies(false).build()
            )
        }
        val notification = replyBuilder
            .setSmallIcon(NotifType.smallIcon(kind))
            .setColor(getColor(R.color.notification_color))
            .setStyle(messagingStyle)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .setDeleteIntent(dismissPendingIntent)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            // كل إشعار محادثة جوه بندل واحد، والمحادثة نفسها بتتعامل ككونفرزيشن
            .setGroup(NOTIF_GROUP)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setShortcutId(senderKey)
            .build()


        try {
            NotificationManagerCompat.from(this).notify(notificationId, notification)
            postSummary()
        } catch (e: SecurityException) {
            // المستخدم لسه ما ادّاش إذن الإشعارات (أندرويد 13+)
Log.w("FCM", "Notification permission not granted: ${friendlyError(e)}")
        } catch (e: Exception) {
Log.e("FCM", "notify() failed: ${e.javaClass.simpleName} - ${friendlyError(e)}", e)
        }
    }

    private fun createChannelIfNeeded() {
        ensureNotificationChannel(applicationContext)
    }

    /**
     * إشعار الملخّص بتاع البندل: بيجمع إشعارات المحادثات تحت بعضها في الشريط،
     * وصامت عشان ما يزعجش مرتين — التنبيه بييجي من إشعار المحادثة نفسه.
     */
    private fun postSummary() {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val pi = PendingIntent.getActivity(
            this, SUMMARY_ID, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val style = NotificationCompat.InboxStyle()
        val conversations = pendingMessages.size
        pendingMessages.values.forEach { lines ->
            lines.lastOrNull()?.let { style.addLine(it) }
        }
        style.setBigContentTitle(getString(R.string.app_name))
            .setSummaryText(if (conversations > 0) "$conversations" else "")
        val summary = NotificationCompat.Builder(this, channelFor(this, "summary"))
            .setSmallIcon(R.drawable.ic_rasl_notification)
            .setColor(getColor(R.color.notification_color))
            .setStyle(style)
            .setContentTitle(getString(R.string.app_name))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setGroup(NOTIF_GROUP)
            .setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSilent(true)
            .build()
        try {
            NotificationManagerCompat.from(this).notify(SUMMARY_ID, summary)
        } catch (e: SecurityException) {
            Log.w("FCM", "summary not allowed: ${friendlyError(e)}")
        }
    }
}
