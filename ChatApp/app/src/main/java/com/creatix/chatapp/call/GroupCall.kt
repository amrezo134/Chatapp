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
            FirebaseFirestore.getInstance().collection("calls").document(callId).set(
                mapOf(
                    "channel" to channel,
                    "from" to me,
                    "fromName" to myName,
                    "video" to video,
                    "members" to members,
                    "status" to "ringing",
                    "createdAt" to System.currentTimeMillis()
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
            FirebaseFirestore.getInstance().collection("calls").document(callId).set(
                mapOf(
                    "channel" to channel,
                    "from" to me,
                    "fromName" to myName,
                    "video" to video,
                    "members" to listOf(me, peerUid),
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
                val room = (MAX_PARTICIPANTS - members.size).coerceAtLeast(0)
                if (room == 0) wasFull = true
                added = fresh.take(room)
                if (added.isNotEmpty()) t.update(docRef, "members", members + added)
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
                val keep = members.filter { it !in uids }
                if (keep.size != members.size) t.update(docRef, "members", keep)
                keep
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
