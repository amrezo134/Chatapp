package com.creatix.chatapp.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.creatix.chatapp.R
import com.creatix.chatapp.ui.AppLock
import com.creatix.chatapp.ui.theme.AccentGreen
import com.creatix.chatapp.i18n.I18n

/**
 * معاينة صورة البروفايل من قايمة الشات (زي واتساب):
 * الخلفية معتّمة غامق جدًا، الصورة مربع في نص الشاشة، شريط الاسم فوق خالص،
 * وشريط الأزرار تحت الصورة بعرضها بالظبط والأيقونات بلون التطبيق الأخضر.
 * لقطات الشاشة متقفولة وهي مفتوحة بس، وبترجع لإعداد المستخدم أول ما تتقفل.
 */
@Composable
fun AvatarPreviewOverlay(
    name: String,
    photoUrl: String,
    isGroup: Boolean,
    blockScreenshots: Boolean = true,
    onDismiss: () -> Unit,
    onMessage: () -> Unit,
    onVoiceCall: () -> Unit,
    onVideoCall: () -> Unit,
    onInfo: () -> Unit,
    // من صفحة المعلومات بيفتح كبير على طول، ومن القايمة بيفتح صغير وبعدها يتكبّر بالضغط
    startExpanded: Boolean = false
) {
    val ctx = LocalContext.current
    var expanded by remember { mutableStateOf(startExpanded) }
    BackHandler { onDismiss() }
    // لقطات الشاشة: ممنوعة في معاينة صورة شخص، مسموحة في معاينة صورة جروب
    DisposableEffect(blockScreenshots) {
        if (!blockScreenshots) return@DisposableEffect onDispose { }
        AppLock.setPreviewSecure(ctx, true)
        onDispose { AppLock.setPreviewSecure(ctx, false) }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = true)
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.93f))
                .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { onDismiss() }
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { }
            ) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    // المقاس بيتحسب من المساحة الحقيقية: في العرض بياخد ارتفاع الشاشة،
                    // وفي الطول بياخد عرضها — بدل ما يفضل على عرض بورتريه ضيق
                    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                        // نسبة الصورة بتتقرا من الصورة نفسها، والمقاس بيتحسب من المساحة المتاحة
                        // (بعد ما نسيب مكان شريط الاسم وشريط الأزرار) — في العرض بتاخد الارتفاع،
                        // وفي الطول بتاخد العرض، وبتتعاد الحسبة لوحدها لما الشاشة تتقلب.
                        var aspect by remember(photoUrl) { mutableStateOf(1f) }
                        // صغير ومتوسّط زي واتساب، وبيتكبّر لملء الشاشة بالضغط على الصورة
                        val maxW = if (expanded) maxWidth * 0.94f else minOf(maxWidth * 0.26f, maxHeight * 0.34f)
                        val maxH = if (expanded) maxHeight * 0.82f else maxHeight * 0.42f
                        val imgW = if (maxH * aspect <= maxW) maxH * aspect else maxW
                        val imgH = imgW / aspect
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.align(Alignment.Center)) {
                        Box(
                            Modifier
                                .width(imgW)
                                .height(imgH)
                                .background(Color.Black)
                        ) {
                            if (photoUrl.isNotBlank()) {
                                AsyncImage(
                                    model = photoUrl,
                                    contentDescription = name,
                                    contentScale = ContentScale.Fit,
                                    onSuccess = { st ->
                                        val sz = st.painter.intrinsicSize
                                        if (sz.width > 1f && sz.height > 1f) aspect = sz.width / sz.height
                                    },
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clickable(enabled = !expanded) { expanded = true }
                                )
                            } else {
                                Text(
                                    name.firstOrNull()?.toString() ?: "?",
                                    color = Color.White,
                                    fontSize = 64.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.align(Alignment.Center)
                                )
                            }
                            // اسم الشخص/الجروب جوه الصورة نفسها: شريط شفاف فوق، والاسم على اليمين
                            Row(
                                Modifier
                                    .align(Alignment.TopStart)
                                    .fillMaxWidth()
                                    .background(Color.Black.copy(alpha = 0.42f))
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    name,
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        // شريط الأزرار: بعرض الصورة بالظبط وتحتها على طول
                        Row(
                            Modifier
                                .width(imgW)
                                .background(Color(0xFF1E1E1E))
                                .padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PreviewAction(R.drawable.ic_app_chat, I18n.s(R.string.message)) { onDismiss(); onMessage() }
                            if (!isGroup) {
                                PreviewAction(R.drawable.ic_app_phone, I18n.s(R.string.call)) { onDismiss(); onVoiceCall() }
                                PreviewAction(R.drawable.ic_app_video, I18n.s(R.string.video)) { onDismiss(); onVideoCall() }
                            }
                            PreviewAction(R.drawable.ic_app_info, I18n.s(R.string.info)) { onDismiss(); onInfo() }
                        }
                    }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewAction(icon: Int, label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(46.dp)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painterResource(icon),
            contentDescription = label,
            tint = AccentGreen,
            modifier = Modifier.size(24.dp)
        )
    }
}
