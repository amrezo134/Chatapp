package com.creatix.chatapp.ui.screens

import androidx.compose.ui.draw.clip
import com.creatix.chatapp.ui.components.TipIconButton
import com.creatix.chatapp.R
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Headset
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InsertEmoticon
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Poll
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.creatix.chatapp.i18n.I18n

/** نوع الإرفاق - بيتبعت لـ onSelect لما المستخدم يدوس على أي زرار */
enum class AttachmentType {
    DOCUMENT, MEDIA, CAMERA, AUDIO, CONTACT, POLL, EVENT, STICKER, LOCATION, VIDEO_NOTE, LIVE_LOCATION
}

private data class AttachmentItem(
    val type: AttachmentType,
    val label: String,
    @androidx.annotation.DrawableRes val icon: Int
)

private val attachmentItems = listOf(
    AttachmentItem(AttachmentType.DOCUMENT, I18n.s(R.string.document), R.drawable.ic_app_folder),
    AttachmentItem(AttachmentType.MEDIA, I18n.s(R.string.photos_videos), R.drawable.ic_app_image),
    AttachmentItem(AttachmentType.CAMERA, I18n.s(R.string.camera), R.drawable.ic_app_camera),
    AttachmentItem(AttachmentType.VIDEO_NOTE, I18n.s(R.string.video_note), R.drawable.ic_app_camera),
    AttachmentItem(AttachmentType.AUDIO, I18n.s(R.string.voice_note), R.drawable.ic_app_volume),
    AttachmentItem(AttachmentType.CONTACT, I18n.s(R.string.contact), R.drawable.ic_app_user),
    AttachmentItem(AttachmentType.POLL, I18n.s(R.string.poll_3), R.drawable.ic_app_sliders),
    AttachmentItem(AttachmentType.EVENT, I18n.s(R.string.event), R.drawable.ic_app_star),
    AttachmentItem(AttachmentType.LOCATION, I18n.s(R.string.location), R.drawable.ic_app_pin),
    AttachmentItem(AttachmentType.LIVE_LOCATION, I18n.s(R.string.live_location), R.drawable.ic_app_pin),
    AttachmentItem(AttachmentType.STICKER, I18n.s(R.string.new_sticker), R.drawable.ic_app_emoji),
)

/**
 * البوتوم شيت بتاعة قائمة الإرفاق (زي الصورة اللي بعتها).
 * استخدمها من ChatScreen: بس اظهر AttachmentMenu لما تدوس على زرار الدبوس/الـ +.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun AttachmentMenu(
    onDismiss: () -> Unit,
    onSelect: (AttachmentType) -> Unit
) {
    val sheetState = rememberModalBottomSheetState()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = androidx.compose.material3.MaterialTheme.colorScheme.surface,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        AttachmentMenuContent { onSelect(it); onDismiss() }
    }
}

/** جسم قائمة الإرفاق لوحده، عشان يترسم ويتشاف من غير شيت. */
@Composable
internal fun AttachmentMenuContent(onSelect: (AttachmentType) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
        ) {
            Text(
                I18n.s(R.string.attach),
                style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(2.dp))
            Text(
                I18n.s(R.string.pick_what_want_send),
                style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(attachmentItems) { item ->
                AttachmentButton(item = item, onClick = { onSelect(item.type) })
            }
        }
        Spacer(modifier = Modifier.height(28.dp))
    }
}

@Composable
private fun AttachmentButton(item: AttachmentItem, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = androidx.compose.ui.res.painterResource(item.icon),
                contentDescription = item.label,
                tint = androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = item.label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            maxLines = 2
        )
    }
}
