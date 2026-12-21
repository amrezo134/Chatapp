package com.creatix.chatapp.data.backup

import android.content.Context
import android.content.SharedPreferences
import com.creatix.chatapp.data.local.AiConversationEntity
import com.creatix.chatapp.data.local.AiDatabase
import com.creatix.chatapp.data.local.AiMessageEntity
import com.creatix.chatapp.data.local.ChatDatabase
import com.creatix.chatapp.data.local.MessageEntity
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.Scope
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/**
 * نسخ احتياطي للرسايل (ومحادثات المساعد الذكي) على Google Drive — في المجلد المخفي appDataFolder
 * (مساحة خاصة بالتطبيق، المستخدم مش بيشوفها في ملفاته ولا حد تاني يقدر يوصلها).
 * ملف JSON واحد لكل مستخدم بيتكتب من كاش Room المحلي، وبنسترجعه لو التليفون
 * اتبدل أو التطبيق اتشال واتسطب من جديد.
 * ملاحظة: الميديا مش بتتنسخ — الرسايل فيها روابط الملفات على Cloudflare وهي بتفضل هناك.
 */
object DriveBackupManager {

    const val DRIVE_APPDATA_SCOPE = "https://www.googleapis.com/auth/drive.appdata"
    private const val BACKUP_FILE_NAME = "chatapp-messages-backup.json.gz"
    private const val BACKUP_VERSION = 1
    private const val PREFS = "drive_backup_prefs"
    private const val KEY_PROMPT_SHOWN = "backup_prompt_shown"
    private const val KEY_LAST_BACKUP_AT = "last_backup_at"
    private const val AUTO_BACKUP_INTERVAL_MS = 24L * 60 * 60 * 1000

    private val http = OkHttpClient()

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---------------- تسجيل الدخول بحساب جوجل (صلاحية المجلد المخفي بس) ----------------

    fun signInOptions(): GoogleSignInOptions =
        GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .requestScopes(Scope(DRIVE_APPDATA_SCOPE))
            .build()

    /** حساب جوجل المسجل وبصلاحية Drive، أو null لو لسه محتاج تسجيل/موافقة */
    fun signedInAccount(context: Context): GoogleSignInAccount? {
        val account = GoogleSignIn.getLastSignedInAccount(context) ?: return null
        return if (GoogleSignIn.hasPermissions(account, Scope(DRIVE_APPDATA_SCOPE))) account else null
    }

    // ---------------- حالة الباك اب على الجهاز ----------------

    fun wasPromptShown(context: Context): Boolean = prefs(context).getBoolean(KEY_PROMPT_SHOWN, false)

    fun markPromptShown(context: Context) {
        prefs(context).edit().putBoolean(KEY_PROMPT_SHOWN, true).apply()
    }

    fun lastBackupAt(context: Context): Long = prefs(context).getLong(KEY_LAST_BACKUP_AT, 0L)

    // ---------------- النسخ والاسترجاع ----------------

    private suspend fun localCacheEmpty(): Boolean = (ChatDatabase.dao()?.count() ?: 0) == 0

    /** توكن وصول لـ Drive API، أو null لو مفيش حساب جوجل مسجل بالصلاحية */
    private fun accessToken(context: Context): String? {
        val account = signedInAccount(context)?.account ?: return null
        return try {
            GoogleAuthUtil.getToken(context, account, "oauth2:$DRIVE_APPDATA_SCOPE")
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * نسخ كل الرسايل المتخزنة محليًا على Drive (ملف واحد بيتبدل كل مرة).
     * بيرجع عدد الرسايل المتنسخة، ويرمي Exception لو فشل (مفيش حساب/مفيش نت/رفض Drive).
     */
    suspend fun backupNow(context: Context, uid: String): Int = withContext(Dispatchers.IO) {
        val dao = ChatDatabase.dao() ?: throw Exception(I18n.s(R.string.local_cache_isnt_ready))
        val token = accessToken(context) ?: throw Exception(I18n.s(R.string.sign_in_google_account_first))

        val messages = dao.getAll().map { m ->
            // مرفق مشفر مفكوك محليًا: نحفظ رابطه الأصلي (مش مسار الجهاز)
            if (m.fileUrl.startsWith("file:")) com.creatix.chatapp.util.E2eeMedia.originalUrl(m.fileUrl)?.let { m.copy(fileUrl = it) } ?: m else m
        }
        val payload = JSONObject()
            .put("version", BACKUP_VERSION)
            .put("uid", uid)
            .put("createdAt", System.currentTimeMillis())
            .put("messages", JSONArray().apply { messages.forEach { put(MessageEntity.toJson(it)) } })
        // محادثات المساعد الذكي (ai_chat.db) لنفس المستخدم بس. نسخ قديمة من التطبيق بتتجاهل الحقلين دول.
        AiDatabase.init(context)
        AiDatabase.dao()?.let { ai ->
            payload.put("aiConversations", JSONArray().apply {
                ai.getConversationsOf(uid).forEach {
                    put(JSONObject().put("id", it.id).put("ownerUid", it.ownerUid).put("title", it.title)
                        .put("titleGenerated", it.titleGenerated).put("createdAt", it.createdAt).put("updatedAt", it.updatedAt))
                }
            })
            payload.put("aiMessages", JSONArray().apply {
                ai.getMessagesOf(uid).forEach {
                    put(JSONObject().put("id", it.id).put("conversationId", it.conversationId)
                        .put("isFromUser", it.isFromUser).put("text", it.text).put("isError", it.isError)
                        .put("provider", it.provider ?: JSONObject.NULL).put("timestamp", it.timestamp))
                }
            })
        }
        val raw = payload.toString().toByteArray(Charsets.UTF_8)
        val gz = gzip(raw) // ضغط gzip — ملف النسخة بيبقى أصغر بحوالي 80-90%
        // لو التشفير التجريبي شغال: النسخة كلها بتتشفّر قبل ما تروح Drive
        val bytes = if (com.creatix.chatapp.util.E2ee.enabled(context)) com.creatix.chatapp.util.E2ee.encryptBackup(context, gz) else gz

        val existingId = findBackupFileId(token)
        if (existingId == null) createBackupFile(token, bytes) else updateBackupFile(token, existingId, bytes)

        val now = System.currentTimeMillis()
        prefs(context).edit().putLong(KEY_LAST_BACKUP_AT, now).apply()
        try {
            FirebaseFirestore.getInstance().collection("users").document(uid)
                .set(mapOf("lastBackupAt" to now), SetOptions.merge()).await()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        messages.size
    }

    /** بيرجع عدد الرسايل المسترجعة، أو null لو مفيش حساب/نسخة على Drive */
    suspend fun restoreNow(context: Context): Int? = withContext(Dispatchers.IO) {
        val dao = ChatDatabase.dao() ?: return@withContext null
        val token = accessToken(context) ?: return@withContext null
        val fileId = findBackupFileId(token) ?: return@withContext null
        val body = downloadBackupFile(token, fileId) ?: return@withContext null
        val plainBody = if (com.creatix.chatapp.util.E2ee.isEncryptedBackup(body))
            com.creatix.chatapp.util.E2ee.decryptBackup(context, body)
                ?: throw Exception(I18n.s(R.string.copy_encrypted_restore_encryption_key))
        else body
        val root = JSONObject(String(gunzip(plainBody), Charsets.UTF_8))
        val array = root.optJSONArray("messages") ?: return@withContext null
        val entities = (0 until array.length()).map { MessageEntity.fromJson(array.getJSONObject(it)) }
        entities.chunked(500).forEach { dao.upsertAll(it) }

        // استرجاع محادثات المساعد الذكي: بس اللي تخص المستخدم المسجل دخوله دلوقتي
        try {
            val myUid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
            AiDatabase.init(context)
            val ai = AiDatabase.dao()
            val convArr = root.optJSONArray("aiConversations")
            val msgArr = root.optJSONArray("aiMessages")
            if (ai != null && myUid.isNotEmpty() && convArr != null) {
                val convs = (0 until convArr.length()).map { convArr.getJSONObject(it) }
                    .filter { it.optString("ownerUid") == myUid }
                    .map {
                        AiConversationEntity(
                            id = it.getString("id"), ownerUid = myUid, title = it.optString("title"),
                            titleGenerated = it.optBoolean("titleGenerated"),
                            createdAt = it.optLong("createdAt"), updatedAt = it.optLong("updatedAt")
                        )
                    }
                val ids = convs.map { it.id }.toSet()
                val msgs = if (msgArr == null) emptyList() else (0 until msgArr.length()).map { msgArr.getJSONObject(it) }
                    .filter { it.optString("conversationId") in ids }
                    .map {
                        AiMessageEntity(
                            id = it.getString("id"), conversationId = it.getString("conversationId"),
                            isFromUser = it.optBoolean("isFromUser"), text = it.optString("text"),
                            isError = it.optBoolean("isError"),
                            provider = if (it.isNull("provider")) null else it.optString("provider"),
                            timestamp = it.optLong("timestamp")
                        )
                    }
                ai.upsertConversations(convs)
                msgs.chunked(500).forEach { ai.upsertMessages(it) }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        entities.size
    }

    /** استرجاع تلقائي: بيحصل بس لو الكاش المحلي فاضي (تليفون جديد أو تثبيت جديد) */
    suspend fun restoreIfEmpty(context: Context): Int? =
        if (localCacheEmpty()) restoreNow(context) else null

    /** نسخ تلقائي مرة كل 24 ساعة. بيرجع true لو حصل نسخ فعلًا */
    suspend fun autoBackupIfDue(context: Context, uid: String, backupEnabled: Boolean): Boolean {
        if (!backupEnabled) return false
        if (signedInAccount(context) == null) return false
        if (System.currentTimeMillis() - lastBackupAt(context) < AUTO_BACKUP_INTERVAL_MS) return false
        return try {
            backupNow(context, uid)
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    /**
     * بيمسح ملف الباك اب من مساحة التطبيق على Drive.
     * بيرجع true لو اتمسح أو مكانش موجود أصلًا.
     */
    suspend fun deleteBackup(context: Context): Boolean = withContext(Dispatchers.IO) {
        try {
            val token = accessToken(context) ?: return@withContext false
            val id = findBackupFileId(token) ?: return@withContext true
            val request = Request.Builder()
                .url("https://www.googleapis.com/drive/v3/files/$id")
                .delete()
                .header("Authorization", "Bearer $token")
                .build()
            http.newCall(request).execute().use { response -> response.isSuccessful }
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    // ---------------- Drive REST API (OkHttp مباشرة، من غير مكتبة جوجل الكبيرة) ----------------

    private fun findBackupFileId(token: String): String? {
        val url = "https://www.googleapis.com/drive/v3/files?spaces=appDataFolder" +
            "&q=name%20%3D%20%27$BACKUP_FILE_NAME%27&fields=files(id)"
        val request = Request.Builder().url(url).header("Authorization", "Bearer $token").build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw Exception(I18n.s(R.string.drive_search_failed, response.code))
            val files = JSONObject(response.body!!.string()).optJSONArray("files") ?: return null
            return if (files.length() > 0) files.getJSONObject(0).getString("id") else null
        }
    }

    private fun createBackupFile(token: String, bytes: ByteArray) {
        val metadata = JSONObject()
            .put("name", BACKUP_FILE_NAME)
            .put("parents", JSONArray().put("appDataFolder"))
            .toString()
        val gzipType = "application/gzip".toMediaType()
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("metadata", null, metadata.toRequestBody("application/json".toMediaType()))
            .addFormDataPart("file", BACKUP_FILE_NAME, bytes.toRequestBody(gzipType))
            .build()
        val request = Request.Builder()
            .url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart")
            .header("Authorization", "Bearer $token")
            .post(body)
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw Exception(I18n.s(R.string.couldnt_create_backup_file, response.code))
        }
    }

    private fun updateBackupFile(token: String, fileId: String, bytes: ByteArray) {
        val request = Request.Builder()
            .url("https://www.googleapis.com/upload/drive/v3/files/$fileId?uploadType=media")
            .header("Authorization", "Bearer $token")
            .patch(bytes.toRequestBody("application/gzip".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw Exception(I18n.s(R.string.couldnt_update_backup_file, response.code))
        }
    }

    private fun downloadBackupFile(token: String, fileId: String): ByteArray? {
        val request = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files/$fileId?alt=media")
            .header("Authorization", "Bearer $token")
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            return response.body!!.bytes()
        }
    }

    // ضغط/فك ضغط gzip — بيصغّر ملف النسخة JSON جدًا (نصوص بتتضغط كويس)
    private fun gzip(data: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(out).use { it.write(data) }
        return out.toByteArray()
    }

    private fun gunzip(data: ByteArray): ByteArray =
        java.util.zip.GZIPInputStream(data.inputStream()).use { it.readBytes() }
}
