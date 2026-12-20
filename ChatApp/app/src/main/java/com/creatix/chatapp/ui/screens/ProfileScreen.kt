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
import androidx.compose.ui.draw.rotate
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
import com.creatix.chatapp.ui.components.AppCard
import com.creatix.chatapp.ui.theme.ChatAppBrandGradient
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.common.api.ApiException
import com.creatix.chatapp.viewmodel.AuthViewModel
import com.creatix.chatapp.viewmodel.ChatViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.creatix.chatapp.ui.theme.chatSwitchColors
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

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
        ?: I18n.s(R.string.me)
    val photoUrl = myProfile?.photoUrl.orEmpty()

    Scaffold(
        topBar = {
            Box(modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)) {
                TopAppBar(
                    title = { Text("حسابي", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold, fontSize = 20.sp) },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                    navigationIcon = {
                        com.creatix.chatapp.ui.components.TipIconButton(
                            com.creatix.chatapp.R.drawable.ic_app_back,
                            I18n.s(R.string.back),
                            onBack,
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    },
                    actions = {
                        com.creatix.chatapp.ui.components.TipIconButton(
                            com.creatix.chatapp.R.drawable.ic_app_pencil,
                            "تعديل الملف",
                            {
                                pickPhotoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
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
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(16.dp))

            ProfileIdentity(
                name = displayName,
                phone = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.phoneNumber.orEmpty(),
                username = myProfile?.username.orEmpty()
            ) {
                with(sharedTransitionScope) {
                    Box {
                        if (photoUrl.isNotBlank()) {
                            AsyncImage(
                                model = photoUrl,
                                contentDescription = displayName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(92.dp)
                                    .clip(CircleShape)
                                    .sharedElement(
                                        state = rememberSharedContentState(key = "profile-$myUid"),
                                        animatedVisibilityScope = animatedVisibilityScope
                                    )
                                    .clickable { onOpenMyPhoto() }
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(92.dp)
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
                                    fontSize = 30.sp,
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

            // ---- بطاقة الحساب: صفوف بأيقونة وسهم زي الموكاب، وكل صف بيفتح تفاصيله في شيت ----
            var sheet by remember { mutableStateOf("") }
            val themeLabel = when (com.creatix.chatapp.util.ThemePrefs.mode) {
                1 -> "فاتح"
                2 -> "داكن"
                else -> "زي النظام"
            }
            ProfileAccountRows(themeLabel = themeLabel, onRow = { sheet = it })
            if (sheet.isNotEmpty()) {
                val sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
                androidx.compose.material3.ModalBottomSheet(
                    onDismissRequest = { sheet = "" },
                    sheetState = sheetState
                ) {
                    Column(
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp)
                    ) {
                        Text(
                            when (sheet) {
                                "notif" -> "الإشعارات"
                                "privacy" -> "الخصوصية"
                                "look" -> androidx.compose.ui.res.stringResource(com.creatix.chatapp.R.string.settings_appearance)
                                "storage" -> "المساحة والتخزين"
                                "security" -> "الأمان"
                                "about" -> "عن التطبيق"
                                "lang" -> com.creatix.chatapp.i18n.I18n.s(com.creatix.chatapp.R.string.app_language)
                                else -> "سجل المكالمات"
                            },
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            modifier = Modifier.padding(start = 6.dp, bottom = 10.dp)
                        )
                        when (sheet) {
                            "notif" -> NotificationsCard()
                            "privacy" -> PrivacyCard(myUid)
                            "look" -> LookCard()
                            "storage" -> StorageCard()
                            "security" -> Column {
                                com.creatix.chatapp.ui.AppLockCard()
                                com.creatix.chatapp.ui.AccountPasswordCard()
                                Spacer(Modifier.height(10.dp))
                                LoginGuardCard()
                                Spacer(Modifier.height(10.dp))
                                MailAppCard()
                                Spacer(Modifier.height(10.dp))
                                E2eeCard()
                            }
                            "about" -> AboutCard()
                            "lang" -> LanguageCard()
                            else -> CallLogCard()
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }
            }

            AppCard(modifier = Modifier.fillMaxWidth()) {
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
                                label = { Text(I18n.s(R.string.password)) }, singleLine = true,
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
                    dismissButton = { TextButton(enabled = !delBusy, onClick = { showDelete = false }) { Text(I18n.s(R.string.cancel)) } }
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
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val userRef = remember { db.collection("users").document(myUid) }
    var hideOnline by remember { mutableStateOf(false) }
    var hideLastSeen by remember { mutableStateOf(!com.creatix.chatapp.util.LookPrefs.showLastSeen) }
    var noReceipts by remember { mutableStateOf(false) }
    var hidePhoto by remember { mutableStateOf(false) }
    var noGroupAdds by remember { mutableStateOf(false) }
    var showBlocked by remember { mutableStateOf(false) }
    var blocked by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    LaunchedEffect(myUid) {
        try {
            val d = userRef.get().await()
            hideOnline = d.getBoolean("hideOnline") == true
            hideLastSeen = d.getBoolean("hideLastSeen") == true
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
    AppCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("الخصوصية", fontWeight = FontWeight.SemiBold)
            row("إخفاء متصل الآن", hideOnline) { hideOnline = it; save("hideOnline", it) }
            // آخر ظهور: بيخفي اللي هو شايفه من الآخرين، وبيوقف بث آخر ظهوره هو كمان
            row("إخفاء آخر ظهور", hideLastSeen) {
                hideLastSeen = it
                save("hideLastSeen", it)
                com.creatix.chatapp.util.LookPrefs.setShowLastSeen(ctx, !it)
            }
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
            confirmButton = { TextButton(onClick = { showBlocked = false }) { Text(I18n.s(R.string.close)) } }
        )
    }
}

/** مفاتيح الإشعارات لوحدها، بقيم جاهزة، عشان تترسم وتتشاف من غير جهاز. */
@Composable
internal fun NotificationSwitchRows(
    msgOn: Boolean,
    onMsg: (Boolean) -> Unit,
    grpOn: Boolean,
    onGrp: (Boolean) -> Unit,
    hide: Boolean,
    onHide: (Boolean) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text("إشعارات الرسايل", modifier = Modifier.weight(1f))
        Switch(colors = chatSwitchColors(), checked = msgOn, onCheckedChange = onMsg)
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text("إشعارات الجروبات", modifier = Modifier.weight(1f))
        Switch(colors = chatSwitchColors(), checked = grpOn, onCheckedChange = onGrp)
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text("إخفاء نص الرسالة في الإشعار", modifier = Modifier.weight(1f))
        Switch(colors = chatSwitchColors(), checked = hide, onCheckedChange = onHide)
    }
}

/** نغمة رنين المكالمات: إعداد صوت للإشعارات، مكانه قسم الإشعارات مش الخصوصية. */
@Composable
private fun CallRingtoneCard() {
    // نغمة رنين المكالمات: افتراضي نغمة النظام، والمستخدم يختار من نغمات التليفون
    val ringCtx = androidx.compose.ui.platform.LocalContext.current
    var showRingtones by remember { mutableStateOf(false) }
    var ringLabel by remember { mutableStateOf(com.creatix.chatapp.call.CallRingtoneStore.label(ringCtx)) }
    AppCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("نغمة المكالمات", fontWeight = FontWeight.SemiBold)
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
            dismissButton = { TextButton(onClick = { showRingtones = false }) { Text(I18n.s(R.string.close)) } }
        )
    }
}

/** إعدادات الإشعارات (على الجهاز ده). الشكل مش هنا، مكانه قسم المظهر. */
@Composable
internal fun NotificationsCard() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var msgOn by remember { mutableStateOf(com.creatix.chatapp.util.NotifPrefs.messagesOn(ctx)) }
    var grpOn by remember { mutableStateOf(com.creatix.chatapp.util.NotifPrefs.groupsOn(ctx)) }
    var hide by remember { mutableStateOf(com.creatix.chatapp.util.NotifPrefs.hideContent(ctx)) }
    AppCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("الإشعارات (على الجهاز ده)", fontWeight = FontWeight.SemiBold)
            NotificationSwitchRows(
                msgOn = msgOn, onMsg = { msgOn = it; com.creatix.chatapp.util.NotifPrefs.set(ctx, "messages", it) },
                grpOn = grpOn, onGrp = { grpOn = it; com.creatix.chatapp.util.NotifPrefs.set(ctx, "groups", it) },
                hide = hide, onHide = { hide = it; com.creatix.chatapp.util.NotifPrefs.set(ctx, "hide", it) }
            )
            Spacer(Modifier.height(10.dp))
            // إذن إشعار المكالمات بملء الشاشة: ده إعداد إشعارات، مكانه هنا مش في المظهر
            com.creatix.chatapp.ui.components.FullScreenCallSettingRow(
                supported = com.creatix.chatapp.ui.components.FullScreenIntentAccess.isSupported(),
                allowed = com.creatix.chatapp.ui.components.FullScreenIntentAccess.isAllowed(ctx),
                onOpenSettings = { com.creatix.chatapp.ui.components.FullScreenIntentAccess.openSettings(ctx) }
            )
            Spacer(Modifier.height(10.dp))
            CallRingtoneCard()
        }
    }
}

/** تطبيق البريد: بيخص كود الدخول، فمكانه قسم الأمان جنب حارس الدخول. */
@Composable
internal fun MailAppCard() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // حالة تطبيق البريد بتتحدّث كل مرة الشاشة ترجع للمقدمة (مثلاً بعد ما ينزّله من المتصفح)
    var mailInstalled by remember { mutableStateOf(com.creatix.chatapp.util.MailApp.isInstalled(ctx)) }
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                mailInstalled = com.creatix.chatapp.util.MailApp.isInstalled(ctx)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    AppCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            com.creatix.chatapp.ui.components.MailAppSettingRow(
                installed = mailInstalled,
                onOpen = { com.creatix.chatapp.util.MailApp.open(ctx) },
                onDownload = { com.creatix.chatapp.util.MailApp.openDownloadPage(ctx) }
            )
        }
    }
}

/** عن التطبيق: الإصدار والدعوة وسياسة الخصوصية. قسم لوحده، مش جوه المظهر. */
@Composable
internal fun AboutCard() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    AppCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Spacer(Modifier.height(8.dp))
            Text("عن التطبيق", fontWeight = FontWeight.SemiBold)
            val ver = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "" }
            Text(ctx.getString(com.creatix.chatapp.R.string.app_version, ver), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = {
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_TEXT, ctx.getString(com.creatix.chatapp.R.string.invite_friend_text, "https://github.com/amrezo134/chatapp-downloads/releases/latest"))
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

/**
 * لغة التطبيق: عربي (الافتراضي) أو إنجليزي.
 * بتتحفظ على الجهاز، والتطبيق كله بيعيد رسم نفسه على طول من غير ما يتقفل.
 */
@Composable
internal fun LanguageCard() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var current by remember { mutableStateOf(com.creatix.chatapp.i18n.I18n.current()) }
    fun pick(code: String) {
        com.creatix.chatapp.i18n.I18n.set(ctx, code)
        current = com.creatix.chatapp.i18n.I18n.current()
    }
    AppCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(
                com.creatix.chatapp.i18n.I18n.s(com.creatix.chatapp.R.string.app_language),
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(6.dp))
            LanguageOption("العربية", current == com.creatix.chatapp.i18n.I18n.AR) { pick(com.creatix.chatapp.i18n.I18n.AR) }
            LanguageOption("English", current == com.creatix.chatapp.i18n.I18n.EN) { pick(com.creatix.chatapp.i18n.I18n.EN) }
            Text(
                com.creatix.chatapp.i18n.I18n.s(com.creatix.chatapp.R.string.language_note),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

/** صف اختيار لغة: اسم اللغة بلغتها نفسها + علامة صح على المختار */
@Composable
private fun LanguageOption(label: String, selected: Boolean, onPick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onPick() }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onPick)
        Text(label, modifier = Modifier.weight(1f).padding(start = 6.dp), style = MaterialTheme.typography.bodyLarge)
    }
}

/** الشكل: زي النظام / فاتح / داكن. ده قسم المظهر. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppearanceCard() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val mode = com.creatix.chatapp.util.ThemePrefs.mode
    AppCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(
                androidx.compose.ui.res.stringResource(com.creatix.chatapp.R.string.settings_appearance),
                fontWeight = FontWeight.SemiBold
            )
            FlowRow {
                listOf(
                    0 to androidx.compose.ui.res.stringResource(com.creatix.chatapp.R.string.theme_follow_system),
                    1 to androidx.compose.ui.res.stringResource(com.creatix.chatapp.R.string.theme_light),
                    2 to androidx.compose.ui.res.stringResource(com.creatix.chatapp.R.string.theme_dark)
                ).forEach { (m, label) ->
                    FilterChip(
                        selected = mode == m,
                        onClick = { com.creatix.chatapp.util.ThemePrefs.set(ctx, m) },
                        label = { Text(label) },
                        modifier = Modifier.padding(end = 6.dp)
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            Text(
                "لون فقاعة الرسايل اللي بتبعتها",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            val bubbleDark = com.creatix.chatapp.ui.theme.appIsDark()
            val bubbleNow = com.creatix.chatapp.util.BubblePrefs.color
            FlowRow {
                listOf(0 to "الافتراضي", 1 to "بمبي", 2 to "أزرق", 3 to "أخضر").forEach { (v, label) ->
                    val picked = bubbleNow == v
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(end = 14.dp, bottom = 4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(com.creatix.chatapp.ui.theme.sentBubbleColor(v, bubbleDark))
                                .border(
                                    width = if (picked) 2.dp else 1.dp,
                                    color = if (picked) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                                    shape = CircleShape
                                )
                                .clickable { com.creatix.chatapp.util.BubblePrefs.set(ctx, v) },
                            contentAlignment = Alignment.Center
                        ) {
                            if (picked) {
                                Icon(
                                    painter = androidx.compose.ui.res.painterResource(com.creatix.chatapp.R.drawable.ic_app_check),
                                    contentDescription = null,
                                    tint = com.creatix.chatapp.ui.theme.onSentBubbleColor(v, bubbleDark),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            label,
                            fontSize = 11.sp,
                            color = if (picked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LookCard() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    AppearanceCard()
    Spacer(Modifier.height(10.dp))
    val fs = com.creatix.chatapp.util.LookPrefs.fontScale
    val wp = com.creatix.chatapp.util.LookPrefs.wallpaper
    AppCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("حجم الخط", fontWeight = FontWeight.SemiBold)
            FlowRow {
                listOf(0.85f to "صغير", 1f to I18n.s(R.string.normal), 1.15f to "كبير", 1.3f to "كبير جدًا").forEach { (v, label) ->
                    FilterChip(selected = fs == v, onClick = { com.creatix.chatapp.util.LookPrefs.setFont(ctx, v) },
                        label = { Text(label) }, modifier = Modifier.padding(end = 6.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(I18n.s(R.string.chat_background), fontWeight = FontWeight.SemiBold)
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
            // إعداد الشاشة المقسومة: مفتاح + اختيار الاتجاهات
            com.creatix.chatapp.ui.components.SplitViewSetting(
                splitOn = com.creatix.chatapp.util.LookPrefs.splitView,
                orientation = com.creatix.chatapp.util.LookPrefs.splitOrientation,
                onToggleSplit = { com.creatix.chatapp.util.LookPrefs.setSplitView(ctx, it) },
                onOrientation = { com.creatix.chatapp.util.LookPrefs.setSplitOrientation(ctx, it) }
            )
        }
    }
}

@Composable
private fun CallLogCard() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var open by remember { mutableStateOf(false) }
    var version by remember { mutableStateOf(0) }
    AppCard(modifier = Modifier.fillMaxWidth()) {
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
                        val kind = if (e.video) I18n.s(R.string.video) else I18n.s(R.string.voice)
                        val res = when (e.outcome) {
                            "done" -> "${e.durationSec / 60}:${"%02d".format(e.durationSec % 60)}"
                            "missed" -> "فاتتك"
                            "declined" -> "رفضتها"
                            else -> I18n.s(R.string.no_answer)
                        }
                        Column(Modifier.padding(vertical = 6.dp)) {
                            Text("$arrow ${e.peerName.ifBlank { "؟" }} ($kind) - $res",
                                color = if (e.outcome == "missed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                            Text(android.text.format.DateFormat.format("yyyy-MM-dd hh:mm a", e.at).toString(), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { open = false }) { Text(I18n.s(R.string.close)) } },
            dismissButton = { TextButton(onClick = { com.creatix.chatapp.call.CallLog.clear(ctx); version++ }) { Text("مسح السجل") } }
        )
    }
}

/** بطاقة صفوف الحساب زي الموكاب (أيقونة + اسم + سهم)، والمفتاح بيتبعت للشاشة تفتح تفاصيله */
@Composable
internal fun ProfileAccountRows(themeLabel: String, onRow: (String) -> Unit) {
    com.creatix.chatapp.ui.components.AppCard {
        Column(Modifier.padding(vertical = 4.dp)) {
            ProfileRow(com.creatix.chatapp.R.drawable.ic_app_bell, "الإشعارات") { onRow("notif") }
            ProfileDivider()
            ProfileRow(com.creatix.chatapp.R.drawable.ic_app_lock, "الخصوصية") { onRow("privacy") }
            ProfileDivider()
            ProfileRow(com.creatix.chatapp.R.drawable.ic_app_moon, androidx.compose.ui.res.stringResource(com.creatix.chatapp.R.string.settings_appearance), themeLabel) { onRow("look") }
            ProfileDivider()
            ProfileRow(com.creatix.chatapp.R.drawable.ic_app_folder, "المساحة والتخزين") { onRow("storage") }
            ProfileDivider()
            ProfileRow(com.creatix.chatapp.R.drawable.ic_app_shield, "الأمان") { onRow("security") }
            ProfileDivider()
            ProfileRow(com.creatix.chatapp.R.drawable.ic_app_phone, "سجل المكالمات") { onRow("calls") }
            ProfileDivider()
            ProfileRow(
                com.creatix.chatapp.R.drawable.ic_app_globe,
                com.creatix.chatapp.i18n.I18n.s(com.creatix.chatapp.R.string.app_language),
                if (com.creatix.chatapp.i18n.I18n.current() == com.creatix.chatapp.i18n.I18n.EN) "English" else "العربية"
            ) { onRow("lang") }
            ProfileDivider()
            ProfileRow(com.creatix.chatapp.R.drawable.ic_app_info, "عن التطبيق") { onRow("about") }
        }
    }
}

/** صف في بطاقة الحساب: أيقونة + الاسم + (قيمة) + سهم */
@Composable
internal fun ProfileRow(icon: Int, label: String, value: String = "", onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onOpen() }.padding(horizontal = 10.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
            Icon(
                androidx.compose.ui.res.painterResource(icon),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
        }
        Text(
            label,
            modifier = Modifier.weight(1f).padding(start = 6.dp),
            fontSize = 15.sp,
            color = MaterialTheme.colorScheme.onSurface
        )
        if (value.isNotBlank()) {
            Text(
                value,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 8.dp)
            )
        }
        Icon(
            androidx.compose.ui.res.painterResource(com.creatix.chatapp.R.drawable.ic_app_back),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp).rotate(180f)
        )
    }
}

/** فاصل بين صفوف البطاقة، بيبدأ بعد الأيقونة زي الموكاب */
@Composable
internal fun ProfileDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = 54.dp)
            .height(1.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    )
}

/** صورة الحساب واسمه ورقمه: نفس الشكل اللي في الموكاب، والصورة بتتبعت من الشاشة */
@Composable
internal fun ProfileIdentity(
    name: String,
    phone: String,
    username: String,
    avatar: @Composable () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        avatar()
        Spacer(Modifier.height(10.dp))
        Text(
            text = name,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        if (phone.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                // الأرقام واللوجين اللاتيني بيتقروا من الشمال لليمين، والقوسين بيمنعوا القلب
                text = "\u202A$phone\u202C",
                fontSize = 12.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (username.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "\u202A@$username\u202C",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
