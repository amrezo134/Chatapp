package com.creatix.chatapp.ui.screens

import com.creatix.chatapp.util.friendlyError

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.creatix.chatapp.R
import com.creatix.chatapp.util.LoginGuard
import com.creatix.chatapp.util.MailApp
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.launch
import com.creatix.chatapp.i18n.I18n

/** بطاقة "حماية الدخول بكود" في الملف الشخصي: الحماية إجبارية لكل الحسابات، مفيش مفتاح تشغيل/إيقاف. */
@Composable
fun LoginGuardCard() {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(" التحقق بخطوتين (كود الدخول)", fontWeight = FontWeight.SemiBold)
            Text(
                "الحماية شغالة إجباري لكل الحسابات ومش ممكن تتقفل: أي دخول من جهاز جديد بيطلب كود من ٦ أرقام بيوصل لتطبيق رَسْل بريد (لازم يكون متثبت ومسجل بنفس الحساب ومعمول له 12 كلمة استرجاع).",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

/**
 * بوابة الكود: بتتعرض بعد الباسورد وكمان عند فتح التطبيق لأي حساب لسه ما فعّلش الحماية.
 * الحماية إجبارية: محدش يقدر يستخدم التطبيق قبل ما يعدي بكود مرة واحدة على الأقل على كل جهاز.
 * لو الحساب لسه معملش رمز PIN في رَسْل بريد، البوابة بتوجهه يعمله الأول (من غيرها مفيش مكان آمن يستلم فيه الكود).
 * [onOk] بيتنادى لما مفيش حاجة مطلوبة أو بعد كود صح. [onSignedOut] بيتنادى لو اليوزر اختار تسجيل الخروج من البوابة.
 */
@Composable
fun LoginCodeGate(onOk: () -> Unit, onSignedOut: (() -> Unit)? = null) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val uid = FirebaseAuth.getInstance().currentUser?.uid
    var ask by remember { mutableStateOf(false) }
    var needsMailPin by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(true) }
    var attempt by remember { mutableStateOf(0) }
    var reason by remember { mutableStateOf("") }
    // الكود بيوصل جوه تطبيق البريد، فلو مش متسطب بنعرض زرار تنزيل بدل ما نقوله "افتح البريد"
    val mailInstalled = remember { MailApp.isInstalled(ctx) }

    LaunchedEffect(attempt) {
        if (uid == null) { onOk(); return@LaunchedEffect }
        busy = true; error = null; needsMailPin = false
        try {
            val why = LoginGuard.reasonForCode(ctx, uid)
            if (why == null) { onOk(); return@LaunchedEffect }
            reason = why
            // الحسابات الجديدة بتتعمل من رَسْل بريد، بس لازم يكون الحساب مفعّل هناك بـ 12 كلمة استرجاع عشان الكود يوصل مشفر ومتأمن
            if (!LoginGuard.hasMailPin(uid)) {
                needsMailPin = true
                ask = true
            } else {
                LoginGuard.issue(uid, why)
                ask = true
            }
        } catch (e: Exception) {
            ask = true
            error = "معرفتش أتحقق من الحماية: ${friendlyError(e, I18n.s(R.string.try_again_2))}"
        } finally { busy = false }
    }
    if (!ask) return

    if (needsMailPin) {
        AlertDialog(
            onDismissRequest = { },
            title = { Text("مطلوب إعداد رَسْل بريد") },
            text = {
                Text(
                    "حماية حسابك إجبارية. افتح تطبيق رَسْل بريد، سجل دخول بنفس الإيميل والباسورد، واعمل 12 كلمة الاسترجاع (أو وافق على الجهاز من جهاز قديم). بعدها ارجع هنا واضغط \"تم\". محادثاتك وبياناتك في مكانها وتقدر ترجع في أي وقت.",
                    style = MaterialTheme.typography.bodySmall
                )
                MailMissingNotice(mailInstalled)
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = { ask = false; attempt++ }) { Text("تم، تحقق") }
            },
            dismissButton = {
                TextButton(onClick = { FirebaseAuth.getInstance().signOut(); ask = false; onSignedOut?.invoke() }) { Text("تسجيل خروج") }
            }
        )
        return
    }

    AlertDialog(
        onDismissRequest = { },
        title = { Text("اكتب الكود") },
        text = {
            Column {
                Text(
                    when (reason) {
                        "تفعيل الحساب" -> "لازم نتأكد من حسابك. "
                        "تفعيل حماية الدخول" -> "الحماية بخطوتين إجبارية لكل الحسابات. "
                        else -> "الجهاز ده جديد على حسابك. "
                    } + "بعتنا كود من ٦ أرقام لتطبيق رَسْل بريد: افتحه (أول مرة وافق على الجهاز من جهازك القديم أو اكتب كلمات الاسترجاع)، وهتلاقي الكود في الوارد (صالح ١٠ دقايق).",
                    style = MaterialTheme.typography.bodySmall
                )
                MailMissingNotice(mailInstalled)
                OutlinedTextField(
                    value = input, onValueChange = { input = it.filter(Char::isDigit).take(6) },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    label = { Text(I18n.s(R.string.code)) }
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                TextButton(enabled = !busy, onClick = { ask = false; attempt++ }) { Text("ابعت كود جديد") }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && input.length == 6 && uid != null, onClick = {
                val r = LoginGuard.check(ctx, uid!!, input)
                if (r == null) {
                    ask = false
                    scope.launch {
                        // نجاح الكود = الحماية اتفعلت رسمي والجهاز ده بقى موثوق
                        try { LoginGuard.setEnabled(ctx, uid, true) } catch (_: Exception) { }
                        try { LoginGuard.finishVerify(uid) } catch (_: Exception) { }
                        onOk()
                    }
                } else error = r
            }) { Text("تأكيد") }
        },
        dismissButton = {
            TextButton(onClick = { FirebaseAuth.getInstance().signOut(); ask = false; input = ""; error = null; onSignedOut?.invoke() }) { Text(I18n.s(R.string.cancel)) }
        }
    )
}
