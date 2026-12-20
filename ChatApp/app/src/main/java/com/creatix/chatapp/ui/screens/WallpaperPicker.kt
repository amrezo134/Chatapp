package com.creatix.chatapp.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.creatix.chatapp.util.Wallpapers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/**
 * اختيار خلفية الشات: صورة من معرض المستخدم، أو الرجوع للنمط الافتراضي.
 * chatKey = null يعني الإعداد العام لكل الشاتات.
 */
@Composable
fun WallpaperPickerDialog(chatKey: String?, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var tick by remember { mutableStateOf(0) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                if (chatKey == null) Wallpapers.setGlobal(ctx, uri) else Wallpapers.setChat(ctx, chatKey, uri)
            }
            busy = false
            Toast.makeText(
                ctx,
                if (ok) I18n.s(R.string.background_changed) else I18n.s(R.string.cant_use_photo_try_another_one),
                Toast.LENGTH_SHORT
            ).show()
            if (ok) { tick++; onDismiss() }
        }
    }

    val globalSet = remember(tick) { Wallpapers.hasGlobal(ctx) }
    val mode = remember(tick, chatKey) { chatKey?.let { Wallpapers.chatMode(ctx, it) } ?: "inherit" }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (chatKey == null) I18n.s(R.string.chat_background_all_chats) else I18n.s(R.string.chat_background)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    I18n.s(R.string.pick_photo_gallery_leave_app_pattern_photo),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (chatKey == null) {
                    if (globalSet) {
                        TextButton(onClick = { Wallpapers.clearGlobal(ctx); tick++; onDismiss() }) {
                            Text(I18n.s(R.string.back_default_pattern))
                        }
                    }
                } else {
                    TextButton(onClick = {
                        Wallpapers.followGlobal(ctx, chatKey); tick++; onDismiss()
                    }) { Text(if (mode == "inherit") I18n.s(R.string.same_general_setting) else I18n.s(R.string.same_general_setting_2)) }
                    TextButton(onClick = {
                        Wallpapers.chatDefaultPattern(ctx, chatKey); tick++; onDismiss()
                    }) { Text(if (mode == "none") I18n.s(R.string.default_pattern) else I18n.s(R.string.default_pattern_2)) }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = { pick.launch("image/*") }, modifier = Modifier.fillMaxWidth()) {
                Text(if (busy) I18n.s(R.string.saving) else I18n.s(R.string.photo_gallery))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(I18n.s(R.string.close)) } }
    )
}
