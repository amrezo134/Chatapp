package com.creatix.chatapp.ui.screens

import com.creatix.chatapp.ui.components.TipIconButton
import com.creatix.chatapp.R
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.creatix.chatapp.call.CallActivity
import com.creatix.chatapp.call.CallLog
import com.creatix.chatapp.data.ChatUser
import com.creatix.chatapp.i18n.I18n

/**
 * تبويب/شيت المكالمات: قائمة كاملة (مش دروب داون صغير) فيها الأصحاب بصورهم وأسمائهم
 * ويوزرنيمهم وزر مكالمة لكل واحد، وتحتها آخر المكالمات بزرار "اتصل تاني".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallsSheet(
    friends: List<ChatUser>,
    onClose: () -> Unit
) {
    val ctx = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val recent = remember { CallLog.all(ctx) }

    fun startCall(u: ChatUser, video: Boolean) {
        if (u.uid.isBlank()) return
        ctx.startActivity(
            CallActivity.outgoingIntent(
                context = ctx,
                peerUid = u.uid,
                peerName = u.displayName.ifBlank { u.username.ifBlank { u.email } },
                peerToken = u.fcmToken,
                video = video
            )
        )
        onClose()
    }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheetState) {
        CallsContent(friends = friends, recent = recent) { u, video -> startCall(u, video) }
    }
}

/** جسم قايمة المكالمات لوحده، عشان يترسم ويتشاف من غير شيت. */
@Composable
internal fun CallsContent(
    friends: List<ChatUser>,
    recent: List<CallLog.Entry>,
    onCall: (ChatUser, Boolean) -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            I18n.s(R.string.calls),
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
        )
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
            item { SectionTitle(I18n.s(R.string.friends)) }
            if (friends.isEmpty()) {
                item { EmptyRow(I18n.s(R.string.no_friends_yet_add_someone_first)) }
            }
            items(friends, key = { it.uid }) { u ->
                CallPersonRow(
                    name = u.displayName.ifBlank { u.email },
                    sub = if (u.username.isNotBlank()) com.creatix.chatapp.i18n.Bidi.ltr("@${u.username}") else u.email,
                    photoUrl = u.photoUrl,
                    onCall = { onCall(u, false) },
                    onVideo = { onCall(u, true) }
                )
            }
            if (recent.isNotEmpty()) {
                item { SectionTitle(I18n.s(R.string.recent_calls)) }
                items(recent, key = { it.at.toString() + it.peerName }) { e ->
                    val match = friends.firstOrNull {
                        it.displayName.equals(e.peerName, true) || it.username.equals(e.peerName, true)
                    }
                    RecentCallRow(
                        entry = e,
                        canCallBack = match != null,
                        onCallAgain = { match?.let { onCall(it, e.video) } }
                    )
                }
            }
            item { Spacer(Modifier.height(18.dp)) }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        fontSize = 13.sp,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 6.dp)
    )
}

@Composable
private fun EmptyRow(text: String) {
    Text(
        text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 13.sp,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
    )
}

/** صف شخص: صورة + اسم + يوزرنيم + أزرار مكالمة صوت وفيديو */
@Composable
fun CallPersonRow(
    name: String,
    sub: String,
    photoUrl: String,
    onCall: () -> Unit,
    onVideo: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCall() }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (photoUrl.isNotBlank()) {
            AsyncImage(
                model = photoUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(48.dp).clip(CircleShape)
            )
        } else {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    (name.firstOrNull() ?: '?').toString(),
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name.ifBlank { I18n.s(R.string.user) }, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotBlank()) {
                Text(
                    sub,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        TipIconButton(R.drawable.ic_app_phone, I18n.s(R.string.voice_call), onCall, tint = MaterialTheme.colorScheme.onSurface)
        TipIconButton(R.drawable.ic_app_video, I18n.s(R.string.video_call), onVideo, tint = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun RecentCallRow(
    entry: CallLog.Entry,
    canCallBack: Boolean,
    onCallAgain: () -> Unit
) {
    // المكالمة الفائتة لازم تبان، مش مجرد "واردة"
    val missed = entry.incoming && entry.outcome == "missed"
    val declined = entry.incoming && entry.outcome == "declined"
    val dir = when {
        missed -> I18n.s(R.string.missed_call)
        declined -> I18n.s(R.string.declined)
        entry.incoming -> I18n.s(R.string.incoming)
        else -> I18n.s(R.string.outgoing)
    }
    val kind = if (entry.video) I18n.s(R.string.video) else I18n.s(R.string.voice)
    val whenText = try {
        com.creatix.chatapp.i18n.Bidi.ltr(
            java.text.SimpleDateFormat("d MMM  HH:mm", java.util.Locale.getDefault())
                .format(java.util.Date(entry.at))
        )
    } catch (e: Exception) { "" }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = androidx.compose.ui.res.painterResource(
                    if (entry.video) com.creatix.chatapp.R.drawable.ic_app_video else com.creatix.chatapp.R.drawable.ic_app_phone
                ),
                contentDescription = null,
                tint = if (missed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(entry.peerName.ifBlank { I18n.s(R.string.call) }, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "$dir • $kind${if (whenText.isNotBlank()) " • $whenText" else ""}",
                fontSize = 12.sp,
                color = if (missed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onCallAgain, enabled = canCallBack) {
            Icon(painterResource(R.drawable.ic_app_phone),
                contentDescription = I18n.s(R.string.call_again),
                tint = if (canCallBack) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
            )
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
}
