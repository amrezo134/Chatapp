package com.creatix.chatapp.ui.screens

import com.creatix.chatapp.ui.components.TipIconButton
import com.creatix.chatapp.R
import androidx.compose.ui.res.painterResource
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Brush
import coil.compose.AsyncImage
import com.creatix.chatapp.viewmodel.ChatViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.creatix.chatapp.i18n.I18n

/**
 * شاشة عرض صورة البروفايل بالحجم الكامل - نفس فكرة واتساب:
 * تدوس على الصورة الصغيرة، تتحرك وتتكبر بسلاسة لحد ما توصل هنا (Shared Element).
 * تدوس على أي مكان في الشاشة -> ترجع تصغر تاني لمكانها الأصلي.
 *
 * لو دي صورة بروفايلي أنا (isOwnProfile = true)، بتظهر أيقونة 3 نقط فوق (زي ميتا/انستجرام)
 * فيها خيارين: تغيير الصورة، وتعديل البايو.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun ProfilePhotoScreen(
    photoUrl: String,
    displayName: String,
    sharedKey: String,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onBack: () -> Unit,
    isOwnProfile: Boolean = false,
    currentBio: String = "",
    myUid: String? = null,
    chatViewModel: ChatViewModel? = null
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    // زي واتساب: لقطة الشاشة ممنوعة دايمًا على صورة البروفايل الكبيرة، حتى لو الخيار العام مقفول
    DisposableEffect(Unit) {
        var x: android.content.Context? = context
        while (x is android.content.ContextWrapper && x !is android.app.Activity) x = x.baseContext
        val w = (x as? android.app.Activity)?.window
        w?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { com.creatix.chatapp.ui.AppLock.applySecure(context) }
    }
    var menuExpanded by remember { mutableStateOf(false) }
    var showBioEditor by remember { mutableStateOf(false) }
    var isUploadingPhoto by remember { mutableStateOf(false) }

    val canEdit = isOwnProfile && myUid != null && chatViewModel != null

    val pickPhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        if (myUid == null || chatViewModel == null) return@rememberLauncherForActivityResult
        isUploadingPhoto = true
        coroutineScope.launch {
            val bytes = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.readBytes() }
            val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
            if (bytes != null) {
                chatViewModel.updateMyPhoto(context, myUid, bytes, "profile.${mime.substringAfterLast('/')}", mime)
            }
            isUploadingPhoto = false
        }
    }

    with(sharedTransitionScope) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(com.creatix.chatapp.ui.theme.ScrimBlack)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() }
                ) { onBack() }
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                // الصورة بتتحسب على مساحة الشاشة الحقيقية (بما فيها الوضع الأفقي والشاشة المقسومة).
                // شيلنا الـ sharedElement من الصورة نفسها: كان بيسيب الصورة على مقياس الانتقال
                // فتطلع شرطة رفيعة في وضع العرض بدل ما تتمدد.
                com.creatix.chatapp.ui.screens.FittedImage(
                    model = photoUrl,
                    contentDescription = displayName
                )
                if (isUploadingPhoto) {
                    Box(modifier = Modifier.fillMaxSize().align(Alignment.Center), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = com.creatix.chatapp.ui.theme.OnDark)
                    }
                }
            }

            // الاسم فوق على اليمين في العربي (وبيتقلب شمال في الإنجليزي) زي باقي شاشات الصور
            Text(
                text = displayName,
                color = com.creatix.chatapp.ui.theme.OnDark,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.62f), Color.Transparent)
                        )
                    )
                    .statusBarsPadding()
                    .padding(start = 20.dp, end = 56.dp, top = 14.dp, bottom = 22.dp)
            )

            if (canEdit) {
                Box(modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 4.dp, end = 4.dp)) {
                    TipIconButton(R.drawable.ic_app_more, I18n.s(R.string.options), { menuExpanded = true })
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        DropdownMenuItem(
                            text = { Text(I18n.s(R.string.change_photo)) },
                            leadingIcon = { Icon(androidx.compose.ui.res.painterResource(com.creatix.chatapp.R.drawable.ic_app_camera), contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                pickPhotoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(I18n.s(R.string.edit_bio)) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_app_pencil), contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                showBioEditor = true
                            }
                        )
                    }
                }
            }
        }
    }

    if (canEdit && showBioEditor) {
        var bio by remember { mutableStateOf(currentBio) }
        AlertDialog(
            onDismissRequest = { showBioEditor = false },
            title = { Text(I18n.s(R.string.bio)) },
            text = {
                OutlinedTextField(
                    value = bio,
                    onValueChange = { bio = it },
                    placeholder = { Text(I18n.s(R.string.write_short_bio)) },
                    shape = RoundedCornerShape(12.dp),
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    chatViewModel?.updateMyBio(myUid!!, bio)
                    showBioEditor = false
                }) { Text(I18n.s(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { showBioEditor = false }) { Text(I18n.s(R.string.cancel)) } }
        )
    }
}
