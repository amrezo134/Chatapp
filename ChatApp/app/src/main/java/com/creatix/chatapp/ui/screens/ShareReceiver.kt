package com.creatix.chatapp.ui.screens

import com.creatix.chatapp.util.friendlyError

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.material3.*
import com.creatix.chatapp.viewmodel.ChatViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/** محتوى جاي من "مشاركة" في تطبيق تاني (ملفات و/أو نص) مستني المستخدم يختار الشات. */
class SharedData(val uris: List<Uri>, val text: String)

object ShareInbox {
    var data by mutableStateOf<SharedData?>(null)

    /**
     * شغل الإرسال بيعيش على سكوب التطبيق مش على سكوب الشاشة.
     * قبل كده كان بيشتغل على rememberCoroutineScope، ولما القايمة تتقفل بعد اختيار الشات
     * السكوب بيتلغي، فالقراءة من الـ URI كانت بتتقفل في النص وكل ملف يفشل.
     */
    val scope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate
    )

    @Suppress("DEPRECATION")
    fun fromIntent(intent: Intent?) {
        if (intent == null) return
        val a = intent.action
        if (a != Intent.ACTION_SEND && a != Intent.ACTION_SEND_MULTIPLE) return
        val uris = ArrayList<Uri>()
        try {
            if (a == Intent.ACTION_SEND) {
                (intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))?.let { uris.add(it) }
            } else {
                intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let { uris.addAll(it) }
            }
        } catch (_: Exception) { }
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
        if (uris.isEmpty() && text.isBlank()) return
        data = SharedData(uris.take(10), text)
        // مهم: نشيل الـ action عشان لو الأكتفتي اتعمل لها recreate ما يتشاركش تاني
        intent.action = Intent.ACTION_MAIN
    }
}

private fun displayName(c: Context, uri: Uri, fallback: String): String {
    var n = fallback
    try {
        c.contentResolver.query(uri, null, null, null, null)?.use { cur ->
            val i = cur.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (i >= 0 && cur.moveToFirst()) n = cur.getString(i) ?: n
        }
    } catch (_: Exception) { }
    return n
}

/** قايمة اختيار الشات بعد المشاركة. بتبعت الملفات مباشرة (من غير محرر) والنص كرسالة. */
@Composable
fun ShareTargetPicker(chatViewModel: ChatViewModel, myUid: String) {
    val d = ShareInbox.data ?: return
    val context = LocalContext.current
    val users by chatViewModel.users.collectAsState()
    val groups by chatViewModel.myCustomGroups.collectAsState()
    val myName by chatViewModel.myDisplayName.collectAsState()

    fun send(isGroup: Boolean, id: String) {
        val payload = d
        // الشغل على سكوب التطبيق، والقايمة بتتقفل بعد ما يخلص (ShareSend بيتأكد من الترتيب ده)
        ShareSend.launch(
            scope = ShareInbox.scope,
            work = {
            var failed = 0
            for (uri in payload.uris) {
                try {
                    val bytes = withContext(Dispatchers.IO) {
                        // من غير إذن قراءة على الـ URI ده مفيش ملف هيتقرا
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    }
                    if (bytes == null) { failed++; continue }
                    val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
                    val name = displayName(context, uri, "file")
                    val type = when {
                        mime.startsWith("audio") -> "audio"
                        mime.startsWith("image") -> "image"
                        mime.startsWith("video") -> "video"
                        else -> "document"
                    }
                    if (isGroup) chatViewModel.queueAttachment(context, "custom", id, myUid, "", myName, bytes, name, mime, type)
                    else chatViewModel.queueAttachment(context, "private", "", myUid, id, "", bytes, name, mime, type)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed++
                    // بنقول سبب الفشل الحقيقي في اللوج، والمستخدم بيشوف رسالة مفهومة
                    android.util.Log.e("ShareReceiver", "share send failed: ${e.javaClass.simpleName} - ${e.message}", e)
                    Toast.makeText(context, friendlyError(e, I18n.s(R.string.couldnt_send_file)), Toast.LENGTH_LONG).show()
                }
            }
            if (payload.text.isNotBlank()) {
                try {
                    if (isGroup) chatViewModel.sendCustomGroupMessage(context, id, myUid, myName, payload.text)
                    else chatViewModel.sendMessage(context = context, senderId = myUid, receiverId = id, text = payload.text)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed++
                    android.util.Log.e("ShareReceiver", "share text failed: ${e.message}", e)
                }
            }
            Toast.makeText(context, if (failed == 0) I18n.s(R.string.sent) else I18n.s(R.string.sent_except_files, failed), Toast.LENGTH_SHORT).show()
            },
            clear = { ShareInbox.data = null }
        )
    }

    val summary = (if (d.uris.isNotEmpty()) I18n.s(R.string.files_3, d.uris.size) else "") +
        (if (d.uris.isNotEmpty() && d.text.isNotBlank()) " + " else "") + (if (d.text.isNotBlank()) I18n.s(R.string.text) else "")
    PeoplePickerSheet(
        title = I18n.s(R.string.send_2),
        people = users,
        groups = groups,
        header = summary,
        searchable = true,
        onPickPerson = { u -> send(false, u.uid) },
        onPickGroup = { g -> send(true, g.id) },
        onClose = { ShareInbox.data = null }
    )
}
