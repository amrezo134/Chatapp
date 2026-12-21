package com.creatix.chatapp.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.creatix.chatapp.ui.AppLock

/**
 * صورة البروفايل / صورة الجروب بملء الشاشة.
 * أي ضغطة على أي صورة في التطبيق (قايمة الشات، هيدر الشات، صفحة المعلومات) بتفتح هنا:
 * الصورة على قد الشاشة كلها سودة، والاسم فوق على اليمين في العربي (وبيتقلب لوحده شمال في الإنجليزي)،
 * والضغط في أي مكان أو زرار الرجوع بيقفل.
 * لقطات الشاشة متقفولة وهي مفتوحة لصورة الأشخاص، ومسموحة لصورة الجروب.
 */
@Composable
fun AvatarPreviewOverlay(
    name: String,
    photoUrl: String,
    blockScreenshots: Boolean = true,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    BackHandler { onDismiss() }
    // لقطات الشاشة: ممنوعة في صورة شخص، مسموحة في صورة جروب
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
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { onDismiss() }
        ) {
            if (photoUrl.isNotBlank()) {
                // الصورة بتاخد أكبر مقاس ممكن من غير ما تتقص (نفس حساب شاشة الصورة الكبيرة)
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
}
