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
            Text("🔒 التشفير التجريبي (E2EE)", fontWeight = FontWeight.SemiBold)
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
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("إلغاء") } }
        )
    }
}
