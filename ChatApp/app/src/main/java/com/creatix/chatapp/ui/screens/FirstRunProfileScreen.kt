package com.creatix.chatapp.ui.screens

import com.creatix.chatapp.ui.components.TipIconButton
import com.creatix.chatapp.R
import androidx.compose.ui.res.painterResource
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.creatix.chatapp.repository.ChatRepository
import com.creatix.chatapp.viewmodel.ChatViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * شاشة أول مرة بعد إنشاء الحساب: الصورة والاسم والبايو، ومعاها "بعدين" اللي مش بتمنع أي حاجة.
 * بتظهر مرة واحدة بس لكل حساب (العلم متخزن على الجهاز).
 */
object FirstRunProfile {
    private const val PREFS = "first_run_prefs"
    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun shouldShow(c: Context, uid: String): Boolean = uid.isNotBlank() && !prefs(c).getBoolean("done_$uid", false)
    fun markDone(c: Context, uid: String) { if (uid.isNotBlank()) prefs(c).edit().putBoolean("done_$uid", true).apply() }
}

@Composable
fun FirstRunProfileScreen(
    uid: String,
    chatViewModel: ChatViewModel,
    onDone: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var bio by remember { mutableStateOf("") }
    var photoUrl by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf<Uri?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    LaunchedEffect(uid) {
        val u = withContext(Dispatchers.IO) { runCatching { ChatRepository().getCurrentUser(uid) }.getOrNull() }
        if (u != null) {
            if (name.isBlank()) name = u.displayName
            if (bio.isBlank()) bio = u.bio
            photoUrl = u.photoUrl
        }
    }

    val pickPhoto = rememberLauncherForActivityResult(contract = ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) picked = uri
    }

    fun finish() {
        FirstRunProfile.markDone(ctx, uid)
        onDone()
    }

    fun save() {
        if (busy) return
        busy = true; error = ""
        scope.launch {
            try {
                val uri = picked
                if (uri != null) {
                    val bytes = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)?.readBytes() }
                    val mime = ctx.contentResolver.getType(uri) ?: "image/jpeg"
                    if (bytes != null) {
                        chatViewModel.updateMyPhoto(ctx, uid, bytes, "profile.${mime.substringAfterLast('/')}", mime)
                    }
                }
                withContext(Dispatchers.IO) {
                    val repo = ChatRepository()
                    if (name.isNotBlank()) repo.updateUserName(uid, name.trim())
                    repo.updateUserBio(uid, bio.trim())
                }
                finish()
            } catch (e: Exception) {
                error = "مش قدرنا نحفظ، جرب تاني"
            }
            busy = false
        }
    }

    Surface(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(24.dp))
            Text("خلّي حسابك يبان", fontSize = 24.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(
                "صورة واسم ونبذة بسيطة — تقدر تغيّرهم في أي وقت من الملف الشخصي.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp, bottom = 22.dp)
            )

            Box(contentAlignment = Alignment.BottomEnd) {
                val shown = picked?.toString() ?: photoUrl
                if (shown.isNotBlank()) {
                    AsyncImage(
                        model = shown,
                        contentDescription = "صورة الحساب",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(112.dp).clip(CircleShape)
                    )
                } else {
                    Box(
                        Modifier.size(112.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center
                    ) { Text("🙂", fontSize = 40.sp) }
                }
                Box(
                    Modifier.size(36.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    contentAlignment = Alignment.Center
                ) { Icon(androidx.compose.ui.res.painterResource(com.creatix.chatapp.R.drawable.ic_app_camera), contentDescription = "غيّر الصورة", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp)) }
            }
            TextButton(onClick = { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                Text(if (picked == null && photoUrl.isBlank()) "اختار صورة" else "غيّر الصورة")
            }

            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(40) },
                label = { Text("اسمك") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = bio,
                onValueChange = { bio = it.take(140) },
                label = { Text("نبذة عنك (اختياري)") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth()
            )
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))

            Spacer(Modifier.height(20.dp))
            Button(onClick = { save() }, enabled = !busy, modifier = Modifier.fillMaxWidth().height(50.dp)) {
                Text(if (busy) "..." else "حفظ")
            }
            TextButton(onClick = { finish() }, enabled = !busy) { Text("بعدين") }
        }
    }
}
