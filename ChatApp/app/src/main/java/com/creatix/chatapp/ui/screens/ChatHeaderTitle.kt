package com.creatix.chatapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.creatix.chatapp.data.ChatUser
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/**
 * عنوان المحادثة في الهيدر: الصورة والاسم بس.
 * البايو اتشال من هنا (بقى جوه بروفايل جهة الاتصال)، وسطر "بيكتب دلوقتي..." بيظهر
 * وقت الكتابة الفعلية بس، ومش بياخد مكانه سطر فاضي لما محدش بيكتب.
 *
 * الضغط على الاسم بيفتح بروفايل جهة الاتصال.
 */
@Composable
fun ChatHeaderTitle(
    user: ChatUser,
    typing: Boolean,
    lastSeenText: String,
    onOpenProfile: () -> Unit,
    onOpenPhoto: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier.fillMaxWidth()) {
        if (user.photoUrl.isNotBlank()) {
            AsyncImage(
                model = user.photoUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(if (com.creatix.chatapp.ui.theme.UiSkin.SIGNAL_UI) 40.dp else 38.dp)
                    .clip(CircleShape)
                    .clickable { onOpenPhoto() }
            )
        } else {
            Box(
                modifier = Modifier
                    .size(if (com.creatix.chatapp.ui.theme.UiSkin.SIGNAL_UI) 40.dp else 38.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { onOpenPhoto() },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    (user.displayName.firstOrNull() ?: '?').toString(),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f, fill = false)) {
            Text(
                user.displayName.ifBlank { user.email },
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
                fontSize = if (com.creatix.chatapp.ui.theme.UiSkin.SIGNAL_UI) 19.sp else 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable { onOpenProfile() }
            )
            // الكتابة أهم من آخر ظهور، ولو مفيش كتابة بنعرض آخر ظهور (أو متصل الآن).
            // لو الطرف التاني مخبّي حالته بييجي نص فاضي، فالسطر ما بيظهرش خالص.
            when {
                typing -> Text(
                    I18n.s(R.string.typing_2),
                    fontSize = 12.sp,
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                lastSeenText.isNotBlank() -> Text(
                    lastSeenText,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
