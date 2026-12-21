package com.creatix.chatapp

import com.creatix.chatapp.util.friendlyError

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.creatix.chatapp.ui.theme.ChatAppTheme
import androidx.compose.ui.Modifier
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessaging
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.common.api.ApiException
import com.creatix.chatapp.data.backup.DriveBackupManager
import com.creatix.chatapp.repository.ChatRepository
import kotlinx.coroutines.launch
import com.creatix.chatapp.navigation.AppNavigation
import com.creatix.chatapp.update.UpdatePrompt
import com.creatix.chatapp.services.MyFirebaseMessagingService
import com.creatix.chatapp.viewmodel.AuthViewModel
import com.creatix.chatapp.repository.AiChatRepository
import com.creatix.chatapp.data.local.ChatDatabase
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

class MainActivity : androidx.fragment.app.FragmentActivity() {

    // الشات اللي لازم نفتحه لو اليوزر جاي من إشعار (state عشان يفضل يحدث الشاشة حتى لو مفيش recreate)
    private val pendingChatUid = mutableStateOf<String?>(null)
    private val pendingGroupKey = mutableStateOf<String?>(null)
    // جاي من إشعار رد المساعد الذكي
    private val pendingAi = mutableStateOf(false)
    // شاشة "الجديد": مرة واحدة بس بعد التحديث
    private val showWhatsNew = mutableStateOf(false)

    // اليوزر المسجل دخوله حاليًا (بيتحدث من AuthStateListener) — بنستخدمه لمنطق الباك اب
    private val loggedInUid = mutableStateOf<String?>(null)

    /**
     * بتاخد التوكن الحالي وتحدّثه في Firestore لليوزر المسجل دخوله دلوقتي.
     * بتترفض بصمت لو مفيش يوزر مسجل لسه، وده بالظبط اللي كان بيحصل قبل كده
     * لو الكود اتنفذ قبل ما جلسة تسجيل الدخول تسترجع نفسها.
     */
    private fun refreshFcmToken() {
        val userId = FirebaseAuth.getInstance().currentUser?.uid ?: return
        FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
            if (task.isSuccessful) {
                val token = task.result
                // مش بنكتب على السيرفر لو نفس التوكن اللي اتكتب قبل كده (كان بيكتب مع كل فتحة للتطبيق)
                val prefs = getSharedPreferences("fcm_prefs", MODE_PRIVATE)
                if (prefs.getString("sent_$userId", null) == token) return@addOnCompleteListener
                FirebaseFirestore.getInstance().collection("users")
                    .document(userId)
                    .update("fcmToken", token)
                    .addOnSuccessListener { prefs.edit().putString("sent_$userId", token).apply() }
                    .addOnFailureListener { e ->
                        Log.w("MainActivity", "Failed to save FCM token", e)
                    }
            } else {
                Log.w("MainActivity", "Failed to fetch FCM token", task.exception)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // أندرويد ١٠+ بيرسم طبقة رمادية فوق شريط التنقل الشفاف؛ بنلغيها عشان خلفية التطبيق تبان
        if (android.os.Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        super.onCreate(savedInstanceState)
        // لو الاختيار «لغة الجهاز» ولغة الموبايل اتغيرت، بنتبعها على طول
        com.creatix.chatapp.i18n.I18n.syncWithDevice()
        com.creatix.chatapp.util.CrashReporter.install(applicationContext)
        com.creatix.chatapp.util.CrashReporter.showIfAny(this)
        MyFirebaseMessagingService.ensureNotificationChannel(applicationContext)
        com.creatix.chatapp.ui.screens.ShareInbox.fromIntent(intent)
        pendingChatUid.value = intent?.getStringExtra(MyFirebaseMessagingService.EXTRA_OPEN_CHAT_UID) ?: intent?.data?.takeIf { it.scheme == "chatapp" }?.lastPathSegment
        pendingGroupKey.value = intent?.getStringExtra(MyFirebaseMessagingService.EXTRA_OPEN_GROUP_KEY)
        pendingAi.value = intent?.getStringExtra(MyFirebaseMessagingService.EXTRA_OPEN_AI) == "1"
        AiChatRepository.init(applicationContext)
        ChatDatabase.init(applicationContext)
        try { if (com.creatix.chatapp.repository.ChatRepository().hasOutbox(applicationContext)) com.creatix.chatapp.services.OutboxWorker.enqueue(applicationContext) } catch (_: Exception) { }
        com.creatix.chatapp.data.local.AiDatabase.init(applicationContext)

        // بنحاول نحدّث التوكن فورًا (لو فيه جلسة دخول محفوظة ومسترجعة بالفعل)...
        refreshFcmToken()
        // اشتراك الجروب العام: مع كل فتح للتطبيق (ولو فشل قبل كده بيتظبط هنا)
        MyFirebaseMessagingService.subscribeGlobalGroup(applicationContext)
        // ...وبرضو بنراقب أي تغيير في حالة تسجيل الدخول (زي استرجاع الجلسة بعد التثبيت الجديد
        // أو تسجيل دخول جديد) عشان نضمن إن التوكن هيتحدث حتى لو onCreate اتنفذ قبل الأوان
        FirebaseAuth.getInstance().addAuthStateListener { auth ->
            loggedInUid.value = auth.currentUser?.uid
            refreshFcmToken()
            if (auth.currentUser != null) MyFirebaseMessagingService.subscribeGlobalGroup(applicationContext)
        }

        // أول فتحة بعد التحديث: نعرض "الجديد" فوق التطبيق (مرة واحدة بس)
        showWhatsNew.value = com.creatix.chatapp.util.WhatsNewStore.shouldShow(applicationContext)

        com.creatix.chatapp.ui.AppLock.onColdStart(applicationContext)
        com.creatix.chatapp.ui.AppLock.clearLegacySecure(this)
        com.creatix.chatapp.util.AccentPrefs.load(this)
        com.creatix.chatapp.ui.AppLock.applySecure(this)
        addContentView(androidx.compose.ui.platform.ComposeView(this).apply {
            setContent { ChatAppTheme { com.creatix.chatapp.ui.AppLockOverlay(this@MainActivity) } }
        }, android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT))
        setContent {
            ChatAppTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val authViewModel = remember { AuthViewModel() }

                    // من أندرويد 13 (API 33) لازم تطلب إذن الإشعارات صراحة من المستخدم
                    val permissionLauncher = rememberLauncherForActivityResult(
                        contract = ActivityResultContracts.RequestPermission()
                    ) { /* مش محتاجين نعمل حاجة بالنتيجة */ }

                    LaunchedEffect(Unit) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }

                    // بيراقب التطبيق كله (مش الشاشة بس): لما يفتح في المقدمة online=true،
                    // لما يروح للخلفية (المستخدم يقفله أو يفتح تطبيق تاني) online=false
                    DisposableEffect(Unit) {
                        val observer = object : DefaultLifecycleObserver {
                            override fun onStart(owner: LifecycleOwner) {
                                com.creatix.chatapp.ui.AppLock.onStarted(applicationContext)
                                com.creatix.chatapp.ui.AppForeground.onStart()
                                authViewModel.setOnlinePresence(true)
                            }

                            override fun onStop(owner: LifecycleOwner) {
                                com.creatix.chatapp.ui.AppLock.onStopped()
                                com.creatix.chatapp.ui.AppForeground.onStop()
                                authViewModel.setOnlinePresence(false)
                            }
                        }
                        ProcessLifecycleOwner.get().lifecycle.addObserver(observer)
                        onDispose {
                            ProcessLifecycleOwner.get().lifecycle.removeObserver(observer)
                        }
                    }

                    // ---------------- باك اب Google Drive ----------------
                    val context = LocalContext.current
                    val backupScope = rememberCoroutineScope()
                    var showBackupPrompt by remember { mutableStateOf(false) }

                    val driveSignInLauncher = rememberLauncherForActivityResult(
                        contract = ActivityResultContracts.StartActivityForResult()
                    ) { result ->
                        val account = try {
                            GoogleSignIn.getSignedInAccountFromIntent(result.data)
                                .getResult(ApiException::class.java)
                        } catch (e: ApiException) {
                            e.printStackTrace()
                            null
                        }
                        val uid = loggedInUid.value
                        if (account != null && uid != null) {
                            backupScope.launch {
                                try { ChatRepository().setBackupEnabled(uid, true) } catch (e: Exception) { e.printStackTrace() }
                                try {
                                    val n = DriveBackupManager.backupNow(context, uid)
                                    Toast.makeText(context, I18n.s(R.string.first_backup_done_messages, n), Toast.LENGTH_LONG).show()
                                } catch (e: Exception) {
                                    Toast.makeText(context, I18n.s(R.string.backup_but_first_copy_failed, friendlyError(e)), Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }

                    // بعد تسجيل الدخول: استرجاع تلقائي لو الكاش فاضي (تليفون جديد)،
                    // نسخ تلقائي مرة كل يوم، وفي أول استخدام نسأله يفعّل الباك اب (مع إمكانية التخطي)
                    LaunchedEffect(loggedInUid.value) {
                        val uid = loggedInUid.value ?: return@LaunchedEffect
                        if (DriveBackupManager.signedInAccount(context) != null) {
                            DriveBackupManager.restoreIfEmpty(context)?.let { n ->
                                Toast.makeText(context, I18n.s(R.string.restored_messages_backup, n), Toast.LENGTH_LONG).show()
                            }
                        }
                        val enabled = try { ChatRepository().isBackupEnabled(uid) } catch (e: Exception) { false }
                        DriveBackupManager.autoBackupIfDue(context, uid, enabled)
                        if (!DriveBackupManager.wasPromptShown(context) &&
                            DriveBackupManager.signedInAccount(context) == null
                        ) {
                            showBackupPrompt = true
                        }
                    }

                    if (showBackupPrompt) {
                        AlertDialog(
                            onDismissRequest = { /* لازم يختار: تفعيل أو تخطي صريح */ },
                            title = { Text(I18n.s(R.string.back_up_messages)) },
                            text = {
                                Text(
                                    I18n.s(R.string.we_keep_copy_messages_in_google_drive) +
                                        I18n.s(R.string.so_can_bring_them_back_if_phone_lost_app) +
                                        I18n.s(R.string.server_once_they_reach_other_side)
                                )
                            },
                            confirmButton = {
                                TextButton(onClick = {
                                    showBackupPrompt = false
                                    DriveBackupManager.markPromptShown(context)
                                    val client = GoogleSignIn.getClient(context, DriveBackupManager.signInOptions())
                                    driveSignInLauncher.launch(client.signInIntent)
                                }) { Text(I18n.s(R.string.turn_backup)) }
                            },
                            dismissButton = {
                                TextButton(onClick = {
                                    showBackupPrompt = false
                                    DriveBackupManager.markPromptShown(context)
                                }) { Text(I18n.s(R.string.skip)) }
                            }
                        )
                    }

                    // فحص التحديث أول ما التطبيق يفتح (من GitHub Releases عن طريق الـ Worker)
                    UpdatePrompt()
                    com.creatix.chatapp.sync.WebSyncPrompt()

                    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
                    AppNavigation(
                        authViewModel = authViewModel,
                        pendingChatUid = pendingChatUid.value,
                        onPendingChatUidConsumed = { pendingChatUid.value = null },
                        pendingGroupKey = pendingGroupKey.value,
                        onPendingGroupKeyConsumed = { pendingGroupKey.value = null },
                        pendingAi = pendingAi.value,
                        onPendingAiConsumed = { pendingAi.value = false }
                    )
                    // شاشة "الجديد" فوق التطبيق: أي دوسة أو سحبة بتقفلها وخلاص مابترجعش
                    if (showWhatsNew.value) {
                        com.creatix.chatapp.ui.screens.WhatsNewOverlay {
                            com.creatix.chatapp.util.WhatsNewStore.markShown(applicationContext)
                            showWhatsNew.value = false
                        }
                    }
                    }
                }
            }
        }
    }

    // لما التطبيق يكون شغال أصلًا (singleTask) والمستخدم يضغط على إشعار تاني،
    // مش بيتعمل onCreate جديد، لازم نمسك الـ intent الجديد من هنا
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        com.creatix.chatapp.ui.screens.ShareInbox.fromIntent(intent)
        pendingChatUid.value = intent.getStringExtra(MyFirebaseMessagingService.EXTRA_OPEN_CHAT_UID) ?: intent.data?.takeIf { it.scheme == "chatapp" }?.lastPathSegment
        pendingGroupKey.value = intent.getStringExtra(MyFirebaseMessagingService.EXTRA_OPEN_GROUP_KEY)
        if (intent.getStringExtra(MyFirebaseMessagingService.EXTRA_OPEN_AI) == "1") pendingAi.value = true
    }
}
