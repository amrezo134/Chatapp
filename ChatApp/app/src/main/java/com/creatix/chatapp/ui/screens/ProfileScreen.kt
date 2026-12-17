package com.creatix.chatapp.ui.screens

import com.creatix.chatapp.util.friendlyError

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ExitToApp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.tasks.await
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.creatix.chatapp.data.backup.DriveBackupManager
import com.creatix.chatapp.repository.ChatRepository
import com.creatix.chatapp.ui.theme.ChatAppBrandGradient
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.common.api.ApiException
import com.creatix.chatapp.viewmodel.AuthViewModel
import com.creatix.chatapp.viewmodel.ChatViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.creatix.chatapp.ui.theme.chatSwitchColors

/**
 * صفحة "الملف الشخصي": بتتفتح من زرار التلات نقط في قائمة المحادثات.
 * بتعرض صورة وبيانات المستخدم الحالي، وتحتها زرار تسجيل الخروج.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
fun ProfileScreen(
    authViewModel: AuthViewModel,
    chatViewModel: ChatViewModel,
    onBack: () -> Unit,
    onLoggedOut: () -> Unit,
    onOpenMyPhoto: () -> Unit,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope
) {
    val myUid = authViewModel.currentUid ?: return
    val myProfile by chatViewModel.myProfile.collectAsState()
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var isUploadingPhoto by remember { mutableStateOf(false) }

    LaunchedEffect(myUid) { chatViewModel.loadMyProfile(myUid) }

    val pickPhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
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

    val displayName = myProfile?.displayName?.ifBlank { null }
        ?: authViewModel.currentDisplayName?.ifBlank { null }
        ?: "أنا"
    val photoUrl = myProfile?.photoUrl.orEmpty()

    Scaffold(
        topBar = {
            Box(modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)) {
                TopAppBar(
                    title = { Text("الملف الشخصي", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold) },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                    navigationIcon = {
                        com.creatix.chatapp.ui.components.TipIconButton(
                            com.creatix.chatapp.R.drawable.ic_app_back,
                            "رجوع",
                            onBack,
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(16.dp))

            with(sharedTransitionScope) {
                Box {
                    if (photoUrl.isNotBlank()) {
                        AsyncImage(
                            model = photoUrl,
                            contentDescription = displayName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(128.dp)
                                .shadow(8.dp, CircleShape)
                                .clip(CircleShape)
                                .border(3.dp, MaterialTheme.colorScheme.primary, CircleShape)
                                .sharedElement(
                                    state = rememberSharedContentState(key = "profile-$myUid"),
                                    animatedVisibilityScope = animatedVisibilityScope
                                )
                                .clickable { onOpenMyPhoto() }
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(128.dp)
                                .shadow(8.dp, CircleShape)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .sharedElement(
                                    state = rememberSharedContentState(key = "profile-$myUid"),
                                    animatedVisibilityScope = animatedVisibilityScope
                                )
                                .clickable {
                                    pickPhotoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                (displayName.firstOrNull() ?: '?').toString(),
                                fontSize = 44.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(38.dp)
                            .shadow(4.dp, CircleShape)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .clickable {
                                pickPhotoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (isUploadingPhoto) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = com.creatix.chatapp.ui.theme.OnDark)
                        } else {
                            Icon(androidx.compose.ui.res.painterResource(com.creatix.chatapp.R.drawable.ic_app_camera), contentDescription = "غيّر صورة البروفايل", tint = com.creatix.chatapp.ui.theme.OnDark, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))

            Text(
                text = displayName,
                style = MaterialTheme.typography.headlineSmall
            )

            val myUsername = myProfile?.username.orEmpty()
            if (myUsername.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "@$myUsername",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(24.dp))

            // ---- بطاقة النسخ الاحتياطي (Google Drive) ----
            var backupEnabled by remember { mutableStateOf(false) }
            var backupBusy by remember { mutableStateOf(false) }
            var lastBackupAt by remember { mutableStateOf(DriveBackupManager.lastBackupAt(context)) }
            var backupMessage by remember { mutableStateOf<String?>(null) }
            val chatRepository = remember { ChatRepository() }

            LaunchedEffect(myUid) { backupEnabled = chatRepository.isBackupEnabled(myUid) }

            val driveSignInLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartActivityForResult()
            ) { result ->
                val account = try {
                    GoogleSignIn.getSignedInAccountFromIntent(result.data).getResult(ApiException::class.java)
                } catch (e: ApiException) {
                    e.printStackTrace()
                    null
                }
                if (account != null) {
                    coroutineScope.launch {
                        try { chatRepository.setBackupEnabled(myUid, true) } catch (e: Exception) { e.printStackTrace() }
                        backupEnabled = true
                        backupBusy = true
                        backupMessage = try {
                            val n = DriveBackupManager.backupNow(context, myUid)
                            lastBackupAt = DriveBackupManager.lastBackupAt(context)
                            "اتعملت نسخة من $n رسالة"
                        } catch (e: Exception) {
                            "فشل النسخ: ${friendlyError(e)}"
                        }
                        backupBusy = false
                    }
                }
            }

            PrivacyCard(myUid)
            com.creatix.chatapp.ui.AppLockCard()
            AppearanceNotifCard()
            LookCard()
            Spacer(Modifier.height(12.dp))
            StorageCard()
            Spacer(Modifier.height(12.dp))
            LoginGuardCard()
            Spacer(Modifier.height(12.dp))
            E2eeCard()
            CallLogCard()

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "النسخ الاحتياطي (Google Drive)",
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(colors = chatSwitchColors(), checked = backupEnabled, onCheckedChange = { want ->
                            if (want && DriveBackupManager.signedInAccount(context) == null) {
                                val client = GoogleSignIn.getClient(context, DriveBackupManager.signInOptions())
                                driveSignInLauncher.launch(client.signInIntent)
                            } else {
                                backupEnabled = want
                                coroutineScope.launch {
                                    try { chatRepository.setBackupEnabled(myUid, want) } catch (e: Exception) { e.printStackTrace() }
                                }
                            }
                        })
                    }
                    Text(
                        "نسخة من رسايلك في مجلد مخفي في حسابك على Google Drive، بترجعها لو التليفون ضاع أو اتفرمت.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (lastBackupAt > 0) {
                        Text(
                            "آخر نسخة: " + android.text.format.DateFormat.format("yyyy-MM-dd hh:mm a", lastBackupAt),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    backupMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    Spacer(Modifier.height(4.dp))
                    Row {
                        TextButton(
                            enabled = !backupBusy && backupEnabled,
                            onClick = {
                                coroutineScope.launch {
                                    backupBusy = true
                                    backupMessage = try {
                                        val n = DriveBackupManager.backupNow(context, myUid)
                                        lastBackupAt = DriveBackupManager.lastBackupAt(context)
                                        "اتعملت نسخة من $n رسالة"
                                    } catch (e: Exception) {
                                        "فشل النسخ: ${friendlyError(e)}"
                                    }
                                    backupBusy = false
                                }
                            }
                        ) { Text(if (backupBusy) "جاري النسخ..." else "انسخ الآن") }
                        TextButton(
                            enabled = !backupBusy && DriveBackupManager.signedInAccount(context) != null,
                            onClick = {
                                coroutineScope.launch {
                                    backupBusy = true
                                    backupMessage = try {
                                        val n = DriveBackupManager.restoreNow(context)
                                        if (n == null) "مفيش نسخة احتياطية على Drive" else "اتسترجعت $n رسالة"
                                    } catch (e: Exception) {
                                        "فشل الاسترجاع: ${friendlyError(e)}"
                                    }
                                    backupBusy = false
                                }
                            }
                        ) { Text("استرجاع") }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            var showDelete by remember { mutableStateOf(false) }
            var delPassword by remember { mutableStateOf("") }
            var delError by remember { mutableStateOf<String?>(null) }
            var delBusy by remember { mutableStateOf(false) }
            if (showDelete) {
                AlertDialog(
                    onDismissRequest = { if (!delBusy) showDelete = false },
                    title = { Text("حذف الحساب نهائيًا؟") },
                    text = {
                        Column {
                            Text("هيتمسح حسابك وأصحابك ورسايلك اللي على التليفون، ومينفعش ترجعه. اليوزرنيم بيفضل محجوز. اكتب الباسورد للتأكيد.")
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = delPassword, onValueChange = { delPassword = it },
                                label = { Text("الباسورد") }, singleLine = true,
                                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation()
                            )
                            delError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        }
                    },
                    confirmButton = {
                        TextButton(enabled = !delBusy && delPassword.isNotBlank(), onClick = {
                            delBusy = true; delError = null
                            authViewModel.deleteAccount(delPassword) { err ->
                                delBusy = false
                                if (err == null) { showDelete = false; onLoggedOut() } else delError = err
                            }
                        }) { Text("احذف", color = MaterialTheme.colorScheme.error) }
                    },
                    dismissButton = { TextButton(enabled = !delBusy, onClick = { showDelete = false }) { Text("إلغاء") } }
                )
            }
            TextButton(onClick = { delPassword = ""; delError = null; showDelete = true }, modifier = Modifier.fillMaxWidth()) {
                Text("حذف الحساب", color = MaterialTheme.colorScheme.error)
            }

            Button(
                onClick = {
                    authViewModel.logout()
                    onLoggedOut()
                },
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                ),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                Icon(androidx.compose.ui.res.painterResource(com.creatix.chatapp.R.drawable.ic_app_fwd), contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("تسجيل الخروج", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}


/** إعدادات الخصوصية + قايمة المحظورين. محفوظة في مستند المستخدم، والتطبيق عند الطرف التاني بيحترمها. */
@Composable
private fun PrivacyCard(myUid: String) {
    val db = remember { com.google.firebase.firestore.FirebaseFirestore.getInstance() }
    val userRef = remember { db.collection("users").document(myUid) }
    var hideOnline by remember { mutableStateOf(false) }
    var noReceipts by remember { mutableStateOf(false) }
    var hidePhoto by remember { mutableStateOf(false) }
    var noGroupAdds by remember { mutableStateOf(false) }
    var showBlocked by remember { mutableStateOf(false) }
    var blocked by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    LaunchedEffect(myUid) {
        try {
            val d = userRef.get().await()
            hideOnline = d.getBoolean("hideOnline") == true
            noReceipts = d.getBoolean("noReadReceipts") == true
            hidePhoto = d.getBoolean("hidePhoto") == true
            noGroupAdds = d.getBoolean("noGroupAdds") == true
        } catch (e: Exception) { e.printStackTrace() }
    }
    fun save(field: String, v: Boolean) { userRef.update(field, v) }
    @Composable
    fun row(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(colors = chatSwitchColors(), checked = checked, onCheckedChange = onChange)
        }
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("الخصوصية", fontWeight = FontWeight.SemiBold)
            row("إخفاء متصل الآن", hideOnline) { hideOnline = it; save("hideOnline", it) }
            row("إيقاف علامة \"تمت القراءة\" عند اللي بيراسلني", noReceipts) { noReceipts = it; save("noReadReceipts", it) }
            row("إخفاء صورتي عن الأصحاب", hidePhoto) { hidePhoto = it; save("hidePhoto", it) }
            row("محدش يضيفني في جروب", noGroupAdds) { noGroupAdds = it; save("noGroupAdds", it) }
            Text("الإعدادات دي بيحترمها التطبيق عند أصحابك.", style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = {
                showBlocked = true
                db.collection("users").document(myUid).collection("blocked").get().addOnSuccessListener { s ->
                    blocked = s.documents.map { it.id to (it.getString("name") ?: "") }
                }
            }) { Text("المحظورين") }
        }
    }

    // نغمة رنين المكالمات: افتراضي نغمة النظام، والمستخدم يختار من نغمات التليفون
    val ringCtx = androidx.compose.ui.platform.LocalContext.current
    var showRingtones by remember { mutableStateOf(false) }
    var ringLabel by remember { mutableStateOf(com.creatix.chatapp.call.CallRingtoneStore.label(ringCtx)) }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("المكالمات", fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("نغمة الرنين: $ringLabel", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { showRingtones = true }) { Text("تغيير") }
            }
            Text(
                "الافتراضي نغمة Chatapp، وتقدر تغيّرها لأي نغمة على تليفونك. الرنة بتحترم الوضع الصامت والاهتزاز: لو التليفون صامت مش هترن.",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
    if (showRingtones) {
        val ringList = remember { com.creatix.chatapp.call.CallRingtoneStore.available(ringCtx) }
        AlertDialog(
            onDismissRequest = { showRingtones = false },
            title = { Text("نغمة رنين المكالمات") },
            text = {
                Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                    ringList.forEach { pair ->
                        Text(
                            pair.first,
                            modifier = Modifier.fillMaxWidth().clickable {
                                com.creatix.chatapp.call.CallRingtoneStore.set(ringCtx, pair.second)
                                ringLabel = com.creatix.chatapp.call.CallRingtoneStore.label(ringCtx)
                                showRingtones = false
                            }.padding(vertical = 12.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    com.creatix.chatapp.call.CallRingtoneStore.clear(ringCtx)
                    ringLabel = com.creatix.chatapp.call.CallRingtoneStore.label(ringCtx)
                    showRingtones = false
                }) { Text("الرنة الافتراضية") }
            },
            dismissButton = { TextButton(onClick = { showRingtones = false }) { Text("إغلاق") } }
        )
    }
    if (showBlocked) {
        AlertDialog(
            onDismissRequest = { showBlocked = false },
            title = { Text("المحظورين") },
            text = {
                Column {
                    if (blocked.isEmpty()) Text("مفيش حد محظور")
                    blocked.forEach { (uid, name) ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text(name.ifBlank { "مستخدم محظور" }, modifier = Modifier.weight(1f))
                            TextButton(onClick = {
                                db.collection("users").document(myUid).collection("blocked").document(uid).delete()
                                blocked = blocked.filter { it.first != uid }
                            }) { Text("إلغاء الحظر") }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showBlocked = false }) { Text("إغلاق") } }
        )
    }
}

/** الوضع الليلي + إعدادات الإشعارات (على الجهاز ده) */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearanceNotifCard() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val mode = com.creatix.chatapp.util.ThemePrefs.mode
    var msgOn by remember { mutableStateOf(com.creatix.chatapp.util.NotifPrefs.messagesOn(ctx)) }
    var grpOn by remember { mutableStateOf(com.creatix.chatapp.util.NotifPrefs.groupsOn(ctx)) }
    var hide by remember { mutableStateOf(com.creatix.chatapp.util.NotifPrefs.hideContent(ctx)) }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("الشكل", fontWeight = FontWeight.SemiBold)
            FlowRow {
                listOf(0 to "زي النظام", 1 to "فاتح", 2 to "داكن (ليلي)").forEach { (m, label) ->
                    FilterChip(
                        selected = mode == m,
                        onClick = { com.creatix.chatapp.util.ThemePrefs.set(ctx, m) },
                        label = { Text(label) },
                        modifier = Modifier.padding(end = 6.dp)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("الإشعارات (على الجهاز ده)", fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("إشعارات الرسايل", modifier = Modifier.weight(1f))
                Switch(colors = chatSwitchColors(), checked = msgOn, onCheckedChange = { msgOn = it; com.creatix.chatapp.util.NotifPrefs.set(ctx, "messages", it) })
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("إشعارات الجروبات", modifier = Modifier.weight(1f))
                Switch(colors = chatSwitchColors(), checked = grpOn, onCheckedChange = { grpOn = it; com.creatix.chatapp.util.NotifPrefs.set(ctx, "groups", it) })
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("إخفاء نص الرسالة في الإشعار", modifier = Modifier.weight(1f))
                Switch(colors = chatSwitchColors(), checked = hide, onCheckedChange = { hide = it; com.creatix.chatapp.util.NotifPrefs.set(ctx, "hide", it) })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LookCard() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val fs = com.creatix.chatapp.util.LookPrefs.fontScale
    val wp = com.creatix.chatapp.util.LookPrefs.wallpaper
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("حجم الخط", fontWeight = FontWeight.SemiBold)
            FlowRow {
                listOf(0.85f to "صغير", 1f to "عادي", 1.15f to "كبير", 1.3f to "كبير جدًا").forEach { (v, label) ->
                    FilterChip(selected = fs == v, onClick = { com.creatix.chatapp.util.LookPrefs.setFont(ctx, v) },
                        label = { Text(label) }, modifier = Modifier.padding(end = 6.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("خلفية الشات", fontWeight = FontWeight.SemiBold)
            FlowRow {
                listOf(0 to "نمط", 1 to "أخضر", 2 to "أزرق", 3 to "وردي", 4 to "رملي", 5 to "سادة").forEach { (v, label) ->
                    FilterChip(selected = wp == v, onClick = { com.creatix.chatapp.util.LookPrefs.setWallpaper(ctx, v) },
                        label = { Text(label) }, modifier = Modifier.padding(end = 4.dp))
                }
            }
            var showWallpaperPicker by remember { mutableStateOf(false) }
            val hasOwn = com.creatix.chatapp.util.Wallpapers.hasGlobal(ctx)
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(
                    if (hasOwn) "فيه صورة خلفية خاصة بيك" else "تقدر تحط صورة من معرضك خلفية لكل الشاتات",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { showWallpaperPicker = true }) {
                    Text(if (hasOwn) "تغيير الصورة" else "صورة من المعرض")
                }
            }
            if (showWallpaperPicker) WallpaperPickerDialog(null) { showWallpaperPicker = false }
            Spacer(Modifier.height(8.dp))
            Text("عن التطبيق", fontWeight = FontWeight.SemiBold)
            val ver = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "" }
            Text("Chatapp إصدار $ver", style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = {
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_TEXT, "جرّب تطبيق Chatapp: https://github.com/amrezo134/chatapp-downloads/releases/latest")
                }
                ctx.startActivity(android.content.Intent.createChooser(send, "ادعُ صديق").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text("ادعُ صديق") }
            TextButton(onClick = {
                ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse("https://creatix-chat.pages.dev/privacy")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text("سياسة الخصوصية") }
        }
    }
}

@Composable
private fun CallLogCard() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var open by remember { mutableStateOf(false) }
    var version by remember { mutableStateOf(0) }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("سجل المكالمات", fontWeight = FontWeight.SemiBold)
            TextButton(onClick = { open = true }) { Text("افتح السجل") }
        }
    }
    if (open) {
        val items = remember(version) { com.creatix.chatapp.call.CallLog.all(ctx) }
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text("سجل المكالمات") },
            text = {
                if (items.isEmpty()) Text("مفيش مكالمات لسه")
                else androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(items.size) { i ->
                        val e = items[i]
                        val arrow = if (e.incoming) "" else ""
                        val kind = if (e.video) "فيديو" else "صوت"
                        val res = when (e.outcome) {
                            "done" -> "${e.durationSec / 60}:${"%02d".format(e.durationSec % 60)}"
                            "missed" -> "فاتتك"
                            "declined" -> "رفضتها"
                            else -> "مفيش رد"
                        }
                        Column(Modifier.padding(vertical = 6.dp)) {
                            Text("$arrow ${e.peerName.ifBlank { "؟" }} ($kind) - $res",
                                color = if (e.outcome == "missed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                            Text(android.text.format.DateFormat.format("yyyy-MM-dd hh:mm a", e.at).toString(), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { open = false }) { Text("إغلاق") } },
            dismissButton = { TextButton(onClick = { com.creatix.chatapp.call.CallLog.clear(ctx); version++ }) { Text("مسح السجل") } }
        )
    }
}
