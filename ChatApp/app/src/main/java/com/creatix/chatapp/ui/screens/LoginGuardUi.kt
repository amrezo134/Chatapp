package com.creatix.chatapp.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.creatix.chatapp.util.LoginGuard
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.launch

/** بطاقة "حماية الدخول بكود" في الملف الشخصي */
@Composable
fun LoginGuardCard() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
    var on by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(uid) { on = try { LoginGuard.isEnabled(uid) } catch (_: Exception) { null } }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("🛡️ التحقق بخطوتين (كود الدخول)", fontWeight = FontWeight.SemiBold)
            Text(
                "لو شغلتها، أي دخول من جهاز جديد هيطلب كود من ٦ أرقام بيوصل لتطبيق Creatix Mail (لازم يكون متثبت ومسجل بنفس الحساب). الجهاز ده هيتحسب موثوق.",
                style = MaterialTheme.typography.bodySmall
            )
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("تشغيل الحماية", modifier = Modifier.weight(1f))
                Switch(checked = on == true, enabled = on != null, onCheckedChange = { v ->
                    scope.launch {
                        try { LoginGuard.setEnabled(ctx, uid, v); on = v }
                        catch (e: Exception) { Toast.makeText(ctx, "فشل: ${e.message}", Toast.LENGTH_LONG).show() }
                    }
                })
            }
        }
    }
}

/** بعد الباسورد: لو الحساب محمي والجهاز جديد بنطلب الكود. [onOk] بيتنادى لما الدخول يكتمل. */
@Composable
fun LoginCodeGate(onOk: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val uid = FirebaseAuth.getInstance().currentUser?.uid
    var ask by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(true) }
    var attempt by remember { mutableStateOf(0) }
    var reason by remember { mutableStateOf("") }

    LaunchedEffect(attempt) {
        if (uid == null) { onOk(); return@LaunchedEffect }
        busy = true; error = null
        try {
            val why = LoginGuard.reasonForCode(ctx, uid)
            if (why != null) {
                reason = why
                LoginGuard.issue(uid, why)
                ask = true
            } else onOk()
        } catch (e: Exception) {
            ask = true
            error = "معرفتش أتحقق من الحماية: ${e.message ?: "جرب تاني"}"
        } finally { busy = false }
    }
    if (!ask) return
    AlertDialog(
        onDismissRequest = { },
        title = { Text("اكتب الكود") },
        text = {
            Column {
                Text((if (reason == "تفعيل الحساب") "لازم نتأكد من الإيميل. " else "") + "بعتنا كود من ٦ أرقام لتطبيق Creatix Mail. افتحه وسجل بنفس الحساب وانسخ الكود (صالح ١٠ دقايق).", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = input, onValueChange = { input = it.filter(Char::isDigit).take(6) },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    label = { Text("الكود") }
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                TextButton(enabled = !busy, onClick = { ask = false; attempt++ }) { Text("ابعت كود جديد") }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && input.length == 6 && uid != null, onClick = {
                val r = LoginGuard.check(ctx, uid!!, input)
                if (r == null) { ask = false; scope.launch { LoginGuard.finishVerify(uid); onOk() } } else error = r
            }) { Text("تأكيد") }
        },
        dismissButton = {
            TextButton(onClick = { FirebaseAuth.getInstance().signOut(); ask = false; input = ""; error = null }) { Text("إلغاء") }
        }
    )
}
