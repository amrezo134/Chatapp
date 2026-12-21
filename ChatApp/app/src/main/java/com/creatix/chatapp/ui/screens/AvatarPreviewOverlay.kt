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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
 * معاينة صورة البروفايل (زي واتساب) على مرحلتين:
 * ١) من قايمة الشات أو هيدر الشات: خلفية معتّمة شفافة (اللي وراها بيبان)، الصورة مربع في نص الشاشة،
 *    شريط الاسم فوق، وشريط الأزرار تحت الصورة بعرضها بالظبط.
 * ٢) الضغط على الصورة الصغيرة بيفتحها بملء الشاشة، والاسم فوق على اليمين (وبيتقلب شمال في الإنجليزي).
 * من صفحة المعلومات (شخص أو جروب) بنفتح المرحلة التانية على طول بـ startExpanded.
 * لقطات الشاشة متقفولة وهي مفتوحة لصورة الأشخاص، ومسموحة لصورة الجروب.
 */
@Composable
fun AvatarPreviewOverlay(
    name: String,
    photoUrl: String,
    isGroup: Boolean,
    blockScreenshots: Boolean = true,
    onDismiss: () -> Unit,
    onMessage: () -> Unit = {},
    onVoiceCall: () -> Unit = {},
    onVideoCall: () -> Unit = {},
    onInfo: () -> Unit = {},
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
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = true,
            decorFitsSystemWindows = false
        )
    ) {
        if (expanded) {
            // المرحلة التانية: الصورة بملء الشاشة، والضغط في أي مكان بيقفل
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { onDismiss() }
            ) {
                AvatarPhotoContent(name = name, photoUrl = photoUrl)
            }
        } else {
            SmallPreviewCard(
                name = name,
                photoUrl = photoUrl,
                isGroup = isGroup,
                onDismiss = onDismiss,
                onExpand = { expanded = true },
                onMessage = onMessage,
                onVoiceCall = onVoiceCall,
                onVideoCall = onVideoCall,
                onInfo = onInfo
            )
        }
    }
}

/**
 * المرحلة الأولى: الكارت الصغير في نص الشاشة بخلفية معتّمة شفافة.
 */
@Composable
private fun SmallPreviewCard(
    name: String,
    photoUrl: String,
    isGroup: Boolean,
    onDismiss: () -> Unit,
    onExpand: () -> Unit,
    onMessage: () -> Unit,
    onVoiceCall: () -> Unit,
    onVideoCall: () -> Unit,
    onInfo: () -> Unit
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.75f))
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
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    // نسبة الصورة بتتقرا من الصورة نفسها، والمقاس بيتحسب من المساحة المتاحة
                    // (بعد ما نسيب مكان شريط الاسم وشريط الأزرار)
                    var aspect by remember(photoUrl) { mutableStateOf(1f) }
                    val maxW = minOf(maxWidth * 0.26f, maxHeight * 0.34f)
                    val maxH = maxHeight * 0.42f
                    val imgW = if (maxH * aspect <= maxW) maxH * aspect else maxW
                    val imgH = imgW / aspect
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.align(Alignment.Center)) {
                        // الضغطة على الصورة نفسها بس هي اللي بتفتحها بملء الشاشة (مش الخلفية)
                        Box(
                            Modifier
                                .width(imgW)
                                .height(imgH)
                                .background(Color.Black)
                                .clickable { onExpand() }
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
                                    modifier = Modifier.fillMaxSize()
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
                            // اسم الشخص/الجروب جوه الصورة نفسها: شريط شفاف فوق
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
                        // شريط الأزرار: بعرض الصورة بالظبط وتحتها على طول.
                        // مقاس الزرار بيتحسب من عرض الشريط، عشان الأربع أزرار (شخص) ميتقصّوش زي ما كان بيحصل.
                        val actionsCount = if (isGroup) 2 else 4
                        val actionBox = (imgW / actionsCount).coerceAtMost(46.dp)
                        Row(
                            Modifier
                                .width(imgW)
                                .background(Color(0xFF1E1E1E))
                                .padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PreviewAction(R.drawable.ic_app_chat, I18n.s(R.string.message), actionBox) { onDismiss(); onMessage() }
                            if (!isGroup) {
                                PreviewAction(R.drawable.ic_app_phone, I18n.s(R.string.call), actionBox) { onDismiss(); onVoiceCall() }
                                PreviewAction(R.drawable.ic_app_video, I18n.s(R.string.video), actionBox) { onDismiss(); onVideoCall() }
                            }
                            PreviewAction(R.drawable.ic_app_info, I18n.s(R.string.info), actionBox) { onDismiss(); onInfo() }
                        }
                    }
                }
            }
        }
    }
}

/**
 * المرحلة التانية: الصورة بملء الشاشة والاسم فوق على اليمين في العربي (وبيتقلب شمال في الإنجليزي).
 */
@Composable
internal fun AvatarPhotoContent(name: String, photoUrl: String) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (photoUrl.isNotBlank()) {
            // الصورة بتاخد أكبر مقاس ممكن من غير ما تتقص
            FittedImage(model = photoUrl, contentDescription = name)
        } else {
            Box(
                Modifier.fillMaxSize().background(Color(0xFF141414)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    name.firstOrNull()?.toString() ?: "?",
                    color = Color.White,
                    fontSize = 96.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        // الاسم فوق: في العربي على اليمين (Start)، وفي الإنجليزي بيتقلب شمال لوحده
        Row(
            Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.62f), Color.Transparent)
                    )
                )
                .statusBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 22.dp),
            horizontalArrangement = Arrangement.Start,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                name,
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PreviewAction(icon: Int, label: String, box: Dp, onClick: () -> Unit) {
    Box(
        Modifier
            .size(box)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painterResource(icon),
            contentDescription = label,
            tint = AccentGreen,
            modifier = Modifier.size((box.value * 0.55f).dp)
        )
    }
}
