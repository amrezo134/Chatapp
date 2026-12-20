package com.creatix.chatapp.ui.screens

import androidx.compose.foundation.text.selection.SelectionContainer
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.creatix.chatapp.data.ChatGroup
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import com.creatix.chatapp.ui.theme.chatSwitchColors
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

private fun newCode(): String {
    val chars = "abcdefghijkmnpqrstuvwxyz23456789"
    val r = java.security.SecureRandom()
    return (1..8).map { chars[r.nextInt(chars.length)] }.joinToString("")
}

private fun qrBitmap(text: String): Bitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 512, 512)
    val bmp = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
    for (x in 0 until 512) for (y in 0 until 512) bmp.setPixel(x, y, if (m[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
    return bmp
}

/** كارت رابط/كود الدعوة وطلبات الانضمام (للمشرفين) */
@Composable
fun GroupInviteCard(group: ChatGroup, myUid: String = "") {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val db = remember { FirebaseFirestore.getInstance() }
    val ref = remember(group.id) { db.collection("custom_groups").document(group.id) }
    // كود الدعوة بقى في مستند خاص: المشرفين بس (أو المسموح لهم بالمشاركة) يقدروا يقراوه
    val inviteRef = remember(group.id) { ref.collection("private").document("invite") }
    var code by remember { mutableStateOf("") }
    var showQr by remember { mutableStateOf(false) }
    DisposableEffect(group.id) {
        val reg = inviteRef.addSnapshotListener { snap, _ ->
            code = snap?.getString("code").orEmpty()
            // ترحيل الكود القديم اللي كان على مستند الجروب
            if (code.isBlank() && group.inviteCode.isNotBlank() && group.isAdmin(myUid)) {
                inviteRef.set(mapOf("code" to group.inviteCode))
                ref.update("inviteCode", FieldValue.delete())
            }
        }
        onDispose { reg.remove() }
    }
    var requests by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    DisposableEffect(group.id) {
        val reg = ref.collection("joinRequests").addSnapshotListener { s, _ ->
            requests = s?.documents?.map { it.id to (it.getString("name") ?: I18n.s(R.string.user)) } ?: emptyList()
        }
        onDispose { reg.remove() }
    }
    val full = group.id + "." + code
    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text("كود الدعوة", style = MaterialTheme.typography.titleSmall)
            if (code.isBlank()) {
                Text("مفيش كود. اعمل كود وابعته لأي حد يحب ينضم.", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { inviteRef.set(mapOf("code" to newCode())) }) { Text("إنشاء كود") }
            } else {
                SelectionContainer { Text(full, style = MaterialTheme.typography.bodySmall) }
                Row {
                    TextButton(onClick = {
                        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                            type = "text/plain"; putExtra(android.content.Intent.EXTRA_TEXT, "انضم لجروب \"${group.name}\" على Chatapp. من القايمة الرئيسية اختار انضم بكود والصق: $full")
                        }
                        ctx.startActivity(android.content.Intent.createChooser(send, "شارك الكود").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    }) { Text("مشاركة") }
                    TextButton(onClick = { showQr = true }) { Text("QR") }
                    TextButton(onClick = { inviteRef.set(mapOf("code" to newCode())) }) { Text("كود جديد") }
                    TextButton(onClick = { inviteRef.set(mapOf("code" to "")) }) { Text(I18n.s(R.string.off_2), color = MaterialTheme.colorScheme.error) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("موافقة المشرف على الانضمام", modifier = Modifier.weight(1f))
                    Switch(colors = chatSwitchColors(), checked = group.joinApproval, onCheckedChange = { ref.update("joinApproval", it) })
                }
            }
            if (requests.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text("طلبات الانضمام", style = MaterialTheme.typography.titleSmall)
                requests.forEach { (uid, name) ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(name, modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            ref.update(
                                mapOf(
                                    "memberIds" to FieldValue.arrayUnion(uid),
                                    "memberSince.$uid" to System.currentTimeMillis()
                                )
                            ).addOnSuccessListener { ref.collection("joinRequests").document(uid).delete() }
                        }) { Text("قبول") }
                        TextButton(onClick = { ref.collection("joinRequests").document(uid).delete() }) { Text(I18n.s(R.string.decline)) }
                    }
                }
            }
        }
    }
    if (showQr && code.isNotBlank()) {
        AlertDialog(
            onDismissRequest = { showQr = false },
            title = { Text("QR الدعوة") },
            text = { Image(bitmap = remember(full) { qrBitmap(full).asImageBitmap() }, contentDescription = "QR", modifier = Modifier.size(240.dp)) },
            confirmButton = { TextButton(onClick = { showQr = false }) { Text(I18n.s(R.string.close)) } }
        )
    }
}

/** نافذة "انضم بكود" */
@Composable
fun JoinByCodeDialog(myUid: String, myName: String, onDismiss: () -> Unit) {
    var code by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("انضم لجروب بكود") },
        text = {
            Column {
                OutlinedTextField(value = code, onValueChange = { code = it.trim() }, singleLine = true, label = { Text("الصق الكود") })
                msg?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && code.contains("."), onClick = {
                busy = true
                scope.launch {
                    val gid = code.substringBeforeLast('.'); val c = code.substringAfterLast('.')
                    val ref = FirebaseFirestore.getInstance().collection("custom_groups").document(gid)
                    try {
                        ref.collection("joinRequests").document(myUid).set(mapOf("code" to c, "name" to myName, "at" to System.currentTimeMillis())).await()
                        try {
                            ref.update("memberIds", FieldValue.arrayUnion(myUid)).await()
                            ref.collection("joinRequests").document(myUid).delete()
                            msg = "اتضفت للجروب"
                        } catch (e: Exception) {
                            msg = "الطلب اتبعت. هتدخل لما مشرف يوافق."
                        }
                    } catch (e: Exception) { msg = "الكود غلط أو متقفل" }
                    busy = false
                }
            }) { Text("انضم") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(I18n.s(R.string.close)) } }
    )
}
