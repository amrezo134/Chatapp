package com.creatix.chatapp.ui

import android.content.Context
import android.util.Log
import com.creatix.chatapp.data.backup.DriveBackupManager
import com.creatix.chatapp.data.local.ChatDatabase
import com.creatix.chatapp.repository.ChatRepository
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.io.File

/**
 * المسح بعد عدد محاولات كود غلط.
 *
 * النطاق اللي اتحدد: الرسايل والأصدقاء بس. الحساب بيفضل زي ما هو (اليوزرنيم والبروفايل
 * والإعدادات وصندوق رَسْل بريد)، والمستخدم بيفضل مسجّل دخول، وكود القفل بيتمسح عشان يحط كود جديد.
 *
 * كل حاجة بتحصل من هنا وبس: onFailedAttempt() بتسجّل الطلب وتنفّذ performWipe().
 */
object SecurityWipe {
    private const val PREF = "security_wipe"
    private const val TAG = "SecurityWipe"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun p(c: Context) = c.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    /** بيتنادى بعد كل محاولة كود غلط. لو العدد وصل للحد اللي المستخدم اختاره، بيبدأ المسح. */
    fun onFailedAttempt(c: Context, fails: Int) {
        val limit = AppLock.wipeAfter(c)
        if (limit <= 0 || fails < limit) return
        // ما نمسحش قبل ما المستخدم يكون أكّد إنه حفظ كلمات الاسترجاع
        if (!LockRecovery.confirmed(c)) return
        requestWipe(c, fails, limit)
    }

    /** نقطة التنفيذ الوحيدة. بترجّع فورًا، والشغل بيحصل في الخلفية. */
    fun requestWipe(c: Context, fails: Int, limit: Int) {
        val ctx = c.applicationContext
        p(ctx).edit()
            .putLong("requestedAt", System.currentTimeMillis())
            .putInt("fails", fails)
            .putInt("limit", limit)
            .commit()
        Log.w(TAG, "wipe started after $fails wrong PIN attempts (limit $limit)")
        scope.launch { runCatching { performWipe(ctx) }.onFailure { Log.e(TAG, "wipe failed", it) } }
    }

    fun requestedAt(c: Context) = p(c).getLong("requestedAt", 0L)
    fun clearRequest(c: Context) { p(c).edit().clear().commit() }

    /**
     * المسح نفسه. بيمسح: الرسايل بتاعته على السيرفر وعلى التليفون، والصداقة في الاتجاهين،
     * ونسخة الباك اب على Google Drive (عشان الرسايل ما ترجعش لوحدها)، وكود القفل والعدّاد.
     * ما بيمسحش: الحساب، اليوزرنيم، البروفايل، الإعدادات، ولا صندوق رَسْل بريد.
     */
    suspend fun performWipe(c: Context): Map<String, Int> {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return emptyMap()
        val db = FirebaseFirestore.getInstance()
        val out = linkedMapOf<String, Int>()

        // 1) الرسايل اللي هو بعتها في المحادثات الفردية
        out["direct"] = 0
        val chats = db.collection("chats").whereArrayContains("participants", uid).get().await().documents
        chats.forEach { chat ->
            out["direct"] = out["direct"]!! + deleteMyMessages(db, chat.reference.collection("messages"), uid)
        }

        // 2) رسايله في الجروبات المخصصة
        out["custom_groups"] = 0
        val groups = db.collection("custom_groups").whereArrayContains("memberIds", uid).get().await().documents
        groups.forEach { g ->
            out["custom_groups"] = out["custom_groups"]!! + deleteMyMessages(db, g.reference.collection("messages"), uid)
        }

        // 3) رسايله في الجروب العام
        out["public_groups"] = 0
        db.collection("groups").get().await().documents.forEach { g ->
            out["public_groups"] = out["public_groups"]!! + deleteMyMessages(db, g.reference.collection("messages"), uid)
        }

        // 4) الصداقة في الاتجاهين
        out["friends"] = 0
        val friends = db.collection("users").document(uid).collection("friends").get().await().documents
        friends.forEach { f ->
            val batch = db.batch()
            batch.delete(db.collection("users").document(uid).collection("friends").document(f.id))
            batch.delete(db.collection("users").document(f.id).collection("friends").document(uid))
            runCatching { batch.commit().await() }.onSuccess { out["friends"] = out["friends"]!! + 1 }
        }

        // 5) التليفون: كاش الرسايل والمسودات والملفات المؤقتة
        runCatching { ChatDatabase.clearAsync() }
        c.getSharedPreferences("draft_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        runCatching { File(c.filesDir, "outbox").deleteRecursively() }
        runCatching { File(c.cacheDir, "image_cache").deleteRecursively() }

        // 6) الباك اب على Drive: يتوقف ويتمسح، وإلا الرسايل ترجع تاني لوحده
        runCatching { ChatRepository().setBackupEnabled(uid, false) }
        out["drive_backup"] = if (runCatching { DriveBackupManager.deleteBackup(c) }.getOrDefault(false)) 1 else 0

        // 7) كود القفل والعدّاد: يتنضفوا، والحساب بيفضل مسجّل دخول
        AppLock.clearCredential(c)

        Log.w(TAG, "wipe done: $out")
        return out
    }

    /** بيمسح رسايل شخص واحد جوه محادثة واحدة، على دفعات */
    private suspend fun deleteMyMessages(
        db: FirebaseFirestore,
        messages: com.google.firebase.firestore.CollectionReference,
        uid: String
    ): Int {
        val mine = messages.whereEqualTo("senderId", uid).get().await().documents
        var n = 0
        mine.chunked(400).forEach { chunk ->
            val batch = db.batch()
            chunk.forEach { batch.delete(it.reference) }
            runCatching { batch.commit().await() }.onSuccess { n += chunk.size }
        }
        return n
    }

    /**
     * اللي المسح ما بيقدرش يمسحه من التطبيق. مكتوب هنا عشان يفضل قدامنا.
     */
    fun limits(): List<String> = listOf(
        "الملفات المرفوعة على الـ Worker تحت /file/: الـ Worker مالوش endpoint حذف، فالملفات بتفضل موجودة ومتاحة باللينك. محتاج endpoint من الـ Worker.",
        "كلمات الاسترجاع بتتمسح مع المسح، وأول ما يحط كود جديد بتتولّد كلمات جديدة.",
        "الطرف التاني: رسايله هو بتفضل، وبس رسايل صاحب الحساب اللي بتتمسح. ولو عنده نسخة محفوظة على تليفونه، النسخة دي ما تتأثرش.",
        "الباك اب على Drive بيتمسح للحساب اللي عمل الباك اب على الجهاز ده بس. لو عمل باك اب بحساب جوجل تاني، النسخة دي بتفضل.",
        "المسح بيشتغل من التطبيق نفسه. عميل معدّل (modified client) يقدر يتخطاه، وده اللي محتاج العدّاد يبقى على السيرفر.",
        "لو التطبيق أوفلاين وقت المسح، أوامر الحذف بتتنفذ لما النت يرجع.",
    )
}
