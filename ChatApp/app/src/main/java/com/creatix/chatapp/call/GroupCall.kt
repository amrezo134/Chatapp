package com.creatix.chatapp.call

import android.content.Context
import android.util.Log
import com.creatix.chatapp.config.AppConfig
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * مكالمة جماعية (سقف 8 أفراد):
 * - مستند `calls/{callId}` في Firestore فيه القناة والأعضاء (الأعضاء بس يقدروا يقرأوه بقواعد Firebase).
 * - الـ Worker بيرن على كل الأعضاء في طلب واحد `/call/ring`.
 * - التوكن بيتطلع من `/call/token` بـcallId، والـWorker بيتأكد إن الطالب عضو.
 */
object GroupCall {

    private const val TAG = "GroupCall"
    const val MAX_PARTICIPANTS = 6

    private fun newId(): String = "g" + UUID.randomUUID().toString().replace("-", "").take(20)

    /** بينشئ المستند ويرن على الأعضاء ويبدأ المكالمة للمتصل */
    suspend fun start(
        context: Context,
        memberUids: List<String>,
        memberNames: Map<String, String>,
        video: Boolean,
        myName: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val me = FirebaseAuth.getInstance().currentUser?.uid ?: return@withContext Result.failure(Exception("مش مسجل دخول"))
            val members = (listOf(me) + memberUids.filter { it != me }).distinct().take(MAX_PARTICIPANTS)
            if (members.size < 2) return@withContext Result.failure(Exception("اختار حد واحد على الأقل"))
            val callId = newId()
            val channel = "call_g_$callId"
            val now = System.currentTimeMillis()
            FirebaseFirestore.getInstance().collection("calls").document(callId).set(
                mapOf(
                    "channel" to channel,
                    "from" to me,
                    "fromName" to myName,
                    "video" to video,
                    "members" to members,
                    // أنا مدخل من أول لحظة، والباقي محجوزلهم وقت
                    "admitted" to listOf(me),
                    "seatExpires" to members.filter { it != me }.associateWith { now + CallSeats.RESERVE_MS },
                    "status" to "ringing",
                    "createdAt" to now
                )
            ).await()

            // رنة واحدة لكل الأعضاء من الـWorker
            try {
                ring(context, callId, channel, video, myName, members.filter { it != me })
            } catch (e: Exception) {
                Log.w(TAG, "ring failed: ${e.message}")
            }

            CallManager.startGroup(context, callId, channel, video, memberNames + (me to myName))
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "start failed: ${e.message}")
            Result.failure(e)
        }
    }

    private suspend fun ring(
        context: Context,
        callId: String,
        channel: String,
        video: Boolean,
        fromName: String,
        members: List<String>
    ) {
        val idToken = FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token.orEmpty()
        val conn = (URL("${AppConfig.WORKER_BASE_URL}/call/ring").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Authorization", "Bearer $idToken")
        }
        val payload = JSONObject()
            .put("callId", callId)
            .put("channel", channel)
            .put("video", video)
            .put("fromName", fromName)
            .put("members", JSONArray(members))
        conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        conn.disconnect()
        Log.d(TAG, "ring result $code ${text.take(200)}")
    }

    /**
     * تحويل مكالمة فردية لمكالمة جماعية: بنعمل مستند للمكالمة على نفس القناة الشغالة
     * بنفس الطرفين، وبعد كده نقدر نضيف تالت على نفس القناة من غير ما حد يعيد الدخول.
     */
    suspend fun promoteToOne(
        context: Context,
        channel: String,
        peerUid: String,
        peerName: String,
        myName: String,
        video: Boolean
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val me = FirebaseAuth.getInstance().currentUser?.uid
                ?: return@withContext Result.failure(Exception("مش مسجل دخول"))
            if (channel.isBlank() || peerUid.isBlank() || peerUid == me) {
                return@withContext Result.failure(Exception("مش قادر أحوّلها لمكالمة جماعية"))
            }
            val callId = newId()
            // القناة لازم تكون قناة المكالمة الشغالة نفسها، مش قناة أي حد تاني
            if (!CallSeats.promotionChannelOk(me, peerUid, channel)) {
                return@withContext Result.failure(Exception("مش قادر أحوّلها لمكالمة جماعية"))
            }
            FirebaseFirestore.getInstance().collection("calls").document(callId).set(
                mapOf(
                    "channel" to channel,
                    "from" to me,
                    "fromName" to myName,
                    "video" to video,
                    "members" to listOf(me, peerUid),
                    // الاتنين كانوا في المكالمة فعلاً، فمفيش حجز محتاج وقت
                    "admitted" to listOf(me, peerUid),
                    "seatExpires" to emptyMap<String, Long>(),
                    "status" to "connected",
                    "createdAt" to System.currentTimeMillis()
                )
            ).await()
            Result.success(callId)
        } catch (e: Exception) {
            Log.e(TAG, "promote failed: ${e.message}")
            Result.failure(e)
        }
    }

    /**
     * إضافة أعضاء لمكالمة شغالة. المعاملة هي اللي بتحمي السقف: لو اتنين ضافوا في نفس اللحظة،
     * فايرستور بيسلسل المعاملات فمجموع الأعضاء ما يعديش ٦.
     * اللي بيتضاف بيوصله رنة ولازم يقبل بنفسه، مفيش دخول تلقائي، ولو كان في مكالمة تانية بيترد عليه مشغول.
     */
    suspend fun addParticipants(
        context: Context,
        callId: String,
        channel: String,
        video: Boolean,
        fromName: String,
        uids: List<String>
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        try {
            val me = FirebaseAuth.getInstance().currentUser?.uid
                ?: return@withContext Result.failure(Exception("مش مسجل دخول"))
            val wanted = uids.filter { it.isNotBlank() && it != me }.distinct()
            if (wanted.isEmpty()) return@withContext Result.failure(Exception("اختار حد الأول"))
            val docRef = FirebaseFirestore.getInstance().collection("calls").document(callId)
            var added: List<String> = emptyList()
            var wasFull = false
            FirebaseFirestore.getInstance().runTransaction { t ->
                val snap = t.get(docRef)
                val members = (snap.get("members") as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
                val fresh = wanted.filter { it !in members }
                if (fresh.isNotEmpty() && !CallSeats.canReserve(members.size, 1)) wasFull = true
                val room = (CallSeats.MAX - members.size).coerceAtLeast(0)
                added = fresh.take(room)
                if (added.isNotEmpty()) {
                    val now = System.currentTimeMillis()
                    val until = (snap.get("seatExpires") as? Map<*, *>)
                        ?.mapNotNull { (k, v) -> (k as? String)?.let { key -> key to ((v as? Number)?.toLong() ?: 0L) } }
                        ?.toMap() ?: emptyMap()
                    // بنكتب admitted صريح (نفس القايمة الحالية) عشان المستندات القديمة
                    // اللي مفيهاش الحقل تتحول للشكل الجديد من غير ما حد يدخل بالغلط
                    val admittedNow = (snap.get("admitted") as? List<*>)?.mapNotNull { it as? String } ?: members
                    t.update(
                        docRef,
                        mapOf(
                            "members" to members + added,
                            "admitted" to admittedNow,
                            // كل دعوة جديدة ليها وقت، وبعديه المقعد يتفرغ لو محدش دخل
                            "seatExpires" to (until + added.associateWith { now + CallSeats.RESERVE_MS })
                        )
                    )
                }
                added
            }.await()
            if (added.isEmpty()) {
                return@withContext Result.failure(
                    Exception(if (wasFull) "المكالمة كاملة ($MAX_PARTICIPANTS)" else "الناس دي معاك في المكالمة")
                )
            }
            // رنة للمضافين بس، على نفس القناة الشغالة
            try {
                ring(context, callId, channel, video, fromName, added)
            } catch (e: Exception) {
                Log.w(TAG, "add ring failed: ${e.message}")
            }
            Result.success(added)
        } catch (e: Exception) {
            Log.e(TAG, "addParticipants failed: ${e.message}")
            Result.failure(e)
        }
    }

    /**
     * الدخول: المدعو بيثبت مقعده قبل ما يطلب توكن. بعد كده المقعد ده ما يتفرغش أبدًا،
     * فلو صاحب المكالمة حاول يفرغه في نفس اللحظة، واحد بس من الاتنين هينجح.
     */
    suspend fun admit(context: Context, callId: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val me = FirebaseAuth.getInstance().currentUser?.uid ?: return@withContext false
            val docRef = FirebaseFirestore.getInstance().collection("calls").document(callId)
            var ok = false
            FirebaseFirestore.getInstance().runTransaction { t ->
                val snap = t.get(docRef)
                val members = (snap.get("members") as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
                val rawAdmitted = snap.get("admitted") as? List<*>
                val fieldMissing = !snap.contains("admitted")
                val admitted = CallSeats.admittedSet(rawAdmitted?.mapNotNull { it as? String }, members, fieldMissing)
                val until = (snap.get("seatExpires") as? Map<*, *>)
                    ?.mapNotNull { (k, v) -> (k as? String)?.let { key -> key to ((v as? Number)?.toLong() ?: 0L) } }
                    ?.toMap() ?: emptyMap()
                ok = CallSeats.canAdmit(
                    isMember = me in members,
                    alreadyAdmitted = me in admitted,
                    reservedUntil = until[me],
                    now = System.currentTimeMillis()
                )
                if (ok && !fieldMissing) t.update(docRef, "admitted", admitted.toList() + me)
                ok
            }.await()
            ok
        } catch (e: Exception) {
            Log.e(TAG, "admit failed: ${e.message}")
            false
        }
    }

    /**
     * كشف مقاعد المكالمة: رقم أجورا لكل عضو، عشان التطبيق يسمّي ويكتم الصح
     * لما حد جديد يدخل أو حد يترجع للمكالمة بعد ما دخلها الأول.
     */
    suspend fun fetchSeats(callId: String): Result<Map<Int, String>> = withContext(Dispatchers.IO) {
        if (callId.isBlank()) return@withContext Result.success(emptyMap())
        try {
            val idToken = FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token.orEmpty()
            val conn = (URL("${AppConfig.WORKER_BASE_URL}/call/seats").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 15_000
                readTimeout = 15_000
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Authorization", "Bearer $idToken")
            }
            conn.outputStream.use { it.write(JSONObject().put("callId", callId).toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            conn.disconnect()
            if (code !in 200..299) return@withContext Result.failure(Exception("seats $code"))
            val out = mutableMapOf<Int, String>()
            JSONObject(text).optJSONArray("seats")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val account = o.optString("uid")
                    val agora = o.optInt("agora", 0)
                    if (account.isNotBlank() && agora != 0) out[agora] = account
                }
            }
            Result.success(out)
        } catch (e: Exception) {
            Log.w(TAG, "fetchSeats failed: ${e.message}")
            Result.failure(e)
        }
    }

    /**
     * الخروج من مكالمة جماعية: الطلب بيروح للـWorker، اللي بيشيل إذن أجورا بتاع
     * اللي خارج الأول (لحد ما أطول توكن ممكن يكون معاه يخلص)، وبعد كده بس بيفرّغ
     * مقعده. لو الإذن ما اتشالشش، المقعد بيفضل محجوز والمكالمة تكمل زي ما هي.
     */
    suspend fun requestLeave(callId: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (callId.isBlank()) return@withContext Result.success(Unit)
        try {
            val idToken = FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token.orEmpty()
            val conn = (URL("${AppConfig.WORKER_BASE_URL}/call/leave").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Authorization", "Bearer $idToken")
            }
            val payload = JSONObject().put("callId", callId)
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            conn.disconnect()
            Log.d(TAG, "leave result $code ${text.take(200)}")
            if (code in 200..299) Result.success(Unit) else Result.failure(Exception("leave $code"))
        } catch (e: Exception) {
            Log.w(TAG, "requestLeave failed: ${e.message}")
            Result.failure(e)
        }
    }

    /**
     * تفريغ أماكن الدعوات اللي محدش رد عليها أو اللي اترفضت أو كانت مشغولة.
     * القواعد بتسمح بالشيل لصاحب المكالمة بس، وده اللي بيتنادى من عنده.
     * اللي اتشال ومحاولش يدخل بعد كده مش هيلاقي توكن (الـWorker بيرفض غير الأعضاء).
     */
    suspend fun releaseMembers(callId: String, uids: List<String>): Result<Unit> = withContext(Dispatchers.IO) {
        if (callId.isBlank() || uids.isEmpty()) return@withContext Result.success(Unit)
        try {
            val db = FirebaseFirestore.getInstance()
            val docRef = db.collection("calls").document(callId)
            db.runTransaction { t ->
                val snap = t.get(docRef)
                val members = (snap.get("members") as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
                val rawAdmitted = snap.get("admitted") as? List<*>
                val admitted = CallSeats.admittedSet(
                    rawAdmitted?.mapNotNull { it as? String },
                    members,
                    fieldMissing = !snap.contains("admitted")
                )
                val until = (snap.get("seatExpires") as? Map<*, *>)
                    ?.mapNotNull { (k, v) -> (k as? String)?.let { key -> key to ((v as? Number)?.toLong() ?: 0L) } }
                    ?.toMap() ?: emptyMap()
                // اللي دخل ما بيتشالش أبدًا، حتى لو وقته خلص
                val drop = CallSeats.releasable(members, admitted, uids, until, System.currentTimeMillis())
                if (drop.isNotEmpty()) {
                    t.update(
                        docRef,
                        mapOf(
                            "members" to members.filter { it !in drop },
                            "seatExpires" to until.filterKeys { it !in drop }
                        )
                    )
                }
                drop
            }.await()
            Result.success(Unit)
        } catch (e: Exception) {
            Log.w(TAG, "release failed: ${e.message}")
            Result.failure(e)
        }
    }

    /** إنهاء المكالمة في المستند عشان تختفي من أي قائمة (اختياري ومش مؤثر على الصوت) */
    suspend fun markEnded(callId: String) {
        if (callId.isBlank()) return
        try {
            FirebaseFirestore.getInstance().collection("calls").document(callId)
                .update(mapOf("status" to "ended", "endedAt" to System.currentTimeMillis()))
                .await()
        } catch (e: Exception) {
            Log.w(TAG, "markEnded failed: ${e.message}")
        }
    }
}
