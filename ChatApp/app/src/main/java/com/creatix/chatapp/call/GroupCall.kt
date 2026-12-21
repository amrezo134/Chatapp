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
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/**
 * مكالمة جماعية (سقف 8 أفراد):
 * - مستند `calls/{callId}` في Firestore فيه القناة والأعضاء (الأعضاء بس يقدروا يقرأوه بقواعد Firebase).
 * - الـ Worker بيرن على كل الأعضاء في طلب واحد `/call/ring`.
 * - التوكن بيتطلع من `/call/token` بـcallId، والـWorker بيتأكد إن الطالب عضو.
 */
object GroupCall {

    private const val TAG = "GroupCall"
    const val MAX_PARTICIPANTS = 8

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
            val me = FirebaseAuth.getInstance().currentUser?.uid ?: return@withContext Result.failure(Exception(I18n.s(R.string.not_signed_in)))
            val members = (listOf(me) + memberUids.filter { it != me }).distinct().take(MAX_PARTICIPANTS)
            if (members.size < 2) return@withContext Result.failure(Exception(I18n.s(R.string.pick_least_one_person)))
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
