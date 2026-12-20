package com.creatix.chatapp.services

import android.content.Context
import com.creatix.chatapp.config.AppConfig
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/**
 * بيبعت إشعارات Push عن طريق الـ Worker بتاعنا (مفتاح FCM بقى سر على السيرفر، مش جوه التطبيق).
 * الـ Worker بيتأكد إن اللي بيبعت مسجل دخول فعلًا، وبيحط رقم المرسل بنفسه.
 * خصوصية: نص الرسالة مبيتبعتش في الإشعار أبدًا. الإشعار بيقول "رسالة جديدة" بس.
 */
/** الـ Worker رفض الإرسال بكود HTTP معيّن (401 توكن، 404 توكن الطرف التاني مش شغال، 429 كتير، 5xx سيرفر) */
class PushHttpException(val code: Int, val detail: String = "") : Exception("push $code $detail")

object FcmPushSender {

    private val GENERIC_BODY: String get() = I18n.s(R.string.new_message)

    private suspend fun post(kind: String, target: String, data: Map<String, String>) = withContext(Dispatchers.IO) {
        val idToken = FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token.orEmpty()
        val payload = JSONObject().put("kind", kind).put("target", target).put("data", JSONObject(data as Map<*, *>))
        val conn = (URL("${AppConfig.WORKER_BASE_URL}/push").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Authorization", "Bearer $idToken")
            connectTimeout = 15_000
            readTimeout = 15_000
        }
        conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        // بنقرا جسم الرد كمان، عشان لو الـWorker رجّع سبب FCM الحقيقي يبان في رسالة الخطأ (تشخيص مؤقت)
        val bodyText = try {
            (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
        } catch (e: Exception) { "" }
        conn.disconnect()
        if (code !in 200..299) {
            // بناخد سبب قصير بس من رد الـWorker (التفاصيل الكاملة بتفضل في لوج الـWorker)
            val reason = try { org.json.JSONObject(bodyText).optString("reason").orEmpty() } catch (e: Exception) { "" }
            throw PushHttpException(code, reason.take(120))
        }
    }

    /** إشعار لتوكن معين. النص بيتخفي (إلا تنبيهات التفاعل اللي مش فيها نص رسالة). */
    @Suppress("UNUSED_PARAMETER")
    suspend fun sendNotification(
        context: Context, projectId: String, targetToken: String,
        title: String, body: String, senderId: String,
        groupKey: String? = null
    ) {
        if (targetToken.isBlank()) return
        val safeBody = if (body.startsWith("تفاعل")) body else GENERIC_BODY
        val data = mutableMapOf("title" to title, "body" to safeBody, "senderId" to senderId)
        if (!groupKey.isNullOrBlank()) data["groupKey"] = groupKey
        post("token", targetToken, data)
    }

    /** رسالة data خام لتوكن (المكالمات: رن / رفض / إنهاء). */
    @Suppress("UNUSED_PARAMETER")
    suspend fun sendData(context: Context, projectId: String, targetToken: String, data: Map<String, String>) {
        if (targetToken.isBlank()) return
        post("token", targetToken, data)
    }

    /** إشعار لـ topic (الجروب العام أو جروب مخصص). النص مبيتبعتش. */
    @Suppress("UNUSED_PARAMETER")
    suspend fun sendToTopic(
        context: Context, projectId: String, topic: String,
        title: String, body: String, senderId: String
    ) {
        post("topic", topic, mapOf("title" to title, "body" to GENERIC_BODY, "fromUid" to senderId, "groupKey" to topic))
    }
}
