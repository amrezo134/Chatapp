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

/** محتوى جاي من "مشاركة" في تطبيق تاني (ملفات و/أو نص) مستني المستخدم يختار الشات. */
class SharedData(val uris: List<Uri>, val text: String)

object ShareInbox {
    var data by mutableStateOf<SharedData?>(null)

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
    val scope = rememberCoroutineScope()
    val users by chatViewModel.users.collectAsState()
    val groups by chatViewModel.myCustomGroups.collectAsState()
    val myName by chatViewModel.myDisplayName.collectAsState()

    fun send(isGroup: Boolean, id: String) {
        ShareInbox.data = null
        scope.launch {
            var failed = 0
            for (uri in d.uris) {
                try {
                    val bytes = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.readBytes() }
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
                } catch (e: Exception) {
                    failed++
                    Toast.makeText(context, friendlyError(e, "فشل إرسال ملف"), Toast.LENGTH_LONG).show()
                }
            }
            if (d.text.isNotBlank()) {
                if (isGroup) chatViewModel.sendCustomGroupMessage(context, id, myUid, myName, d.text)
                else chatViewModel.sendMessage(context = context, senderId = myUid, receiverId = id, text = d.text)
            }
            Toast.makeText(context, if (failed == 0) "اتبعت" else "اتبعت ما عدا $failed ملف", Toast.LENGTH_SHORT).show()
        }
    }

    AlertDialog(
        onDismissRequest = { ShareInbox.data = null },
        title = { Text("ابعت لـ...") },
        text = {
            androidx.compose.foundation.lazy.LazyColumn(modifier = androidx.compose.ui.Modifier.heightIn(max = 400.dp)) {
                item {
                    Text(
                        (if (d.uris.isNotEmpty()) "${d.uris.size} ملف" else "") +
                            (if (d.uris.isNotEmpty() && d.text.isNotBlank()) " + " else "") + (if (d.text.isNotBlank()) "نص" else ""),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                items(groups) { g ->
                    Text("👥 " + g.name, modifier = androidx.compose.ui.Modifier.fillMaxWidth()
                        .clickable { send(true, g.id) }.padding(vertical = 12.dp))
                    Divider()
                }
                items(users) { u ->
                    Text(u.displayName.ifBlank { u.email }, modifier = androidx.compose.ui.Modifier.fillMaxWidth()
                        .clickable { send(false, u.uid) }.padding(vertical = 12.dp))
                    Divider()
                }
            }
        },
        confirmButton = { TextButton(onClick = { ShareInbox.data = null }) { Text("إلغاء") } }
    )
}
