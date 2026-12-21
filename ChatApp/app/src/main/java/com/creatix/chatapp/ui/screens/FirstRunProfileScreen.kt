package com.creatix.chatapp.ui.screens

import com.creatix.chatapp.ui.components.TipIconButton
import com.creatix.chatapp.R
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.creatix.chatapp.repository.ChatRepository
import com.creatix.chatapp.ui.theme.AccentGreen
import com.creatix.chatapp.viewmodel.ChatViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.creatix.chatapp.i18n.I18n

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
                error = I18n.s(R.string.couldnt_save_try_again)
            }
            busy = false
        }
    }

    @Composable fun fieldColors() = TextFieldDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        focusedIndicatorColor = Color.Transparent,
        unfocusedIndicatorColor = Color.Transparent,
        disabledIndicatorColor = Color.Transparent
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp)
    ) {
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    I18n.s(R.string.put_yourself_out_there),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    I18n.s(R.string.photo_name_short_bio_can_change_them_any),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = { finish() }, enabled = !busy) {
                Text(I18n.s(R.string.later), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        Spacer(Modifier.height(20.dp))

        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Box(contentAlignment = Alignment.BottomEnd) {
                val shown = picked?.toString() ?: photoUrl
                if (shown.isNotBlank()) {
                    AsyncImage(
                        model = shown,
                        contentDescription = I18n.s(R.string.profile_photo),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(104.dp).clip(CircleShape)
                    )
                } else {
                    Box(
                        Modifier.size(104.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_app_user),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(40.dp)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(2.dp)
                        .clip(CircleShape)
                        .background(AccentGreen),
                    contentAlignment = Alignment.Center
                ) {
                    TipIconButton(
                        icon = R.drawable.ic_app_camera,
                        label = I18n.s(R.string.change_photo),
                        onClick = { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        tint = com.creatix.chatapp.ui.theme.OnAccent,
                        size = 34.dp,
                        iconSize = 17.dp
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            TextButton(onClick = { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                Text(
                    if (picked == null && photoUrl.isBlank()) I18n.s(R.string.pick_photo) else I18n.s(R.string.change_photo),
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        TextField(
            value = name,
            onValueChange = { name = it.take(40) },
            placeholder = { Text(I18n.s(R.string.name), fontSize = 14.sp) },
            leadingIcon = {
                Icon(
                    painter = painterResource(R.drawable.ic_app_user),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp)
                )
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            textStyle = LocalTextStyle.current.copy(fontSize = 14.sp),
            colors = fieldColors(),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))
        TextField(
            value = bio,
            onValueChange = { bio = it.take(140) },
            placeholder = { Text(I18n.s(R.string.bio_optional), fontSize = 14.sp) },
            leadingIcon = {
                Icon(
                    painter = painterResource(R.drawable.ic_app_text),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp)
                )
            },
            minLines = 2,
            maxLines = 4,
            shape = RoundedCornerShape(16.dp),
            textStyle = LocalTextStyle.current.copy(fontSize = 14.sp),
            colors = fieldColors(),
            modifier = Modifier.fillMaxWidth()
        )
        if (error.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(error, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
        }

        Spacer(Modifier.height(20.dp))
        Button(
            onClick = { save() },
            enabled = !busy,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = com.creatix.chatapp.ui.theme.OnAccent),
            modifier = Modifier.fillMaxWidth().height(50.dp)
        ) {
            if (busy) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), color = com.creatix.chatapp.ui.theme.OnAccent, strokeWidth = 2.dp)
            } else {
                Text(I18n.s(R.string.save), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
