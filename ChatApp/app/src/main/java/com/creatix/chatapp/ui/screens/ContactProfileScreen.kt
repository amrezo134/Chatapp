package com.creatix.chatapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.creatix.chatapp.R
import com.creatix.chatapp.data.ChatUser
import com.creatix.chatapp.ui.components.AppCard
import com.creatix.chatapp.ui.components.TipIconButton
import com.creatix.chatapp.ui.theme.AccentGreen
import com.creatix.chatapp.ui.theme.OnAccent
import com.creatix.chatapp.ui.theme.chatSwitchColors
import com.creatix.chatapp.util.E2ee
import com.creatix.chatapp.util.SafetyNumber
import com.google.firebase.auth.FirebaseAuth
import com.creatix.chatapp.i18n.I18n

/**
 * بروفايل جهة الاتصال: شكله زي صفحة جهة الاتصال في واتساب، بس بالحاجات اللي موجودة عندنا.
 * صورة، اسم، @يوزرنيم، بايو، صف إجراءات (رسالة، مكالمة، فيديو، بحث)،
 * الوسائط المشتركة من المحادثة، وبعدها الصفوف: الإشعارات، مسح المحادثة، حظر، إبلاغ.
 * مفيش صف رقم تليفون ولا صف حساب لأن التطبيق مش عنده الحاجات دي.
 */
@Composable
fun ContactProfileContent(
    user: ChatUser,
    lastSeenText: String,
    media: List<MediaEntry>,
    muted: Boolean,
    onToggleMute: (Boolean) -> Unit,
    onOpenAllMedia: () -> Unit,
    onOpenPhoto: () -> Unit = {},
    onMessage: () -> Unit,
    onCall: () -> Unit,
    onVideoCall: () -> Unit,
    onSearch: () -> Unit,
    onClearChat: () -> Unit,
    onBlock: () -> Unit,
    onReport: () -> Unit,
    onBack: () -> Unit
) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TipIconButton(R.drawable.ic_app_back, I18n.s(R.string.back), onBack, tint = MaterialTheme.colorScheme.onBackground)
            Spacer(Modifier.width(6.dp))
            Text(
                I18n.s(R.string.contact_3),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 17.sp
            )
        }
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(8.dp))
            if (user.photoUrl.isNotBlank()) {
                AsyncImage(
                    model = user.photoUrl,
                    contentDescription = user.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(116.dp).clip(CircleShape).clickable { onOpenPhoto() }
                )
            } else {
                Box(
                    Modifier.size(116.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        (user.displayName.firstOrNull() ?: '?').toString(),
                        fontSize = 42.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                user.displayName.ifBlank { user.email },
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (user.username.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    com.creatix.chatapp.i18n.Bidi.ltr("@${user.username}"),
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (lastSeenText.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    lastSeenText,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (user.bio.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    user.bio,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                ProfileAction(R.drawable.ic_app_chat, I18n.s(R.string.message), onMessage)
                ProfileAction(R.drawable.ic_app_phone, I18n.s(R.string.call), onCall)
                ProfileAction(R.drawable.ic_app_video, I18n.s(R.string.video), onVideoCall)
                ProfileAction(R.drawable.ic_app_search, I18n.s(R.string.search), onSearch)
            }
            Spacer(Modifier.height(18.dp))
            AppCard {
                Column(Modifier.padding(14.dp).fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            I18n.s(R.string.shared_media),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        if (media.isNotEmpty()) {
                            TextButton(onClick = onOpenAllMedia) { Text(I18n.s(R.string.see_all)) }
                        }
                    }
                    if (media.isEmpty()) {
                        Text(
                            I18n.s(R.string.no_photos_videos_in_chat_yet),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            media.take(4).forEach { m ->
                                Box(
                                    Modifier.size(64.dp).clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .clickable { onOpenAllMedia() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (m.kind == "image" && m.url.isNotBlank()) {
                                        AsyncImage(
                                            model = m.url,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Icon(
                                            painterResource(
                                                if (m.kind == "video") R.drawable.ic_app_video
                                                else R.drawable.ic_app_folder
                                            ),
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            SafetyNumberCard(user.uid)
            Spacer(Modifier.height(12.dp))
            AppCard {
                Column(Modifier.fillMaxWidth()) {
                    SettingRow(
                        icon = R.drawable.ic_app_bell,
                        label = I18n.s(R.string.chat_notifications),
                        trailing = {
                            Switch(
                                colors = chatSwitchColors(),
                                checked = !muted,
                                onCheckedChange = { on -> onToggleMute(!on) }
                            )
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    SettingRow(
                        icon = R.drawable.ic_app_trash,
                        label = I18n.s(R.string.clear_chat),
                        onClick = onClearChat
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    SettingRow(
                        icon = R.drawable.ic_app_shield,
                        label = I18n.s(R.string.block),
                        danger = true,
                        onClick = onBlock
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    SettingRow(
                        icon = R.drawable.ic_app_flag,
                        label = I18n.s(R.string.report_2),
                        danger = true,
                        onClick = onReport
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
            Modifier.size(50.dp).clip(CircleShape).background(AccentGreen).clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painterResource(icon),
                contentDescription = label,
                tint = OnAccent,
                modifier = Modifier.size(23.dp)
            )
        }
        Spacer(Modifier.height(5.dp))
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SettingRow(
    icon: Int,
    label: String,
    danger: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null
) {
    val color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(
        modifier = Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(label, color = color, fontSize = 14.sp, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

/**
 * بصمة الأمان مع جهة الاتصال دي: 60 رقم من مفتاحي ومفتاحه، ونفس الرقم بيطلع على جهازه.
 * مقارنة الرقم بصوت أو وش لوش هي اللي بتتأكد إن مفيش مفتاح متبدّل في النص.
 */
@Composable
private fun SafetyNumberCard(peerUid: String) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val myUid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
    var number by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(false) }
    var show by remember { mutableStateOf(false) }

    LaunchedEffect(peerUid) {
        number = try {
            val myPub = E2ee.myPub(ctx)
            val theirPub = if (E2ee.enabled(ctx)) E2ee.peerPub(ctx, peerUid) else null
            if (myPub != null && theirPub != null && myUid.isNotBlank())
                SafetyNumber.digits(myUid, myPub, peerUid, theirPub) else ""
        } catch (e: Exception) { "" }
        loaded = true
    }

    AppCard {
        Column(Modifier.padding(14.dp).fillMaxWidth()) {
            Text(
                I18n.s(R.string.safety_number_title),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(4.dp))
            when {
                !loaded -> Text(
                    I18n.s(R.string.safety_number_unavailable),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                number.isBlank() -> Text(
                    I18n.s(R.string.safety_number_off),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                else -> {
                    Text(
                        SafetyNumber.groups(number).take(17) + "…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(onClick = { show = true }) { Text(I18n.s(R.string.safety_number_show)) }
                }
            }
        }
    }

    if (show) {
        AlertDialog(
            onDismissRequest = { show = false },
            title = { Text(I18n.s(R.string.safety_number_title)) },
            text = {
                Column {
                    Text(SafetyNumber.groups(number), fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(10.dp))
                    Text(I18n.s(R.string.safety_number_hint), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(number))
                    android.widget.Toast.makeText(ctx, I18n.s(R.string.safety_number_copied), android.widget.Toast.LENGTH_SHORT).show()
                    show = false
                }) { Text(I18n.s(R.string.safety_number_copy)) }
            },
            dismissButton = {
                TextButton(onClick = { show = false }) { Text(I18n.s(R.string.close)) }
            }
        )
    }
}
