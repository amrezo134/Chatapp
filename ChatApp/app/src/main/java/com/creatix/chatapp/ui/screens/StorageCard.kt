package com.creatix.chatapp.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.File
import com.creatix.chatapp.ui.theme.chatSwitchColors
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

private fun dirSize(f: File): Long =
    if (f.isFile) f.length() else (f.listFiles()?.sumOf { dirSize(it) } ?: 0L)

private fun fmt(b: Long): String = when {
    b >= 1024L * 1024 -> String.format(java.util.Locale.US, "%.1f MB", b / 1048576.0)
    b >= 1024 -> "${b / 1024} KB"
    else -> "$b B"
}

/** إدارة التخزين: بيمسح الملفات المؤقتة فقط. الرسايل والمحادثات مش بتتمس. */
@Composable
fun StorageCard() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var cacheSize by remember { mutableStateOf(-1L) }
    var stickerSize by remember { mutableStateOf(0L) }
    var speechSize by remember { mutableStateOf(0L) }
    LaunchedEffect(cacheSize < 0) {
        if (cacheSize < 0) {
            val (c, s) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                dirSize(ctx.cacheDir) to dirSize(File(ctx.filesDir, "stickers"))
            }
            cacheSize = c; stickerSize = s
            speechSize = com.creatix.chatapp.voice.AiSpeech.cacheSize(ctx)
        }
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(I18n.s(R.string.storage_2), fontWeight = FontWeight.SemiBold)
            var hd by remember { mutableStateOf(com.creatix.chatapp.util.LookPrefs.hdPhotos(ctx)) }
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(I18n.s(R.string.send_photos_in_high_quality_hd), modifier = Modifier.weight(1f))
                Switch(colors = chatSwitchColors(), checked = hd, onCheckedChange = { hd = it; com.creatix.chatapp.util.LookPrefs.setHdPhotos(ctx, it) })
            }
            Text(
                I18n.s(R.string.temporary_files_thumbnails_previews, if (cacheSize < 0) "..." else fmt(cacheSize)),
                style = MaterialTheme.typography.bodySmall
            )
            Text(I18n.s(R.string.saved_stickers_2, fmt(stickerSize)), style = MaterialTheme.typography.bodySmall)
            Text(I18n.s(R.string.saved_message_voices, fmt(speechSize)), style = MaterialTheme.typography.bodySmall)
            Text(I18n.s(R.string.clearing_removes_temporary_files_only), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = {
                val me = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid
                if (me != null) {
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(android.content.Intent.EXTRA_TEXT, ctx.getString(com.creatix.chatapp.R.string.share_contact_text, "chatapp://chat/$me"))
                    }
                    ctx.startActivity(android.content.Intent.createChooser(send, I18n.s(R.string.share_chat_link)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }) { Text(I18n.s(R.string.share_link_reach)) }
            TextButton(onClick = {
                Thread {
                    ctx.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                    // صوت الرسايل المحفوظ بيتشال هو كمان
                    com.creatix.chatapp.voice.AiSpeech.clearCache(ctx)
                }.start()
                cacheSize = -1L
            }) { Text(I18n.s(R.string.clear_temporary_files)) }
        }
    }
}
