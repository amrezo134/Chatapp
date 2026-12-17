package com.creatix.chatapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.creatix.chatapp.R
import com.creatix.chatapp.data.ChatUser
import com.creatix.chatapp.ui.components.AppCard
import com.creatix.chatapp.ui.components.TipIconButton
import com.creatix.chatapp.ui.theme.AccentGreen
import com.creatix.chatapp.ui.theme.OnAccent

/**
 * بروفايل جهة الاتصال: الصورة والاسم والبايو وآخر ظهور، وتحته إجراءات (مكالمة، فيديو، رسالة).
 * كل البيانات دي موجودة أصلاً في ChatUser.
 */
@Composable
fun ContactProfileContent(
    user: ChatUser,
    lastSeenText: String,
    onBack: () -> Unit,
    onCall: () -> Unit,
    onVideoCall: () -> Unit,
    onMessage: () -> Unit
) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TipIconButton(R.drawable.ic_app_back, "رجوع", onBack, tint = MaterialTheme.colorScheme.onBackground)
            Spacer(Modifier.size(6.dp))
            Text(
                "جهة الاتصال",
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 17.sp
            )
        }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (user.photoUrl.isNotBlank()) {
                AsyncImage(
                    model = user.photoUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(112.dp).clip(CircleShape)
                )
            } else {
                Box(
                    Modifier.size(112.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        (user.displayName.firstOrNull() ?: '?').toString(),
                        fontSize = 40.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                user.displayName.ifBlank { user.email },
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )
            if (lastSeenText.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    lastSeenText,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                ProfileAction(R.drawable.ic_app_phone, "مكالمة", onCall)
                ProfileAction(R.drawable.ic_app_video, "فيديو", onVideoCall)
                ProfileAction(R.drawable.ic_app_chat, "رسالة", onMessage)
            }
            Spacer(Modifier.height(20.dp))
            AppCard {
                Column(Modifier.padding(16.dp).fillMaxWidth()) {
                    Text(
                        "النبذة",
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        user.bio.ifBlank { "مفيش بايو" },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (user.bio.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun ProfileAction(icon: Int, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(52.dp).clip(CircleShape).background(AccentGreen),
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.material3.IconButton(onClick = onClick) {
                Icon(
                    painterResource(icon),
                    contentDescription = label,
                    tint = OnAccent,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
