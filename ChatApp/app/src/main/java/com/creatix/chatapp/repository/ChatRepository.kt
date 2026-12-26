package com.creatix.chatapp.repository

import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.emitAll
import android.content.Context
import com.creatix.chatapp.R
import com.creatix.chatapp.config.AppConfig
import com.creatix.chatapp.data.ChatUser
import com.creatix.chatapp.data.Message
import com.creatix.chatapp.data.chatIdFor
import com.creatix.chatapp.data.GroupMessage
import com.creatix.chatapp.data.GLOBAL_GROUP_ID
import com.creatix.chatapp.data.ChatGroup
import com.creatix.chatapp.data.local.ChatDatabase
import com.creatix.chatapp.data.local.MessageEntity
import com.creatix.chatapp.services.FcmPushSender
import com.creatix.chatapp.util.MediaCompressor
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withTimeout
import com.google.firebase.firestore.Source
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import com.creatix.chatapp.i18n.I18n

class ChatRepository {

    private val db = FirebaseFirestore.getInstance()

    // ---------------------------------------------------------------
    // الكاش المحلي (Room / SQLite): الـ UI بيقرا منه، وFirestore بيحدّثه
    // ---------------------------------------------------------------

    /** دفعة مزامنة: اللقطة كاملة (للإقرار) + اللي اتغير فعلاً (لكتابة Room) */
    private class SyncBatch(
        val all: List<MessageEntity>,
        val added: List<MessageEntity>,
        val modified: List<MessageEntity>,
        val removedIds: List<String>,
        val first: Boolean
    )

    private fun privateKey(chatId: String) = "chat:$chatId"
    private fun customGroupKey(groupId: String) = "group:$groupId"
    private val globalKey = "global"

    /**
     * ترتيب زمني تصاعدي مضمون لكل الرسايل مهما كان مصدرها (Firestore أو كاش Room).
     * مفتاح الترتيب هو وقت السيرفر (serverTimestamp) لو موجود — عشان فرق الساعات بين الأجهزة
     * ما يبوظش الترتيب — وبنرجع لوقت التليفون للرسايل القديمة واللي لسه pending.
     * ولو رسالتين ليهم نفس الميلي ثانية بنفصل بينهم بالـ id عشان الترتيب يبقى ثابت ومتكررش.
     */
    private val chronological = compareBy<MessageEntity>({ it.sortTimestampMillis() }, { it.id })

    /**
     * بيرجع رسايل الشات من Room مرتبة بالوقت. لقطات Firestore بتتكتب في Room بالترتيب.
     * لو Room مش متفعّل (ChatDatabase.init ما اتناداش) بنرجع للسلوك القديم مباشرة من Firestore.
     */
    private fun <T> observeCachedMessages(
        chatKey: String,
        query: Query,
        fromDoc: (DocumentSnapshot) -> MessageEntity?,
        keepMissingOnPrune: Boolean = false,
        onSynced: suspend (List<MessageEntity>) -> Unit = {},
        toModel: (MessageEntity) -> T
    ): Flow<List<T>> = channelFlow {
        val dao = ChatDatabase.dao()
        val updates = Channel<SyncBatch>(Channel.UNLIMITED)
        // اللقطة الأولى بتحط الشات كله، وبعد كده بنكتب بس اللي اتغير (رسالة جديدة أو معدّلة أو متمسوحة)
        // بدل ما نعيد كتابة الشات كله في Room مع كل رسالة.
        var firstSnapshot = true
        val listener: ListenerRegistration = query.addSnapshotListener { snapshot, error ->
            if (error != null) {
                // مع الكاش المحلي مش بنقفل الـ Flow لو النت قطع؛ بنكمل نعرض اللي متخزن
                if (dao == null) close(error)
                return@addSnapshotListener
            }
            val entities = snapshot?.documents?.mapNotNull(fromDoc) ?: emptyList()
            if (dao == null) {
                trySend(entities.sortedWith(chronological).map(toModel))
                return@addSnapshotListener
            }
            val added = ArrayList<MessageEntity>()
            val modified = ArrayList<MessageEntity>()
            val removed = ArrayList<String>()
            snapshot?.documentChanges?.forEach { change ->
                when (change.type) {
                    com.google.firebase.firestore.DocumentChange.Type.ADDED -> fromDoc(change.document)?.let { added.add(it) }
                    com.google.firebase.firestore.DocumentChange.Type.MODIFIED -> fromDoc(change.document)?.let { modified.add(it) }
                    com.google.firebase.firestore.DocumentChange.Type.REMOVED -> removed.add(change.document.id)
                    else -> {}
                }
            }
            updates.trySend(SyncBatch(entities, added, modified, removed, firstSnapshot))
            firstSnapshot = false
        }
        if (dao != null) {
            launch(Dispatchers.IO) {
                for (batch in updates) {
                    try {
                        if (batch.first) {
                            dao.replaceSynced(chatKey, batch.all, keepMissingOnPrune)
                        } else {
                            val rows = batch.added + batch.modified
                            if (rows.isNotEmpty()) dao.upsertAll(rows)
                            for (id in batch.removedIds) {
                                if (keepMissingOnPrune) dao.markPruned(chatKey, id) else dao.deleteById(chatKey, id)
                            }
                        }
                        // الكتابة في Room نجحت — ساعتها بس نقدر نأكد الاستلام للسيرفر (لوضع الحذف بعد الاستلام)
                        try { onSynced(batch.all) } catch (e: Exception) { e.printStackTrace() }
                    } catch (e: Exception) { e.printStackTrace() }
                }
            }
            launch {
                dao.observe(chatKey).collect { rows -> send(rows.sortedWith(chronological).map(toModel)) }
            }
        }
        awaitClose {
            listener.remove()
            updates.close()
        }
    }

    private suspend fun cacheInsertPending(entity: MessageEntity) {
        try { ChatDatabase.dao()?.upsert(entity) } catch (e: Exception) { e.printStackTrace() }
    }

    private suspend fun cacheMarkSynced(chatKey: String, id: String) {
        try { ChatDatabase.dao()?.markSynced(chatKey, id) } catch (e: Exception) { e.printStackTrace() }
    }

    /** نطاق على مستوى التطبيق: بيكمّل شغل ما بعد الإرسال (علامة التأكيد والإشعار) حتى لو الشاشة اتقفلت */
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** لو السيرفر رفض الكتابة (صلاحيات مثلًا) نشيل الرسالة المعلّقة من الكاش بدل ما تفضل ساعة ملهاش لازمة */
    private suspend fun cacheRemovePending(chatKey: String, id: String) {
        try { ChatDatabase.dao()?.deletePending(chatKey, id) } catch (e: Exception) { e.printStackTrace() }
    }

    /** وقت السيرفر من المستند، أو 0 لو الكتابة لسه pending أو الحقل مش موجود (رسايل قديمة) */
    private fun serverTimestampMillis(doc: DocumentSnapshot): Long =
        doc.getTimestamp("serverTimestamp")?.toDate()?.time ?: 0L

    private fun messageFromDoc(key: String): (DocumentSnapshot) -> MessageEntity? = { doc ->
        doc.toObject(Message::class.java)?.let { raw ->
            val it = if (raw.text.startsWith(com.creatix.chatapp.util.E2ee.PREFIX)) raw.copy(
                text = com.creatix.chatapp.util.E2ee.decryptIfNeeded(raw.text),
                replyToText = raw.replyToText
            ) else raw
            val local = com.creatix.chatapp.util.E2eeMedia.localUri(com.creatix.chatapp.util.E2ee.appContext ?: return@let null, it.fileUrl, it.fileName)
            val fin = if (local != null) it.copy(fileUrl = local) else it
            MessageEntity.fromMessage(key, fin, doc.metadata.hasPendingWrites(), serverTimestampMillis(doc))
        }
    }

    private fun groupMessageFromDoc(key: String): (DocumentSnapshot) -> MessageEntity? = { doc ->
        doc.toObject(GroupMessage::class.java)?.let { raw ->
            val it = if (raw.text.startsWith(com.creatix.chatapp.util.E2eeGroup.PREFIX) && key.startsWith("group:"))
                raw.copy(text = com.creatix.chatapp.util.E2eeGroup.decrypt(key.removePrefix("group:"), raw.text)) else raw
            val local = com.creatix.chatapp.util.E2eeMedia.localUri(com.creatix.chatapp.util.E2ee.appContext ?: return@let null, it.fileUrl, it.fileName)
            val fin = if (local != null) it.copy(fileUrl = local) else it
            MessageEntity.fromGroupMessage(key, fin, doc.metadata.hasPendingWrites(), serverTimestampMillis(doc))
        }
    }

    // ---------------------------------------------------------------
    // رفع الملفات على Cloudflare (يستخدمها كل أنواع المرفقات: مستند، صورة، فيديو، صوت، ملصق)
    // ---------------------------------------------------------------

    private val uploadApiBase = "https://chatapp-upload-api.amrezo134.workers.dev"
    private val httpClient = OkHttpClient()
    private val maxFileSizeBytes = 20 * 1024 * 1024L // 20 ميجا

    /** بيرفع الملف على الـ Worker وبيرجع رابطه العام. بيرمي Exception لو فشل الرفع أو الحجم أكبر من 20 ميجا. */
    suspend fun uploadFileToCloudflare(
        context: Context,
        bytes: ByteArray,
        fileName: String,
        mimeType: String,
        plan: com.creatix.chatapp.util.E2eeMedia.Plan? = null,
        expire: Boolean = false,
        // الملف جاي مضغوط من عندنا (مثال: فيديو الحالة بعد محرر الفيديو) فمش بيتعاد ترميزه
        precompressed: Boolean = false
    ): String = withContext(Dispatchers.IO) {
        if (bytes.size > maxFileSizeBytes) {
            throw Exception(I18n.s(R.string.file_bigger_than_20_mb))
        }

        // ضغط المرفق قبل الرفع (صور/فيديو/صوت) — لو الضغط فشل أو ما وفّرش حاجة بنرفع الأصلي
        // الملصقات بتترفع زي ما هي (من غير تحويل): التحويل كان بيضيّع الشفافية وممكن يفشل على فيديو قصير
        val compressed = if (precompressed) null
            else if (fileName.startsWith("sticker")) null
            else MediaCompressor.compressImageIfNeeded(bytes, fileName, mimeType, com.creatix.chatapp.util.LookPrefs.hdPhotos(context))
            ?: MediaCompressor.transcodeVideoIfNeeded(context, bytes, fileName, mimeType)
            ?: MediaCompressor.transcodeAudioIfNeeded(context, bytes, fileName, mimeType)
        val finalBytes = compressed?.first ?: bytes
        val finalName = compressed?.second ?: fileName
        val finalMime = compressed?.third ?: mimeType

        val idToken = FirebaseAuth.getInstance().currentUser
            ?.getIdToken(false)?.await()?.token ?: ""

        val encrypting = plan != null && !fileName.startsWith("sticker")
        val sendBytes = if (encrypting) plan!!.encrypt(finalBytes) else finalBytes
        if (sendBytes.size > maxFileSizeBytes) throw Exception(I18n.s(R.string.file_bigger_than_20_mb))
        val requestBody = sendBytes.toRequestBody((if (encrypting) "application/octet-stream" else finalMime).toMediaTypeOrNull())
        val request = Request.Builder()
            .url("$uploadApiBase/upload")
            .addHeader("Authorization", "Bearer $idToken")
            .addHeader("X-File-Name", if (encrypting) "enc.bin" else finalName)
            .addHeader("X-File-Type", if (encrypting) "application/octet-stream" else finalMime)
            .apply { if (expire) addHeader("X-Expire", "1") }
            .post(requestBody)
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (response.code == 413) throw Exception(I18n.s(R.string.file_bigger_than_20_mb))
            if (!response.isSuccessful) throw Exception(I18n.s(R.string.upload_failed_2, response.code))
            val json = JSONObject(response.body!!.string())
            val u = json.getString("url")
            if (encrypting) {
                val tagged = u + plan!!.tag
                com.creatix.chatapp.util.E2eeMedia.saveLocalCopy(context, tagged, fileName, finalBytes)
                tagged
            } else u
        }
    }

    // ---------------------------------------------------------------
    // صندوق الصادر: المرفقات (صورة/فيديو/صوت/ملصق/ملف) بتتحفظ على التليفون وتظهر فورًا بعلامة ساعة،
    // وبعدين OutboxWorker بيرفعها ويبعتها لوحده أول ما النت يكون موجود (حتى بعد قفل التطبيق).
    // ---------------------------------------------------------------

    private fun outboxDir(context: Context) = java.io.File(context.applicationContext.filesDir, "outbox").apply { mkdirs() }

    /** kind: "private" (receiverId = الطرف التاني) أو "global" أو "custom" (groupId) */
    suspend fun queueAttachment(
        context: Context,
        kind: String,
        groupId: String,
        senderId: String,
        receiverId: String,
        senderName: String,
        bytes: ByteArray,
        fileName: String,
        mimeType: String,
        fileType: String,
        durationMs: Long = 0L
    ) = withContext(Dispatchers.IO) {
        if (bytes.size > maxFileSizeBytes) throw Exception(I18n.s(R.string.file_bigger_than_20_mb))
        val app = context.applicationContext
        val id = when (kind) {
            "private" -> db.collection("chats").document(chatIdFor(senderId, receiverId)).collection("messages").document().id
            "global" -> db.collection("groups").document(GLOBAL_GROUP_ID).collection("messages").document().id
            else -> db.collection("custom_groups").document(groupId).collection("messages").document().id
        }
        val ext = fileName.substringAfterLast('.', "bin").take(8).filter { it.isLetterOrDigit() }.ifBlank { "bin" }
        val dir = outboxDir(app)
        val dataFile = java.io.File(dir, "$id.$ext")
        dataFile.writeBytes(bytes)
        val ts = System.currentTimeMillis()
        val meta = JSONObject()
            .put("id", id).put("kind", kind).put("groupId", groupId)
            .put("senderId", senderId).put("receiverId", receiverId).put("senderName", senderName)
            .put("fileName", fileName).put("mimeType", mimeType).put("fileType", fileType)
            .put("durationMs", durationMs).put("timestamp", ts).put("dataFile", dataFile.name)
        java.io.File(dir, "$id.json").writeText(meta.toString())

        // الرسالة تظهر فورًا (علامة ساعة) والملف بيتعرض من التليفون
        val localUrl = android.net.Uri.fromFile(dataFile).toString()
        if (kind == "private") {
            val m = Message(id = id, senderId = senderId, receiverId = receiverId, text = "", timestamp = ts,
                fileUrl = localUrl, fileName = fileName, fileType = fileType, durationMs = durationMs)
            cacheInsertPending(MessageEntity.fromMessage(privateKey(chatIdFor(senderId, receiverId)), m, true))
        } else {
            val m = GroupMessage(id = id, senderId = senderId, senderName = senderName, text = "", timestamp = ts,
                fileUrl = localUrl, fileName = fileName, fileType = fileType, durationMs = durationMs)
            val key = if (kind == "global") globalKey else customGroupKey(groupId)
            cacheInsertPending(MessageEntity.fromGroupMessage(key, m, true))
        }
        com.creatix.chatapp.services.OutboxWorker.enqueue(app)
    }

    private fun outboxKey(meta: JSONObject): String = when (meta.getString("kind")) {
        "private" -> privateKey(chatIdFor(meta.getString("senderId"), meta.getString("receiverId")))
        "global" -> globalKey
        else -> customGroupKey(meta.getString("groupId"))
    }

    fun hasOutbox(context: Context): Boolean =
        outboxDir(context).listFiles { f -> f.name.endsWith(".json") }?.isNotEmpty() == true

    /** بيرفع ويبعت كل اللي في الصندوق بالترتيب. true = خلص كله، false = لسه فيه حاجة (نعيد المحاولة لما النت يرجع) */
    suspend fun processOutbox(context: Context): Boolean {
        val app = context.applicationContext
        val dir = outboxDir(app)
        val items = (dir.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray())
            .mapNotNull { f -> try { f to JSONObject(f.readText()) } catch (e: Exception) { f.delete(); null } }
            .sortedBy { it.second.optLong("timestamp") }
        var allDone = true
        for ((metaFile, meta) in items) {
            val dataFile = java.io.File(dir, meta.getString("dataFile"))
            val key = outboxKey(meta)
            val id = meta.getString("id")
            if (!dataFile.exists()) { metaFile.delete(); cacheRemovePending(key, id); continue }
            try {
                val plan = when (meta.getString("kind")) {
                    "private" -> com.creatix.chatapp.util.E2eeMedia.planPrivate(app, meta.getString("receiverId"))
                    "custom" -> com.creatix.chatapp.util.E2eeMedia.planGroup(app, meta.getString("groupId"))
                    else -> null
                }
                val url = uploadFileToCloudflare(app, dataFile.readBytes(), meta.getString("fileName"), meta.getString("mimeType"), plan, expire = true)
                val fileName = meta.getString("fileName")
                val fileType = meta.getString("fileType")
                val dur = meta.optLong("durationMs")
                when (meta.getString("kind")) {
                    "private" -> sendMessage(
                        app, meta.getString("senderId"), meta.getString("receiverId"), "",
                        fileUrl = url, fileName = fileName, fileType = fileType, durationMs = dur,
                        presetId = id, awaitServer = true
                    )
                    "global" -> sendGroupMessage(
                        app, meta.getString("senderId"), meta.getString("senderName"), "",
                        fileUrl = url, fileName = fileName, fileType = fileType, durationMs = dur,
                        presetId = id, awaitServer = true
                    )
                    else -> sendCustomGroupMessage(
                        app, meta.getString("groupId"), meta.getString("senderId"), meta.getString("senderName"), "",
                        fileUrl = url, fileName = fileName, fileType = fileType, durationMs = dur,
                        presetId = id, awaitServer = true
                    )
                }
                dataFile.delete(); metaFile.delete()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("ChatRepository", "outbox item failed", e)
                val msg = e.message ?: ""
                val permanent = msg.contains("أكبر من 20") ||
                    Regex("فشل الرفع: (400|403|404|413|415)").containsMatchIn(msg) ||
                    (e is com.google.firebase.firestore.FirebaseFirestoreException &&
                        e.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED)
                if (permanent) {
                    // مش هينفع مهما حاولنا: نشيله من الصندوق وعلامة الساعة
                    dataFile.delete(); metaFile.delete(); cacheRemovePending(key, id)
                } else allDone = false
            }
        }
        return allDone
    }

    /** يجيب بيانات كل اليوزرز (لعمل شات جديد) */
    fun observeUsers(currentUid: String): Flow<List<ChatUser>> = SocialRepository().observeFriends(currentUid)

    /**
     * بث لحظي (real-time) للرسائل بتاعة شات معين.
     * الاستعلام بيفضل مرتب بـ timestamp (وقت التليفون) عشان الرسايل القديمة اللي مفيهاش
     * serverTimestamp تفضل ظاهرة في النتايج، والترتيب النهائي بيتم محليًا بمفتاح السيرفر.
     * myUid محتاجينه لوضع "الحذف بعد الاستلام" عشان نعرف الرسايل الجاية لينا.
     */
    fun observeMessages(chatId: String, myUid: String): Flow<List<Message>> {
        val key = privateKey(chatId)
        val query = db.collection("chats").document(chatId)
            .collection("messages")
            .orderBy("timestamp", Query.Direction.ASCENDING)
        return observeCachedMessages(
            chatKey = key,
            query = query,
            fromDoc = messageFromDoc(key),
            keepMissingOnPrune = AppConfig.DELETE_AFTER_DELIVERY,
            onSynced = { entities -> ackAndPruneDelivered(chatId, myUid, entities) },
            toModel = { it.toMessage() }
        ).onEach { list ->
            val c = com.creatix.chatapp.util.E2ee.appContext
            if (c != null) list.filter { com.creatix.chatapp.util.E2eeMedia.isEncrypted(it.fileUrl) }.forEach { m ->
                bgScope.launch { com.creatix.chatapp.util.E2eeMedia.resolve(c, key, m.id, m.fileUrl, m.fileName, null) }
            }
        }
    }

    suspend fun getCurrentUserName(uid: String): String {
        return try {
            db.collection("users").document(uid).get().await()
                .getString("displayName")?.ifBlank { null } ?: I18n.s(R.string.me)
        } catch (e: Exception) {
            I18n.s(R.string.me)
            }
        }

    /** بيجيب بيانات المستخدم الحالي كاملة (الاسم، الصورة، البايو..) لصفحة البروفايل */
    suspend fun getCurrentUser(uid: String): ChatUser? {
        return try {
            db.collection("users").document(uid).get().await()
                .toObject(ChatUser::class.java)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /** بيحدّث صورة البروفايل بتاعة المستخدم (بعد ما يختارها من التليفون ويترفع على Cloudflare) */
    suspend fun updateUserPhoto(uid: String, photoUrl: String) {
        db.collection("users").document(uid).update("photoUrl", photoUrl).await()
    }

    /** بيحدّث بايو المستخدم */
    suspend fun updateUserBio(uid: String, bio: String) {
        db.collection("users").document(uid).update("bio", bio).await()
    }

    /** بيحدّث اسم المستخدم المعروض (ومعاه الاسم في مستند اليوزرنيم لو عنده يوزرنيم) */
    suspend fun updateUserName(uid: String, name: String) {
        val clean = name.trim().take(40)
        if (clean.isBlank()) return
        db.collection("users").document(uid).update("displayName", clean).await()
        try {
            val doc = db.collection("users").document(uid).get().await()
            val username = doc.getString("username").orEmpty()
            val photo = doc.getString("photoUrl").orEmpty()
            if (username.isNotBlank()) {
                db.collection("usernames").document(username)
                    .update(mapOf("displayName" to clean, "photoUrl" to photo)).await()
            }
        } catch (e: Exception) { /* الاسم في مستند اليوزرنيم مش حرج */ }
    }

    /** بتزوّد عدّاد استخدام إيموجي معيّن للمستخدم بواحد، وبتتخزن على السيرفر
     * (جوه مستند users/{uid} في حقل emojiUsage) عشان تتزامن بين كل أجهزة المستخدم.
     */
    suspend fun recordEmojiUsage(uid: String, emoji: String) {
        if (uid.isBlank() || emoji.isBlank()) return
        try {
            db.collection("users").document(uid)
                .update("emojiUsage.$emoji", com.google.firebase.firestore.FieldValue.increment(1))
                .await()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /**
     * بترجع أكتر [limit] إيموجي استخدمهم المستخدم (من السيرفر)، ولو عدد
     * الإيموجي المستخدم أقل من [limit] بتكمّل الباقي من [fallback] بدون تكرار.
     */
    suspend fun getTopEmojis(uid: String, limit: Int = 6, fallback: List<String>): List<String> {
        return try {
            val snapshot = db.collection("users").document(uid).get().await()
            @Suppress("UNCHECKED_CAST")
            val usage = snapshot.get("emojiUsage") as? Map<String, Any> ?: emptyMap()
            val sortedByUsage = usage.entries
                .sortedByDescending { (it.value as? Number)?.toLong() ?: 0L }
                .map { it.key }

            val result = LinkedHashSet<String>()
            result.addAll(sortedByUsage)
            for (emoji in fallback) {
                if (result.size >= limit) break
                result.add(emoji)
            }
            result.take(limit)
        } catch (e: Exception) {
            e.printStackTrace()
            fallback.take(limit)
        }
    }

    /** بيتأكد إن مستند الشات موجود (بالـ participants) قبل ما نـ observe أي حاجة جواه */
    suspend fun ensureChatDocument(myUid: String, otherUid: String) {
        val chatId = chatIdFor(myUid, otherUid)
        val chatRef = db.collection("chats").document(chatId)
        try {
            val snapshot = chatRef.get().await()
            if (!snapshot.exists()) {
                chatRef.set(
                    mapOf("participants" to listOf(myUid, otherUid)),
                    SetOptions.merge()
                ).await()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
    /** بيمنع الإرسال لو المستخدم لسه معملش يوزرنيم (بيقدر يقرا بس) */
    private suspend fun canSend(context: Context, uid: String): Boolean {
        // الأول من الكاش المحلي (سريع ومش بيستنى النت)، وبعدين السيرفر
        val cachedHas = try {
            !db.collection("users").document(uid).get(Source.CACHE).await().getString("username").isNullOrBlank()
        } catch (e: Exception) { false }
        if (cachedHas) return true
        val has = try {
            !db.collection("users").document(uid).get().await().getString("username").isNullOrBlank()
        } catch (e: Exception) { true } // لو مفيش نت، القواعد على السيرفر هي اللي بتحكم
        if (!has) {
            withContext(Dispatchers.Main) {
                android.widget.Toast.makeText(context, I18n.s(R.string.set_username_first_so_can_send_messages), android.widget.Toast.LENGTH_LONG).show()
            }
        }
        return has
    }

    /** إرسال رسالة (لازم مستند الشات يتعمل الأول عشان قواعد الأمان) - بتدعم النص والمرفقات كلها */
    suspend fun sendMessage(
        context: Context,
        senderId: String,
        receiverId: String,
        text: String,
        replyTo: Message? = null,
        replyToSenderName: String = "",
        forwarded: Boolean = false,
        fileUrl: String = "",
        fileName: String = "",
        fileType: String = "",
        durationMs: Long = 0L,
        contactName: String = "",
        contactPhone: String = "",
        pollQuestion: String = "",
        pollOptions: List<String> = emptyList(),
        eventTitle: String = "",
        eventTimestamp: Long = 0L,
        presetId: String? = null,
        awaitServer: Boolean = false
    ) {
        if (!canSend(context, senderId)) return
        val chatId = chatIdFor(senderId, receiverId)
        val chatRef = db.collection("chats").document(chatId)
        val messageTimestamp = System.currentTimeMillis()

        // تشفير تجريبي: نص عادي بس، ولو الطرف التاني نشر مفتاحه
        val encPeer = if (com.creatix.chatapp.util.E2ee.enabled(context) && text.isNotBlank() && fileType.isBlank() &&
            pollQuestion.isBlank() && eventTitle.isBlank() && contactName.isBlank())
            com.creatix.chatapp.util.E2ee.peerPub(context, receiverId) else null
        // نوع المعاينة بيتبعت مع الإشعار، والجهاز اللي هيستقبله بيكتب النص بلغته هو
        val previewKind = when {
            text.isNotBlank() -> ""
            fileType == "image" -> "image"
            fileType == "video" -> "video"
            fileType == "audio" -> "audio"
            fileType == "document" -> "document"
            fileType == "sticker" -> "sticker"
            contactName.isNotBlank() -> "contact"
            pollQuestion.isNotBlank() -> "poll"
            eventTitle.isNotBlank() -> "event"
            else -> ""
        }
        val previewArg = when {
            contactName.isNotBlank() -> contactName
            pollQuestion.isNotBlank() -> pollQuestion
            eventTitle.isNotBlank() -> eventTitle
            else -> ""
        }
        val previewText = when {
            text.isNotBlank() -> if (encPeer != null) I18n.s(R.string.encrypted_message) else text
            fileType == "image" -> I18n.s(R.string.photo)
            fileType == "video" -> I18n.s(R.string.video)
            fileType == "audio" -> I18n.s(R.string.voice_note)
            fileType == "document" -> I18n.s(R.string.document)
            fileType == "sticker" -> I18n.s(R.string.sticker)
            contactName.isNotBlank() -> I18n.s(R.string.contact_2, contactName)
            pollQuestion.isNotBlank() -> I18n.s(R.string.poll_2, pollQuestion)
            eventTitle.isNotBlank() -> I18n.s(R.string.event_2, eventTitle)
            else -> text
        }

        val docRef = if (presetId != null) chatRef.collection("messages").document(presetId) else chatRef.collection("messages").document()
        val message = Message(
            id = docRef.id,
            senderId = senderId,
            receiverId = receiverId,
            text = text,
            timestamp = messageTimestamp,
            fileUrl = fileUrl,
            fileName = fileName,
            fileType = fileType,
            durationMs = durationMs,
            contactName = contactName,
            contactPhone = contactPhone,
            pollQuestion = pollQuestion,
            pollOptions = pollOptions,
            eventTitle = eventTitle,
            eventTimestamp = eventTimestamp,
            replyToId = replyTo?.id ?: "",
            replyToText = replyTo?.let {
                it.text.ifBlank {
                    when {
                        it.fileType == "image" -> I18n.s(R.string.photo)
                        it.fileType == "sticker" -> I18n.s(R.string.sticker)
                        it.fileType.isNotBlank() -> it.fileName
                        else -> ""
                    }
                }
            } ?: "",
            replyToSenderName = if (replyTo != null) replyToSenderName else "",
            forwarded = forwarded
        )
        // الرسالة بتظهر على طول بعلامة ساعة (pending). الكتابة في Firestore بتتحط في طابور محفوظ على التليفون،
        // فلو مفيش نت بتتبعت لوحدها أول ما النت يرجع حتى لو التطبيق اتقفل واتفتح.
        cacheInsertPending(MessageEntity.fromMessage(privateKey(chatId), message, true))
        val expiry = java.util.Date(System.currentTimeMillis() + 30L * 86400000L)
        val wireMessage = if (encPeer != null) message.copy(
            text = com.creatix.chatapp.util.E2ee.encrypt(context, encPeer, text),
            replyToText = if (message.replyToText.isNotBlank()) I18n.s(R.string.encrypted_message) else "",
            expireAt = expiry
        ) else message.copy(expireAt = expiry)

        // مستند الشات الأول (القواعد محتاجاه): لو موجود بنحدّث آخر رسالة من غير ما نلمس participants، ولو لأ بنعمله
        val chatFull = mapOf(
            "participants" to listOf(senderId, receiverId),
            "lastMessage" to previewText,
            "lastTimestamp" to messageTimestamp
        )
        val chatExists = try { chatRef.get(Source.CACHE).await().exists() } catch (e: Exception) { false } ||
            (withTimeoutOrNull(3000L) { try { chatRef.get(Source.SERVER).await().exists() } catch (e: Exception) { false } } ?: false)
        if (chatExists) {
            chatRef.update(mapOf("lastMessage" to previewText, "lastTimestamp" to messageTimestamp))
                .addOnFailureListener { chatRef.set(chatFull, SetOptions.merge()) }
        } else {
            chatRef.set(chatFull, SetOptions.merge())
        }

        if (awaitServer) {
            // من الـ worker: نستنى تأكيد السيرفر قبل ما نمسح الملف المحفوظ
            withTimeout(90_000L) { docRef.set(wireMessage).await() }
            cacheMarkSynced(privateKey(chatId), message.id)
            notifyReceiver(
                        context, senderId, receiverId,
                        if (encPeer != null) wireMessage.text else previewText,
                        previewKind = previewKind, previewArg = previewArg
                    )
        } else docRef.set(wireMessage)
            .addOnSuccessListener {
                bgScope.launch {
                    cacheMarkSynced(privateKey(chatId), message.id)
                    // بعد ما الرسالة اتسجلت على السيرفر، ابعت إشعار push للمستقبل
                    notifyReceiver(
                        context, senderId, receiverId,
                        if (encPeer != null) wireMessage.text else previewText,
                        previewKind = previewKind, previewArg = previewArg
                    )
                }
            }
            .addOnFailureListener { e ->
                android.util.Log.e("ChatRepository", "send failed", e)
                bgScope.launch { cacheRemovePending(privateKey(chatId), message.id) }
            }
    }

    /** تعديل نص رسالة في شات خاص (بيستخدمها صاحب الرسالة بس من الـ UI) */
    suspend fun editMessage(chatId: String, messageId: String, newText: String) {
        db.collection("chats").document(chatId)
            .collection("messages").document(messageId)
            .update(mapOf("text" to newText, "edited" to true))
            .await()
    }

    /** تحديد/إزالة تفاعل إيموجي على رسالة في شات خاص (emoji = null بتشيل تفاعل المستخدم) */
    suspend fun setMessageReaction(chatId: String, messageId: String, userId: String, emoji: String?) {
        val ref = db.collection("chats").document(chatId).collection("messages").document(messageId)
        if (emoji == null) {
            ref.update("reactions.$userId", com.google.firebase.firestore.FieldValue.delete()).await()
        } else {
            ref.update("reactions.$userId", emoji).await()
        }
    }

    /** حذف رسالة في شات خاص (حذف عند الطرفين، بيسيب أثر "تم حذف هذه الرسالة") */
    suspend fun deleteMessage(chatId: String, messageId: String) {
        db.collection("chats").document(chatId)
            .collection("messages").document(messageId)
            .update(
                mapOf(
                    "text" to "",
                    "deleted" to true,
                    "fileUrl" to "",
                    "fileName" to "",
                    "fileType" to ""
                )
            )
            .await()
    }

    /** تنبيه لصاحب الرسالة إن حد تفاعل عليها (شات خاص) */
    suspend fun notifyReaction(context: Context, me: String, owner: String, emoji: String) {
        if (owner.isBlank() || owner == me) return
        notifyReceiver(context, me, owner, I18n.s(R.string.reacted_message, emoji), kind = "reaction", emoji = emoji)
    }

    /**
     * بيجيب توكن المستقبل واسم المرسل، وبيبعت الإشعار مباشرة.
     * لو فشل الإرسال (النت مقطوع، التوكن قديم..) الرسالة نفسها متأثرتش، بنسجل الخطأ بس.
     */
    private suspend fun notifyReceiver(
        context: Context, senderId: String, receiverId: String, text: String,
        kind: String = "message", previewKind: String = "", previewArg: String = "",
        emoji: String = "", titleKind: String = "", name: String = "", groupName: String = ""
    ) {
        try {
            val receiverDoc = db.collection("users").document(receiverId).get().await()
            val receiverToken = receiverDoc.getString("fcmToken")
            if (receiverToken.isNullOrBlank()) {
                logDebug("no_token", "receiver $receiverId has no fcmToken saved")
                return
            }

            val senderDoc = db.collection("users").document(senderId).get().await()
            val senderName = senderDoc.getString("displayName")?.ifBlank { null } ?: I18n.s(R.string.new_message)

            val projectId = context.getString(R.string.project_id)
            FcmPushSender.sendNotification(
                context = context,
                projectId = projectId,
                targetToken = receiverToken,
                title = senderName,
                body = text,
                senderId = senderId,
                kind = kind,
                previewKind = previewKind,
                previewArg = previewArg,
                emoji = emoji,
                titleKind = titleKind,
                name = if (name.isNotBlank()) name else senderName,
                groupName = groupName
            )
            logDebug("success", "sent to $receiverId")
        } catch (e: Exception) {
            logDebug("error", e.message ?: e.toString())
        }
    }

    private fun logDebug(status: String, message: String) {
        db.collection("debug_logs").add(
            mapOf(
                "status" to status,
                "message" to message,
                "timestamp" to System.currentTimeMillis()
            )
        )
    }

    // ---------------------------------------------------------------
    // ميزة "بيكتب دلوقتي..." (Typing indicator)
    // ---------------------------------------------------------------

    /** بيسجل في مستند الشات إن اليوزر ده بيكتب دلوقتي أو خلص كتابة: typing.{uid} = true/false */
    fun setTyping(chatId: String, uid: String, isTyping: Boolean) {
        db.collection("chats").document(chatId)
            .set(mapOf("typing" to mapOf(uid to isTyping)), SetOptions.merge())
    }

    /** بيراقب هل "الطرف التاني" بيكتب دلوقتي ولا لأ */
    fun observeTyping(chatId: String, otherUid: String): Flow<Boolean> = callbackFlow {
        val listener = db.collection("chats").document(chatId)
            .addSnapshotListener { snapshot, error ->
                if (error != null) { close(error); return@addSnapshotListener }
                @Suppress("UNCHECKED_CAST")
                val typingMap = snapshot?.get("typing") as? Map<String, Boolean>
                trySend(typingMap?.get(otherUid) == true)
            }
        awaitClose { listener.remove() }
    }

    // ---------------------------------------------------------------
    // ميزة "عدد الرسائل الغير مقروءة" (Unread count) — تظهر في قائمة المحادثات
    // ---------------------------------------------------------------

    /** بيراقب عدد الرسائل اللي جاتلي في الشات ده ولسه ما اتفتحتش (seen = false) */
    fun observeUnreadCount(chatId: String, myUid: String): Flow<Int> = callbackFlow {
        val listener = db.collection("chats").document(chatId)
            .collection("messages")
            .whereEqualTo("receiverId", myUid)
            .whereEqualTo("seen", false)
            .addSnapshotListener { snapshot, error ->
                if (error != null) { close(error); return@addSnapshotListener }
                trySend(snapshot?.size() ?: 0)
            }
        awaitClose { listener.remove() }
    }

    // ---------------------------------------------------------------
    // ميزة "تمت القراءة" (Read receipts) — بونص بسيط بيفيد الإشعارات كمان
    // ---------------------------------------------------------------

    /** بيعلّم كل الرسائل اللي وصلتلي من الطرف التاني ولسه ما اتقرتش، على إنها اتقرت */
    suspend fun markMessagesAsSeen(chatId: String, myUid: String, messages: List<Message>) {
        val unseen = messages.filter { it.receiverId == myUid && !it.seen }
        if (unseen.isEmpty()) return

        try {
            val batch = db.batch()
            unseen.forEach { message ->
                val ref = db.collection("chats").document(chatId)
                    .collection("messages").document(message.id)
                batch.update(ref, "seen", true)
            }
            batch.commit().await()
        } catch (e: Exception) {
            // في وضع "الحذف بعد الاستلام" ممكن رسالة تكون اتمسحت من السيرفر قبل ما تتعلّم مقروءة — مش مشكلة
            e.printStackTrace()
        }
    }

    // ---------------------------------------------------------------
    // حذف الرسايل بعد الاستلام (Delete after delivery)
    // مطفي افتراضيًا من AppConfig.DELETE_AFTER_DELIVERY لحد ما نبني نظام الباك اب.
    // الفكرة: المستلم بيأكد الاستلام (deliveredTo) بعد ما الرسالة تتخزن فعلًا في كاش Room
    // على تليفونه، وبعدها بيمسح نسخة السيرفر فورًا — المسح إجباري عشان السيرفر ميتمليش،
    // وحماية الرسايل من الضياع جاية من باك اب Google Drive (مفعّل افتراضيًا)، مش من شرط هنا.
    // الشاتات الخاصة بس؛ الجروبات (العام والمخصص) مش بتتمسح أصلًا في الوضع ده.
    // ---------------------------------------------------------------

    /** رسايل أكدنا استلامها في الجلسة دي، عشان منكررش كتابة الإقرار مع كل لقطة */
    private val deliveredAckedIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** رسايل اتمسح نسخة السيرفر بتاعتها في الجلسة دي (عشان ما نكررش المسح مع كل تحديث) */
    private val prunedIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /**
     * هل اليوزر مفعّل الباك اب؟ (users/{uid}.backupEnabled — افتراضيًا لأ)
     * عند أي خطأ في القراءة بنرجع false — أمان: طالما مش متأكدين إن الباك اب شغال، منمسحش من السيرفر.
     */
    suspend fun isBackupEnabled(uid: String): Boolean {
        return try {
            db.collection("users").document(uid).get().await().getBoolean("backupEnabled") == true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    /** تفعيل/تعطيل باك اب Google Drive لليوزر — مستقل عن وضع الحذف بعد الاستلام */
    suspend fun setBackupEnabled(uid: String, enabled: Boolean) {
        db.collection("users").document(uid)
            .set(mapOf("backupEnabled" to enabled), SetOptions.merge())
            .await()
    }

    /**
     * بتتنادى بعد ما لقطة رسايل الشات الخاص تتكتب بنجاح في Room (وده شرط أساسي —
     * ممنوع نأكد استلام رسالة مش متخزنة محليًا). لكل رسالة جاية لي:
     * 1) بنكتب إقرار استلام deliveredTo على مستند الرسالة.
     * 2) بنمسح نسخة السيرفر فورًا (المسح إجباري).
     * لو الإقرار أو المسح فشل، الرسالة بتفضل على السيرفر وبنحاول تاني مع اللقطة الجاية
     * (أو بعد إعادة تشغيل التطبيق) — أمان أولًا: مسح غلط = فقدان رسالة للأبد.
     */
    /**
     * إقرار الاستلام ومسح نسخة السيرفر (DELETE_AFTER_DELIVERY).
     *
     * الأجهزة المربوطة (الويب) بتسجّل في users/{uid}.webDevices.<id>.chats.<chatId> آخر وقت وصلها في كل شات.
     * الرسالة بتفضل على السيرفر لحد ما كل الأجهزة المربوطة توصلها، وبعدها بتتمسح على طول.
     * ولو مفيش أجهزة مربوطة، بتتمسح زي الأول بعد ما الموبايل يستلمها.
     * أقصى مدة للاحتفاظ هي نفس قاعدة التطبيق: 30 يوم (expireAt) والـ Worker بيمسح بعدها.
     */
    private suspend fun ackAndPruneDelivered(chatId: String, myUid: String, entities: List<MessageEntity>) {
        if (!AppConfig.DELETE_AFTER_DELIVERY) return
        val incoming = entities.filter { it.receiverId == myUid && !it.deleted }
        if (incoming.isEmpty()) return

        // مقدرناش نقرا الأجهزة؟ منمسحش حاجة (أأمن من إني أمسح رسالة الويب لسه محتاجها)
        val devices = try { webDeviceAcks(myUid) } catch (e: Exception) { return }

        for (entity in incoming) {
            val ts = entity.sortTimestampMillis()
            val everyDeviceHasIt = devices.isEmpty() || devices.values.all { (it[chatId] ?: 0L) >= ts }
            if (!everyDeviceHasIt || entity.id in prunedIds) continue
            try {
                val ref = db.collection("chats").document(chatId)
                    .collection("messages").document(entity.id)
                // 1) إقرار الاستلام — بيحصل هنا بس، يعني بعد ما الكتابة في Room نجحت
                if (entity.id !in deliveredAckedIds) {
                    ref.update("deliveredTo", com.google.firebase.firestore.FieldValue.arrayUnion(myUid)).await()
                    deliveredAckedIds.add(entity.id)
                }
                // 2) مسح نسخة السيرفر — النسخة المحلية عند الطرفين هي الباقية (والباك اب لو مفعّل)
                ref.delete().await()
                prunedIds.add(entity.id)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    /** الأجهزة المربوطة بالويب: deviceId -> (chatId -> آخر وقت وصل ليه الجهاز في الشات ده) */
    private suspend fun webDeviceAcks(myUid: String): Map<String, Map<String, Long>> {
        val doc = db.collection("users").document(myUid).get().await()
        val raw = doc.get("webDevices") as? Map<*, *> ?: return emptyMap()
        val out = LinkedHashMap<String, Map<String, Long>>()
        for ((key, value) in raw) {
            val id = key as? String ?: continue
            val dev = value as? Map<*, *> ?: continue
            val chats = LinkedHashMap<String, Long>()
            (dev["chats"] as? Map<*, *>)?.forEach { (ck, cv) ->
                val chatKey = ck as? String
                val ts = (cv as? Number)?.toLong()
                if (chatKey != null && ts != null) chats[chatKey] = ts
            }
            out[id] = chats
        }
        return out
    }
    // ---------------------------------------------------------------
    // ميزة "بيكتب دلوقتي..." للجروب العام (ممكن أكتر من شخص يكتبوا مع بعض)
    // ---------------------------------------------------------------

    /** بيسجل/بيمسح اسم اليوزر من قائمة "بيكتبوا دلوقتي" بتاعة الجروب */
    fun setGroupTyping(uid: String, displayName: String, isTyping: Boolean) {
        val groupRef = db.collection("groups").document(GLOBAL_GROUP_ID)
        if (isTyping) {
            groupRef.set(mapOf("typing" to mapOf(uid to displayName)), SetOptions.merge())
        } else {
            groupRef.update("typing.$uid", com.google.firebase.firestore.FieldValue.delete())
                .addOnFailureListener { /* هيفشل لو المستند أو الفيلد مش موجود أصلاً، تجاهل */ }
        }
    }

    /** بيراقب أسماء كل اليوزرز (ما عدا أنا) اللي بيكتبوا دلوقتي في الجروب */
    fun observeGroupTyping(myUid: String): Flow<List<String>> = callbackFlow {
        val listener = db.collection("groups").document(GLOBAL_GROUP_ID)
            .addSnapshotListener { snapshot, error ->
                if (error != null) { close(error); return@addSnapshotListener }
                @Suppress("UNCHECKED_CAST")
                val typingMap = snapshot?.get("typing") as? Map<String, String>
                val names = typingMap
                    ?.filterKeys { it != myUid }
                    ?.values
                    ?.toList()
                    ?: emptyList()
                trySend(names)
            }
        awaitClose { listener.remove() }
    }

    // ---------------------------------------------------------------
    // ميزة "عدد رسائل الجروب الغير مقروءة"
    // ---------------------------------------------------------------

    /** بيراقب آخر وقت فتحت فيه الجروب (بيتسجل في groups/global_group/reads/{uid}) */
    fun observeGroupLastRead(myUid: String): Flow<Long> = callbackFlow {
        val ref = db.collection("groups").document(GLOBAL_GROUP_ID)
            .collection("reads").document(myUid)
        val listener = ref.addSnapshotListener { snapshot, error ->
            if (error != null) { close(error); return@addSnapshotListener }
            trySend(snapshot?.getLong("lastReadTimestamp") ?: 0L)
        }
        awaitClose { listener.remove() }
    }

    /** بتتنادى وقت ما اليوزر يفتح شاشة الجروب، بتسجل إنه شاف كل الرسائل لحد دلوقتي */
    suspend fun markGroupAsRead(myUid: String) {
        db.collection("groups").document(GLOBAL_GROUP_ID)
            .collection("reads").document(myUid)
            .set(mapOf("lastReadTimestamp" to System.currentTimeMillis()), SetOptions.merge())
            .await()
    }

    // ---------------------------------------------------------------
    // الجروب العام: بيضم كل المستخدمين المسجلين في قاعدة البيانات
    // ---------------------------------------------------------------

    /** بث لحظي لرسائل الجروب العام */
    fun observeGroupMessages(): Flow<List<GroupMessage>> {
        val query = db.collection("groups").document(GLOBAL_GROUP_ID)
            .collection("messages")
            .orderBy("timestamp", Query.Direction.ASCENDING)
        return observeCachedMessages(globalKey, query, groupMessageFromDoc(globalKey)) { it.toGroupMessage() }
    }

    /** إرسال رسالة في الجروب العام */
    suspend fun sendGroupMessage(
        context: Context,
        senderId: String,
        senderName: String,
        text: String,
        forwarded: Boolean = false,
        fileUrl: String = "",
        fileName: String = "",
        fileType: String = "",
        durationMs: Long = 0L,
        presetId: String? = null,
        awaitServer: Boolean = false
    ) {
        if (!canSend(context, senderId)) return
        val groupRef = db.collection("groups").document(GLOBAL_GROUP_ID)
        val previewText = when {
            text.isNotBlank() -> text
            fileType == "image" -> I18n.s(R.string.photo)
            fileType == "video" -> I18n.s(R.string.video)
            fileType == "audio" -> I18n.s(R.string.voice_note)
            fileType == "document" -> I18n.s(R.string.document)
            fileType == "sticker" -> I18n.s(R.string.sticker)
            else -> text
        }
        groupRef.set(mapOf("lastMessage" to previewText, "lastTimestamp" to System.currentTimeMillis()), SetOptions.merge())

        val docRef = if (presetId != null) groupRef.collection("messages").document(presetId) else groupRef.collection("messages").document()
        val message = GroupMessage(
            id = docRef.id,
            senderId = senderId,
            senderName = senderName,
            text = text,
            forwarded = forwarded,
            fileUrl = fileUrl,
            fileName = fileName,
            fileType = fileType,
            durationMs = durationMs
        )
        cacheInsertPending(MessageEntity.fromGroupMessage(globalKey, message, true))
        if (awaitServer) {
            withTimeout(90_000L) { docRef.set(message).await() }
            cacheMarkSynced(globalKey, message.id)
            notifyGroupMembers(context, senderId, senderName, previewText)
        } else docRef.set(message)
            .addOnSuccessListener {
                bgScope.launch {
                    cacheMarkSynced(globalKey, message.id)
                    notifyGroupMembers(context, senderId, senderName, previewText)
                }
            }
            .addOnFailureListener { e ->
                android.util.Log.e("ChatRepository", "group send failed", e)
                bgScope.launch { cacheRemovePending(globalKey, message.id) }
            }
    }

    /** تعديل نص رسالة في الجروب العام */
    suspend fun editGroupMessage(messageId: String, newText: String) {
        db.collection("groups").document(GLOBAL_GROUP_ID)
            .collection("messages").document(messageId)
            .update(mapOf("text" to newText, "edited" to true))
            .await()
    }

    /** تحديد/إزالة تفاعل إيموجي على رسالة في الجروب العام */
    suspend fun setGroupMessageReaction(messageId: String, userId: String, emoji: String?) {
        val ref = db.collection("groups").document(GLOBAL_GROUP_ID).collection("messages").document(messageId)
        if (emoji == null) {
            ref.update("reactions.$userId", com.google.firebase.firestore.FieldValue.delete()).await()
        } else {
            ref.update("reactions.$userId", emoji).await()
        }
    }

    /** حذف رسالة في الجروب العام */
    suspend fun deleteGroupMessage(messageId: String) {
        db.collection("groups").document(GLOBAL_GROUP_ID)
            .collection("messages").document(messageId)
            .update(
                mapOf(
                    "text" to "",
                    "deleted" to true,
                    "fileUrl" to "",
                    "fileName" to "",
                    "fileType" to ""
                )
            )
            .await()
    }

    /**
     * بيجيب كل اليوزرز المسجلين (ما عدا المرسل)، وبيبعتلهم كلهم إشعار push بالتوازي.
     * لو فشل الإرسال لواحد منهم (توكن قديم مثلاً)، الباقي بيكمل عادي.
     */
    private suspend fun notifyGroupMembers(context: Context, senderId: String, senderName: String, text: String) {
        try {
            FcmPushSender.sendToTopic(
                context = context,
                projectId = context.getString(R.string.project_id),
                topic = "global_group",
                title = senderName,
                body = text,
                senderId = senderId,
                titleKind = "global",
                name = senderName
            )
            logDebug("success", "group topic notification sent by $senderId")
        } catch (e: Exception) {
            logDebug("error", e.message ?: e.toString())
        }
    }

    // ---------------------------------------------------------------
    // الجروبات المخصصة (Custom Groups) — أي مستخدم يقدر يعمل جروب ويختار أعضاءه
    // ---------------------------------------------------------------

    /** بيراقب كل الجروبات المخصصة اللي أنا عضو فيها */
    fun observeMyCustomGroups(myUid: String): Flow<List<ChatGroup>> = callbackFlow {
        val listener = db.collection("custom_groups")
            .whereArrayContains("memberIds", myUid)
            .addSnapshotListener { snapshot, error ->
                if (error != null) { close(error); return@addSnapshotListener }
                val groups = snapshot?.documents
                    ?.mapNotNull { it.toObject(ChatGroup::class.java) }
                    ?.sortedByDescending { it.lastTimestamp }
                    ?: emptyList()
                // اشتراك في إشعارات كل جروب أنا عضو فيه (من غير ما نكشف توكنات حد)
                groups.forEach {
                    com.google.firebase.messaging.FirebaseMessaging.getInstance().subscribeToTopic("cg_${it.id}")
                }
                trySend(groups)
            }
        awaitClose { listener.remove() }
    }

    /** بيجيب جروب مخصص واحد بالـ id (لاسترجاع شاشة الجروب بعد ما النظام يعيد تشغيل العملية) */
    suspend fun getCustomGroup(groupId: String): ChatGroup? = try {
        db.collection("custom_groups").document(groupId).get().await().toObject(ChatGroup::class.java)
    } catch (e: Exception) {
        e.printStackTrace()
        null
    }

    /** بيعمل جروب جديد، وبيحط صاحب الجروب نفسه ضمن الأعضاء والمشرفين تلقائيًا */
    suspend fun createCustomGroup(
        name: String,
        ownerId: String,
        memberIds: List<String>,
        perms: Map<String, String> = emptyMap(),
        disappearMs: Long = 0L
    ): String {
        val docRef = db.collection("custom_groups").document()
        val allMembers = (memberIds + ownerId).distinct()
        val group = ChatGroup(
            id = docRef.id,
            name = name,
            ownerId = ownerId,
            memberIds = allMembers,
            adminIds = listOf(ownerId),
            photoUrl = "",
            bio = "",
            lastMessage = "",
            lastTimestamp = System.currentTimeMillis(),
            // زي واتساب: مفيش موافقة مشرف في الأول، والاذونات الافتراضية زي واتساب
            joinApproval = false,
            permAddMembers = perms["permAddMembers"] ?: "all",
            permInviteShare = perms["permInviteShare"] ?: "admins",
            permSendHistory = perms["permSendHistory"] ?: "all",
            permEditSettings = perms["permEditSettings"] ?: "all",
            permAppointAdmins = perms["permAppointAdmins"] ?: "admins",
            onlyAdminsSend = perms["onlyAdminsSend"] == "admins",
            disappearMs = disappearMs,
            disappearSince = if (disappearMs > 0) System.currentTimeMillis() else 0L,
            memberSince = allMembers.associateWith { System.currentTimeMillis() }
        )
        docRef.set(group).await()
        return docRef.id
    }

    /** قناة = جروب المشرفين بس هم اللي بينشروا، وبكود دعوة بيدخل منه المتابعين من غير موافقة */
    suspend fun makeChannel(groupId: String) {
        val chars = "abcdefghijkmnpqrstuvwxyz23456789"
        val r = java.security.SecureRandom()
        val code = (1..8).map { chars[r.nextInt(chars.length)] }.joinToString("")
        db.collection("custom_groups").document(groupId)
            .update(mapOf("onlyAdminsSend" to true, "joinApproval" to false)).await()
        setCustomGroupInviteCode(groupId, code)
    }

    /** بيغيّر صورة بروفايل الجروب (مشرفين بس) */
    suspend fun updateCustomGroupPhoto(groupId: String, photoUrl: String) {
        db.collection("custom_groups").document(groupId)
            .update("photoUrl", photoUrl).await()
    }

    /** بيغيّر اسم الجروب (حسب إذن تعديل إعدادات المجموعة) */
    suspend fun updateCustomGroupName(groupId: String, name: String) {
        db.collection("custom_groups").document(groupId).update("name", name.trim()).await()
    }

    /** بيغيّر بايو الجروب (مشرفين بس) */
    suspend fun updateCustomGroupBio(groupId: String, bio: String) {
        db.collection("custom_groups").document(groupId)
            .update("bio", bio).await()
    }

    /**
     * بيضيف أعضاء جدد للجروب. مين مسموح له بيتحدد من إذن المجموعة (permAddMembers)
     * والـ Firestore rules بترفض أي حد مش مسموح له.
     * بنسجّل وقت انضمام كل عضو جديد عشان إذن "سجل الرسايل" يشتغل.
     */
    suspend fun addMembersToCustomGroup(groupId: String, newMemberIds: List<String>) {
        if (newMemberIds.isEmpty()) return
        val now = System.currentTimeMillis()
        val data = mutableMapOf<String, Any>(
            "memberIds" to com.google.firebase.firestore.FieldValue.arrayUnion(*newMemberIds.toTypedArray())
        )
        newMemberIds.forEach { data["memberSince.$it"] = now }
        db.collection("custom_groups").document(groupId).update(data).await()
    }

    /** بيغيّر إذن من أذونات المجموعة (permAddMembers / permInviteShare / permSendHistory / permEditSettings) */
    suspend fun setCustomGroupPermission(groupId: String, field: String, value: String) {
        db.collection("custom_groups").document(groupId).update(field, value).await()
    }

    /** موافقة المشرف على الانضمام (true/false) */
    suspend fun setCustomGroupJoinApproval(groupId: String, value: Boolean) {
        db.collection("custom_groups").document(groupId).update("joinApproval", value).await()
    }

    /** كود الدعوة بقى في مستند خاص: المشرفين بس (أو الكل لو الإذن مفتوح) يقدروا يقراوه */
    suspend fun setCustomGroupInviteCode(groupId: String, code: String) {
        db.collection("custom_groups").document(groupId).collection("private").document("invite")
            .set(mapOf("code" to code)).await()
    }

    suspend fun demoteCustomGroupAdmin(groupId: String, uid: String) {
        db.collection("custom_groups").document(groupId)
            .update("adminIds", com.google.firebase.firestore.FieldValue.arrayRemove(uid)).await()
    }

    suspend fun setCustomGroupCommunity(groupId: String, name: String) {
        db.collection("custom_groups").document(groupId).update("community", name.trim().take(30)).await()
    }

    suspend fun setCustomGroupOnlyAdminsSend(groupId: String, value: Boolean) {
        db.collection("custom_groups").document(groupId).update("onlyAdminsSend", value).await()
    }

    suspend fun setCustomGroupMemberTag(groupId: String, uid: String, tag: String) {
        db.collection("custom_groups").document(groupId).update(
            if (tag.isBlank()) mapOf("tags.$uid" to com.google.firebase.firestore.FieldValue.delete()) else mapOf("tags.$uid" to tag.take(20))
        ).await()
    }

    /** سطر "فلان ضاف / خرج" جوه الشات (من غير إشعار) */
    suspend fun postCustomGroupSystemLine(groupId: String, myUid: String, myName: String, text: String) {
        try {
            db.collection("custom_groups").document(groupId).collection("messages").add(
                GroupMessage(senderId = myUid, senderName = myName, text = text, fileType = "system")
            ).await()
        } catch (e: Exception) { e.printStackTrace() }
    }

    /** خروج عضو من الجروب، أو صاحب الجروب بيشيل عضو */
    suspend fun removeCustomGroupMember(groupId: String, uid: String) {
        db.collection("custom_groups").document(groupId).update(
            mapOf(
                "memberIds" to com.google.firebase.firestore.FieldValue.arrayRemove(uid),
                "adminIds" to com.google.firebase.firestore.FieldValue.arrayRemove(uid)
            )
        ).await()
        com.creatix.chatapp.util.E2ee.appContext?.let { com.creatix.chatapp.util.E2eeGroup.rotate(it, groupId) }
    }

    /** بيخلي عضو في الجروب مشرف (صاحب الجروب بس) */
    suspend fun promoteCustomGroupMember(groupId: String, uid: String) {
        db.collection("custom_groups").document(groupId)
            .update("adminIds", com.google.firebase.firestore.FieldValue.arrayUnion(uid))
            .await()
    }

    /** بيحذف الجروب نهائيًا (صاحب الجروب بس) */
    suspend fun deleteCustomGroup(groupId: String) {
        db.collection("custom_groups").document(groupId).delete().await()
    }

    /** بث لحظي لرسائل جروب مخصص معين */
    fun observeCustomGroupMessages(groupId: String): Flow<List<GroupMessage>> {
        val key = customGroupKey(groupId)
        val query = db.collection("custom_groups").document(groupId)
            .collection("messages")
            .orderBy("timestamp", Query.Direction.ASCENDING)
        val inner = observeCachedMessages(key, query, groupMessageFromDoc(key)) { it.toGroupMessage() }
        return kotlinx.coroutines.flow.flow {
            E2ee_prefetch(groupId)
            emitAll(inner.onEach { list ->
                val c = com.creatix.chatapp.util.E2ee.appContext
                if (c != null) list.filter { com.creatix.chatapp.util.E2eeMedia.isEncrypted(it.fileUrl) }.forEach { m ->
                    bgScope.launch { com.creatix.chatapp.util.E2eeMedia.resolve(c, key, m.id, m.fileUrl, m.fileName, groupId) }
                }
            })
        }
    }

    private suspend fun E2ee_prefetch(groupId: String) {
        val c = com.creatix.chatapp.util.E2ee.appContext ?: return
        com.creatix.chatapp.util.E2eeGroup.fetchKeys(c, groupId)
    }

    /** إرسال رسالة في جروب مخصص */
    suspend fun sendCustomGroupMessage(
        context: Context,
        groupId: String,
        senderId: String,
        senderName: String,
        text: String,
        forwarded: Boolean = false,
        fileUrl: String = "",
        fileName: String = "",
        fileType: String = "",
        durationMs: Long = 0L,
        presetId: String? = null,
        awaitServer: Boolean = false
    ) {
        if (!canSend(context, senderId)) return
        val groupRef = db.collection("custom_groups").document(groupId)
        val enc = if (com.creatix.chatapp.util.E2ee.enabled(context) && text.isNotBlank() && fileType.isBlank())
            com.creatix.chatapp.util.E2eeGroup.prepareSend(context, groupId) else null
        val previewText = when {
            text.isNotBlank() -> if (enc != null) I18n.s(R.string.encrypted_message) else text
            fileType == "image" -> I18n.s(R.string.photo)
            fileType == "video" -> I18n.s(R.string.video)
            fileType == "audio" -> I18n.s(R.string.voice_note)
            fileType == "document" -> I18n.s(R.string.document)
            fileType == "sticker" -> I18n.s(R.string.sticker)
            else -> text
        }
        groupRef.set(
            mapOf("lastMessage" to previewText, "lastTimestamp" to System.currentTimeMillis()),
            SetOptions.merge()
        )

        val docRef = if (presetId != null) groupRef.collection("messages").document(presetId) else groupRef.collection("messages").document()
        val message = GroupMessage(
            id = docRef.id,
            senderId = senderId,
            senderName = senderName,
            text = text,
            forwarded = forwarded,
            fileUrl = fileUrl,
            fileName = fileName,
            fileType = fileType,
            durationMs = durationMs
        )
        cacheInsertPending(MessageEntity.fromGroupMessage(customGroupKey(groupId), message, true))
        val wireMessage = if (enc != null) message.copy(text = com.creatix.chatapp.util.E2eeGroup.encryptSigned(context, groupId, enc.first, enc.second, text)) else message
        if (awaitServer) {
            withTimeout(90_000L) { docRef.set(wireMessage).await() }
            cacheMarkSynced(customGroupKey(groupId), message.id)
            notifyCustomGroupMembers(context, groupId, senderId, senderName, if (enc != null) wireMessage.text else previewText)
        } else docRef.set(wireMessage)
            .addOnSuccessListener {
                bgScope.launch {
                    cacheMarkSynced(customGroupKey(groupId), message.id)
                    notifyCustomGroupMembers(context, groupId, senderId, senderName, if (enc != null) wireMessage.text else previewText)
                }
            }
            .addOnFailureListener { e ->
                android.util.Log.e("ChatRepository", "group send failed", e)
                bgScope.launch { cacheRemovePending(customGroupKey(groupId), message.id) }
            }
    }

    /** تعديل نص رسالة في جروب مخصص */
    suspend fun editCustomGroupMessage(groupId: String, messageId: String, newText: String) {
        db.collection("custom_groups").document(groupId)
            .collection("messages").document(messageId)
            .update(mapOf("text" to newText, "edited" to true))
            .await()
    }

    /** تحديد/إزالة تفاعل إيموجي على رسالة في جروب مخصص */
    suspend fun setCustomGroupMessageReaction(groupId: String, messageId: String, userId: String, emoji: String?) {
        val ref = db.collection("custom_groups").document(groupId).collection("messages").document(messageId)
        if (emoji == null) {
            ref.update("reactions.$userId", com.google.firebase.firestore.FieldValue.delete()).await()
        } else {
            ref.update("reactions.$userId", emoji).await()
        }
    }

    /** حذف رسالة في جروب مخصص */
    suspend fun deleteCustomGroupMessage(groupId: String, messageId: String) {
        db.collection("custom_groups").document(groupId)
            .collection("messages").document(messageId)
            .update(
                mapOf(
                    "text" to "",
                    "deleted" to true,
                    "fileUrl" to "",
                    "fileName" to "",
                    "fileType" to ""
                )
            )
            .await()
    }

    /** بيبعت إشعار push لكل أعضاء الجروب المخصص ما عدا اللي بعت الرسالة */
    private suspend fun notifyCustomGroupMembers(
        context: Context,
        groupId: String,
        senderId: String,
        senderName: String,
        text: String
    ) {
        try {
            val groupDoc = db.collection("custom_groups").document(groupId).get().await()
            val groupName = groupDoc.getString("name") ?: I18n.s(R.string.group)
            val members = (groupDoc.get("memberIds") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
            // إشعار لكل عضو على حدة (مش topic): العضو الجديد بيوصله إشعار من أول رسالة
            // حتى لو لسه مفتحش التطبيق مرة عشان يشترك في الـ topic
            val projectId = context.getString(R.string.project_id)
            var sent = 0
            members.filter { it != senderId }.forEach { uid ->
                try {
                    val token = db.collection("users").document(uid).get().await().getString("fcmToken")
                    if (!token.isNullOrBlank()) {
                        FcmPushSender.sendNotification(
                            context = context,
                            projectId = projectId,
                            targetToken = token,
                            title = senderName,
                            body = text,
                            senderId = senderId,
                            groupKey = "cg_$groupId",
                            titleKind = "group",
                            name = senderName,
                            groupName = groupName
                        )
                        sent++
                    }
                } catch (e: Exception) {
                    logDebug("error", "group push to $uid failed: ${e.message}")
                }
            }
            logDebug("success", "custom group notification sent to $sent members by $senderId")
        } catch (e: Exception) {
            logDebug("error", e.message ?: e.toString())
        }
    }

    /** بيسجل/بيمسح اسم اليوزر من قائمة "بيكتبوا دلوقتي" بتاعة جروب مخصص */
    fun setCustomGroupTyping(groupId: String, uid: String, displayName: String, isTyping: Boolean) {
        val groupRef = db.collection("custom_groups").document(groupId)
        if (isTyping) {
            groupRef.set(mapOf("typing" to mapOf(uid to displayName)), SetOptions.merge())
        } else {
            groupRef.update("typing.$uid", com.google.firebase.firestore.FieldValue.delete())
                .addOnFailureListener { /* تجاهل لو مش موجودة أصلاً */ }
        }
    }

    /** بيراقب أسماء كل اليوزرز (ما عدا أنا) اللي بيكتبوا دلوقتي في جروب مخصص */
    fun observeCustomGroupTyping(groupId: String, myUid: String): Flow<List<String>> = callbackFlow {
        val listener = db.collection("custom_groups").document(groupId)
            .addSnapshotListener { snapshot, error ->
                if (error != null) { close(error); return@addSnapshotListener }
                @Suppress("UNCHECKED_CAST")
                val typingMap = snapshot?.get("typing") as? Map<String, String>
                val names = typingMap
                    ?.filterKeys { it != myUid }
                    ?.values
                    ?.toList()
                    ?: emptyList()
                trySend(names)
            }
        awaitClose { listener.remove() }
    }

    /** بيراقب آخر وقت فتحت فيه الجروب المخصص ده (بيتسجل في custom_groups/{id}/reads/{uid}) */
    fun observeCustomGroupLastRead(groupId: String, myUid: String): Flow<Long> = callbackFlow {
        val ref = db.collection("custom_groups").document(groupId)
            .collection("reads").document(myUid)
        val listener = ref.addSnapshotListener { snapshot, error ->
            if (error != null) { close(error); return@addSnapshotListener }
            trySend(snapshot?.getLong("lastReadTimestamp") ?: 0L)
        }
        awaitClose { listener.remove() }
    }

    /** بتتنادى وقت ما اليوزر يفتح شاشة الجروب المخصص، بتسجل إنه شاف كل الرسائل لحد دلوقتي */
    suspend fun markCustomGroupAsRead(groupId: String, myUid: String) {
        db.collection("custom_groups").document(groupId)
            .collection("reads").document(myUid)
            .set(mapOf("lastReadTimestamp" to System.currentTimeMillis()), SetOptions.merge())
            .await()
    }
}
