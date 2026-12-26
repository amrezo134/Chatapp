package com.creatix.chatapp.ui.screens

import com.creatix.chatapp.util.friendlyError

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.creatix.chatapp.util.E2ee
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.launch
import com.creatix.chatapp.ui.theme.chatSwitchColors
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/** بطاقة التشفير التجريبي (E2EE) في الملف الشخصي */
@Composable
fun E2eeCard() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
    var on by remember { mutableStateOf(E2ee.enabled(ctx)) }
    var dialog by remember { mutableStateOf<String?>(null) } // "backup" أو "restore"
    var pw by remember { mutableStateOf("") }
    fun toast(t: String) = Toast.makeText(ctx, t, Toast.LENGTH_LONG).show()

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(I18n.s(R.string.experimental_encryption_e2ee), fontWeight = FontWeight.SemiBold)
            Text(I18n.s(R.string.experimental_encrypts_text_messages_in), style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(I18n.s(R.string.turn_encryption_phone), modifier = Modifier.weight(1f))
                Switch(colors = chatSwitchColors(), checked = on, onCheckedChange = { v ->
                    if (v) {
                        scope.launch {
                            try {
                                E2ee.ensureKeys(ctx); E2ee.publish(ctx, uid); E2ee.setEnabled(ctx, true); on = E2ee.enabled(ctx)
                                toast(I18n.s(R.string.its_back_up_key_now))
                            } catch (e: Exception) { toast(I18n.s(R.string.couldnt_turn, friendlyError(e))) }
                        }
                    } else { E2ee.setEnabled(ctx, false); on = false }
                })
            }
            TextButton(onClick = { pw = ""; dialog = "backup" }, enabled = on) { Text(I18n.s(R.string.key_backup_password)) }
            TextButton(onClick = { pw = ""; dialog = "restore" }) { Text(I18n.s(R.string.restore_key_backup)) }
            LinkedBrowsers(uid)
        }
    }
    dialog?.let { mode ->
        AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(if (mode == "backup") I18n.s(R.string.backup_password) else I18n.s(R.string.recovery_password)) },
            text = {
                Column {
                    if (mode == "backup") Text(I18n.s(R.string.pick_password_remember_if_forget_there_no), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(value = pw, onValueChange = { pw = it }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                }
            },
            confirmButton = {
                TextButton(enabled = pw.length >= 6, onClick = {
                    val p = pw; dialog = null
                    scope.launch {
                        try {
                            if (mode == "backup") { E2ee.backup(ctx, uid, p); toast(I18n.s(R.string.backup_saved)) }
                            else if (E2ee.restore(ctx, uid, p)) { E2ee.publish(ctx, uid); on = E2ee.enabled(ctx); toast(I18n.s(R.string.key_restored)) }
                            else toast(I18n.s(R.string.wrong_password_no_backup))
                        } catch (e: Exception) { toast(I18n.s(R.string.failed, friendlyError(e))) }
                    }
                }) { Text(I18n.s(R.string.confirm)) }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text(I18n.s(R.string.cancel)) } }
        )
    }
}

/**
 * المتصفحات المربوطة (زي واتساب ويب): كل متصفح بياخد الرسايل وبيأكد استلامه،
 * والنسخة بتتمسح من السيرفر لما كل الأجهزة تستلمها (أو بعد 30 يوم كحد أقصى).
 * شيل الربط من هنا = المتصفح ده مش هيوصله جديد.
 */
@Composable
private fun LinkedBrowsers(uid: String) {
    val db = com.google.firebase.firestore.FirebaseFirestore.getInstance()
    var devices by remember { mutableStateOf<Map<String, Map<String, Any?>>>(emptyMap()) }
    DisposableEffect(uid) {
        val reg = db.collection("users").document(uid).addSnapshotListener { snap, _ ->
            @Suppress("UNCHECKED_CAST")
            val raw = snap?.get("webDevices") as? Map<String, Any?> ?: emptyMap()
            devices = raw.mapNotNull { (k, v) ->
                @Suppress("UNCHECKED_CAST")
                val m = v as? Map<String, Any?> ?: return@mapNotNull null
                k to m
            }.toMap()
        }
        onDispose { reg.remove() }
    }
    Spacer(Modifier.height(6.dp))
    Text(I18n.s(R.string.linked_browsers), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
    Text(
        I18n.s(R.string.any_linked_browser_takes_private_messages),
        style = MaterialTheme.typography.bodySmall
    )
    if (devices.isEmpty()) {
        Text(I18n.s(R.string.no_linked_browsers), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    devices.forEach { (id, d) ->
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            val at = (d["at"] as? Number)?.toLong() ?: 0L
            val whenText = if (at > 0L) com.creatix.chatapp.i18n.Bidi.ltr(android.text.format.DateFormat.format("yyyy-MM-dd HH:mm", at).toString()) else ""
            Text(
                (if (whenText.isNotEmpty()) I18n.s(R.string.browser_linked, whenText) else I18n.s(R.string.browser_linked_2)) + " · " + id.take(6),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall
            )
            TextButton(onClick = {
                db.collection("users").document(uid)
                    .update("webDevices.$id", com.google.firebase.firestore.FieldValue.delete())
            }) { Text(I18n.s(R.string.remove_2), style = MaterialTheme.typography.bodySmall) }
        }
    }
}
