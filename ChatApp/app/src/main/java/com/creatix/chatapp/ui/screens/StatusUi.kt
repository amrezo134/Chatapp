package com.creatix.chatapp.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.creatix.chatapp.repository.ChatRepository
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class StatusItem(val id: String, val uid: String, val name: String, val text: String, val imageUrl: String, val bg: Long, val at: Long)

private const val DAY_MS = 24L * 60 * 60 * 1000
private val statusColors = listOf(0xFF1FA67A, 0xFF3E7BFA, 0xFFE5484D, 0xFF7F66FF, 0xFFFF9F5A, 0xFF333333)

/** الحالات: نص أو صورة بتختفي بعد 24 ساعة. الأصحاب بس بيشوفوها (القواعد بتحمي القراءة). */
@Composable
fun StatusDialog(myUid: String, myName: String, onClose: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val db = remember { FirebaseFirestore.getInstance() }
    val byUser = remember { mutableStateMapOf<String, List<StatusItem>>() }
    val names = remember { mutableStateMapOf<String, String>() }
    var viewing by remember { mutableStateOf<List<StatusItem>?>(null) }
    var addText by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    DisposableEffect(myUid) {
        val regs = mutableMapOf<String, ListenerRegistration>()
        fun watch(uid: String) {
            if (uid in regs) return
            regs[uid] = db.collection("users").document(uid).collection("statuses")
                .whereGreaterThan("at", System.currentTimeMillis() - DAY_MS)
                .addSnapshotListener { s, e ->
                    if (e != null || s == null) return@addSnapshotListener
                    val list = s.documents.map { d ->
                        StatusItem(d.id, uid, d.getString("name") ?: "", d.getString("text") ?: "",
                            d.getString("imageUrl") ?: "", d.getLong("bg") ?: 0xFF1FA67A, d.getLong("at") ?: 0L)
                    }.sortedBy { it.at }
                    byUser[uid] = list
                    list.firstOrNull()?.let { names[uid] = it.name }
                }
        }
        watch(myUid)
        val fr = db.collection("users").document(myUid).collection("friends").addSnapshotListener { s, e ->
            if (e != null || s == null) return@addSnapshotListener
            s.documents.forEach { watch(it.id) }
        }
        // تنظيف حالاتي المنتهية
        db.collection("users").document(myUid).collection("statuses")
            .whereLessThan("at", System.currentTimeMillis() - DAY_MS).get()
            .addOnSuccessListener { q -> q.documents.forEach { it.reference.delete() } }
        onDispose { fr.remove(); regs.values.forEach { it.remove() } }
    }

    fun post(text: String, imageUrl: String, bg: Long) {
        db.collection("users").document(myUid).collection("statuses").add(
            mapOf("name" to myName, "text" to text, "imageUrl" to imageUrl, "bg" to bg, "at" to System.currentTimeMillis())
        )
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)?.readBytes() }
                val mime = ctx.contentResolver.getType(uri) ?: "image/jpeg"
                if (bytes != null) {
                    val url = ChatRepository().uploadFileToCloudflare(ctx.applicationContext, bytes, "status.${mime.substringAfterLast('/')}", mime)
                    post("", url, 0xFF000000)
                }
            } catch (e: Exception) {
                android.widget.Toast.makeText(ctx, "فشل رفع الحالة", android.widget.Toast.LENGTH_SHORT).show()
            }
            busy = false
        }
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("الحالات", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(onClick = onClose) { Text("إغلاق") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { addText = true }, enabled = !busy) { Text("حالة نص") }
                    Button(onClick = { pickImage.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, enabled = !busy) { Text("حالة صورة") }
                }
                if (busy) Text("برفع الحالة...", fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                Text("الحالة بتختفي بعد 24 ساعة وأصحابك بس بيشوفوها.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                val users = byUser.filter { it.value.isNotEmpty() }.keys.sortedBy { if (it == myUid) "" else (names[it] ?: "~") }
                if (users.isEmpty()) Text("مفيش حالات دلوقتي")
                LazyColumn {
                    items(users) { uid ->
                        val list = byUser[uid].orEmpty()
                        Row(
                            Modifier.fillMaxWidth().clickable { viewing = list }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(44.dp).clip(CircleShape).background(Color(list.last().bg).copy(alpha = 1f)), contentAlignment = Alignment.Center) {
                                Text("${list.size}", color = com.creatix.chatapp.ui.theme.OnDark)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(if (uid == myUid) "حالتي" else (names[uid] ?: "صديق"))
                                Text(android.text.format.DateFormat.format("hh:mm a", list.last().at).toString(), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }

    if (addText) {
        var t by remember { mutableStateOf("") }
        var c by remember { mutableStateOf(statusColors[0]) }
        AlertDialog(
            onDismissRequest = { addText = false },
            title = { Text("حالة نص") },
            text = {
                Column {
                    OutlinedTextField(value = t, onValueChange = { t = it.take(300) }, placeholder = { Text("اكتب حالتك...") })
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        statusColors.forEach { col ->
                            Box(Modifier.size(if (c == col) 34.dp else 28.dp).clip(CircleShape).background(Color(col)).clickable { c = col })
                        }
                    }
                }
            },
            confirmButton = { TextButton(enabled = t.isNotBlank(), onClick = { post(t.trim(), "", c); addText = false }) { Text("نشر") } },
            dismissButton = { TextButton(onClick = { addText = false }) { Text("إلغاء") } }
        )
    }

    viewing?.let { list ->
        var idx by remember(list.firstOrNull()?.uid) { mutableStateOf(0) }
        val cur = list.getOrNull(idx)
        if (cur == null) { viewing = null } else Dialog(onDismissRequest = { viewing = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(
                Modifier.fillMaxSize().background(if (cur.imageUrl.isBlank()) Color(cur.bg) else com.creatix.chatapp.ui.theme.ScrimBlack)
                    .clickable { if (idx + 1 < list.size) idx++ else viewing = null },
                contentAlignment = Alignment.Center
            ) {
                if (cur.imageUrl.isNotBlank()) AsyncImage(model = cur.imageUrl, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                if (cur.text.isNotBlank()) Text(cur.text, color = com.creatix.chatapp.ui.theme.OnDark, fontSize = 26.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(32.dp))
                Column(Modifier.align(Alignment.TopStart).padding(16.dp)) {
                    Text("${idx + 1}/${list.size}  ${if (cur.uid == myUid) "حالتي" else cur.name}", color = com.creatix.chatapp.ui.theme.OnDark)
                }
                if (cur.uid == myUid) TextButton(
                    onClick = {
                        db.collection("users").document(myUid).collection("statuses").document(cur.id).delete()
                        viewing = null
                    },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp)
                ) { Text("حذف الحالة", color = com.creatix.chatapp.ui.theme.OnDark) }
            }
        }
    }
}
