package com.creatix.chatapp.sync

import android.widget.Toast
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.creatix.chatapp.data.local.ChatDatabase
import com.creatix.chatapp.util.AuthToken
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/**
 * نسخ تاريخ المحادثات الخاصة من الموبايل للويب (بعد موافقتك على الموبايل).
 * الويب بيبعت طلب فيه مفتاح عام مؤقت، الموبايل بيعرض رقم تأكيد، ولو وافقت بيشفّر الرسايل
 * بمفتاح مشتق من المفتاحين (ECDH + AES-GCM) ويرفعها مؤقتًا، والويب بينزلها وبتتمسح من السيرفر.
 */
object WebSync {
    private const val WORKER = "https://chatapp-upload-api.amrezo134.workers.dev"
    private val http = OkHttpClient()

    fun checkCode(pubB64: String): String {
        val h = MessageDigest.getInstance("SHA-256").digest(android.util.Base64.decode(pubB64, android.util.Base64.NO_WRAP))
        val n = ((h[0].toInt() and 0x7f) shl 24) or ((h[1].toInt() and 0xff) shl 16) or ((h[2].toInt() and 0xff) shl 8) or (h[3].toInt() and 0xff)
        return "%04d".format(n % 10000)
    }

    private fun arr(s: String) = try { JSONArray(s) } catch (e: Exception) { JSONArray() }
    private fun obj(s: String) = try { JSONObject(s) } catch (e: Exception) { JSONObject() }

    suspend fun export(uid: String, reqId: String, webPubB64: String): Int = withContext(Dispatchers.IO) {
        val dao = ChatDatabase.dao() ?: throw Exception(I18n.s(R.string.local_database_not_ready))
        val list = dao.getAll().filter { it.chatKey.startsWith("chat:") && !it.pending }
        val out = JSONArray()
        for (m in list) {
            val chatId = m.chatKey.removePrefix("chat:")
            val parts = chatId.split("_")
            if (parts.size != 2 || uid !in parts) continue
            out.put(JSONObject()
                .put("chat", chatId).put("id", m.id).put("senderId", m.senderId).put("receiverId", m.receiverId)
                .put("text", m.text).put("timestamp", m.sortTimestampMillis()).put("seen", m.seen)
                .put("fileUrl", m.fileUrl).put("fileName", m.fileName).put("fileType", m.fileType)
                .put("contactName", m.contactName).put("contactPhone", m.contactPhone)
                .put("pollQuestion", m.pollQuestion).put("pollOptions", arr(m.pollOptionsJson)).put("pollVotes", obj(m.pollVotesJson))
                .put("eventTitle", m.eventTitle).put("eventTimestamp", m.eventTimestamp)
                .put("replyToId", m.replyToId).put("replyToText", m.replyToText).put("replyToSenderName", m.replyToSenderName)
                .put("edited", m.edited).put("deleted", m.deleted).put("forwarded", m.forwarded).put("reactions", obj(m.reactionsJson)))
        }
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(out.toString().toByteArray(Charsets.UTF_8)) }
        val kpg = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }
        val kp = kpg.generateKeyPair()
        val webPub = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(android.util.Base64.decode(webPubB64, android.util.Base64.NO_WRAP)))
        val ka = KeyAgreement.getInstance("ECDH").apply { init(kp.private); doPhase(webPub, true) }
        val aes = SecretKeySpec(MessageDigest.getInstance("SHA-256").digest(ka.generateSecret()), "AES")
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, aes, GCMParameterSpec(128, iv)) }
        val blob = iv + c.doFinal(bos.toByteArray())
        if (blob.size > 19 * 1024 * 1024) throw Exception(I18n.s(R.string.data_too_large))
        val token = AuthToken.current() 
        val req = Request.Builder().url("$WORKER/upload")
            .addHeader("Authorization", "Bearer $token")
            .addHeader("X-File-Name", "sync_$reqId.bin").addHeader("X-File-Type", "application/octet-stream")
            .post(blob.toRequestBody("application/octet-stream".toMediaTypeOrNull())).build()
        val key = http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw Exception(I18n.s(R.string.upload_failed))
            JSONObject(r.body?.string().orEmpty()).getString("key")
        }
        val db = FirebaseFirestore.getInstance()
        db.collection("users").document(uid).set(mapOf("webSyncRes" to mapOf("id" to reqId, "key" to key,
            "pub" to android.util.Base64.encodeToString(kp.public.encoded, android.util.Base64.NO_WRAP), "n" to out.length(), "at" to System.currentTimeMillis())), SetOptions.merge()).await()
        db.collection("users").document(uid).update("webSyncReq", FieldValue.delete()).await()
        out.length()
    }
}

@Composable
fun WebSyncPrompt() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var req by remember { mutableStateOf<Triple<String, String, String>?>(null) } // id, pub, code
    var busy by remember { mutableStateOf(false) }
    val uid = FirebaseAuth.getInstance().currentUser?.uid

    DisposableEffect(uid) {
        val reg = if (uid == null) null else FirebaseFirestore.getInstance().collection("users").document(uid)
            .addSnapshotListener { snap, _ ->
                @Suppress("UNCHECKED_CAST")
                val r = snap?.get("webSyncReq") as? Map<String, Any?>
                val id = r?.get("id") as? String; val pub = r?.get("pub") as? String
                val at = (r?.get("at") as? Number)?.toLong() ?: 0L
                req = if (id != null && pub != null && System.currentTimeMillis() - at < 15 * 60 * 1000L) Triple(id, pub, WebSync.checkCode(pub)) else null
            }
        onDispose { reg?.remove() }
    }

    val r = req
    if (r != null && uid != null) {
        AlertDialog(
            onDismissRequest = { },
            title = { Text(I18n.s(R.string.chats_copy_web)) },
            text = { Text(I18n.s(R.string.web_asking_copy_private_chats_saved_phone, r.third)) },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        try {
                            val n = WebSync.export(uid, r.first, r.second)
                            Toast.makeText(context, I18n.s(R.string.sent_messages_web, n), Toast.LENGTH_LONG).show()
                        } catch (e: Exception) {
                            Toast.makeText(context, I18n.s(R.string.couldnt_send_copy_try_again), Toast.LENGTH_LONG).show()
                        }
                        busy = false
                    }
                }) { Text(if (busy) "..." else I18n.s(R.string.approve)) }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = {
                    FirebaseFirestore.getInstance().collection("users").document(uid).update("webSyncReq", FieldValue.delete())
                }) { Text(I18n.s(R.string.decline)) }
            }
        )
    }
}
