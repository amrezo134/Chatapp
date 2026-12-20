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
            Text(" التشفير التجريبي (E2EE)", fontWeight = FontWeight.SemiBold)
            Text("نسخة تجريبية: بيشفّر الرسايل النصية في الشات الخاص بس. جرّبه على موبايلين قبل ما تعتمد عليه. الصور والملفات والجروبات مش مشفرة.", style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("تفعيل التشفير على الجهاز ده", modifier = Modifier.weight(1f))
                Switch(colors = chatSwitchColors(), checked = on, onCheckedChange = { v ->
                    if (v) {
                        scope.launch {
                            try {
                                E2ee.ensureKeys(ctx); E2ee.publish(ctx, uid); E2ee.setEnabled(ctx, true); on = true
                                toast("اتفعّل. اعمل نسخة احتياطية للمفتاح دلوقتي.")
                            } catch (e: Exception) { toast("فشل التفعيل: ${friendlyError(e)}") }
                        }
                    } else { E2ee.setEnabled(ctx, false); on = false }
                })
            }
            TextButton(onClick = { pw = ""; dialog = "backup" }, enabled = on) { Text("نسخة احتياطية للمفتاح (بكلمة سر)") }
            TextButton(onClick = { pw = ""; dialog = "restore" }) { Text("استرجاع المفتاح من النسخة الاحتياطية") }
            LinkedBrowsers(uid)
        }
    }
    dialog?.let { mode ->
        AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(if (mode == "backup") "كلمة سر النسخة الاحتياطية" else "كلمة سر الاسترجاع") },
            text = {
                Column {
                    if (mode == "backup") Text("اختار كلمة سر وافتكرها. لو نسيتها مفيش طريقة لاسترجاع الرسايل المشفرة على جهاز جديد.", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(value = pw, onValueChange = { pw = it }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                }
            },
            confirmButton = {
                TextButton(enabled = pw.length >= 6, onClick = {
                    val p = pw; dialog = null
                    scope.launch {
                        try {
                            if (mode == "backup") { E2ee.backup(ctx, uid, p); toast("اتعملت النسخة الاحتياطية") }
                            else if (E2ee.restore(ctx, uid, p)) { E2ee.publish(ctx, uid); on = true; toast("اتسترجع المفتاح") }
                            else toast("كلمة السر غلط أو مفيش نسخة")
                        } catch (e: Exception) { toast("فشل: ${friendlyError(e)}") }
                    }
                }) { Text("تأكيد") }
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
    Text(" المتصفحات المربوطة", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
    Text(
        "أي متصفح مربوط بياخد رسايلك الخاصة ويأكد استلامه، وبعدها نسخة السيرفر بتتمسح. لو شلت الربط مش هيوصله جديد.",
        style = MaterialTheme.typography.bodySmall
    )
    if (devices.isEmpty()) {
        Text("مفيش متصفحات مربوطة", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    devices.forEach { (id, d) ->
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            val at = (d["at"] as? Number)?.toLong() ?: 0L
            val whenText = if (at > 0L) android.text.format.DateFormat.format("yyyy-MM-dd HH:mm", at).toString() else ""
            Text(
                (if (whenText.isNotEmpty()) "متصفح اتضاف $whenText" else "متصفح مربوط") + " · " + id.take(6),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall
            )
            TextButton(onClick = {
                db.collection("users").document(uid)
                    .update("webDevices.$id", com.google.firebase.firestore.FieldValue.delete())
            }) { Text("إزالة", style = MaterialTheme.typography.bodySmall) }
        }
    }
}
