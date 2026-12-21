package com.creatix.chatapp.navigation

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.creatix.chatapp.data.ChatUser
import com.creatix.chatapp.data.ChatGroup
import com.creatix.chatapp.services.MyFirebaseMessagingService
import com.creatix.chatapp.ui.screens.*
import com.creatix.chatapp.viewmodel.AuthViewModel
import com.creatix.chatapp.viewmodel.ChatViewModel
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/**
 * مهم: المسارات بتحمل الـ id بتاع الشاشة (chat/{uid} إلخ) مش حالة في الذاكرة.
 * لو النظام قتل العملية والتطبيق رجع على شاشة محادثة، الـ NavController بيسترجع المسار
 * والشاشة بتجيب بياناتها من الكاش/السيرفر تاني — من غير المسار بالـ id كانت الشاشة بتفضل سودا.
 */
private object Routes {
    const val LOGIN = "login"
    const val REGISTER = "register"
    const val FIRST_RUN = "first_run"
    const val CHAT_LIST = "chat_list"
    const val CHAT = "chat/{uid}"
    const val GROUP_CHAT = "group_chat"
    const val CREATE_GROUP = "create_group"
    const val CUSTOM_GROUP_CHAT = "cgroup/{gid}"
    const val GROUP_INFO = "group_info/{gid}"
    const val GROUP_PHOTO = "group_photo/{gid}"
    const val PROFILE = "profile"
    const val PROFILE_PHOTO = "profile_photo/{uid}?own={own}"
    const val AI_CHAT = "ai_chat"
    const val NOTES = "notes"

    fun chat(uid: String) = "chat/$uid"
    fun customGroup(gid: String) = "cgroup/$gid"
    fun groupInfo(gid: String) = "group_info/$gid"
    fun groupPhoto(gid: String) = "group_photo/$gid"
    fun profilePhoto(uid: String, own: Boolean) = "profile_photo/$uid?own=$own"
}

/** شاشة انتظار بسيطة لحد ما بيانات الشاشة المسترجعة توصل (بدل الشاشة السودا). */
@Composable
private fun LoadingPane() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

/** بدل ما نرجع المستخدم لقائمة الشات لو بيانات الطرف التاني ماوصلتش: نحاول تاني */
@Composable
private fun RetryPane(onRetry: () -> Unit, onBack: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
            androidx.compose.material3.Text(I18n.s(R.string.cant_load_chat_right_now))
            androidx.compose.material3.Button(onClick = onRetry) { androidx.compose.material3.Text(I18n.s(R.string.try_again)) }
            androidx.compose.material3.TextButton(onClick = onBack) { androidx.compose.material3.Text(I18n.s(R.string.back)) }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun AppNavigation(
    authViewModel: AuthViewModel,
    pendingChatUid: String? = null,
    onPendingChatUidConsumed: () -> Unit = {},
    pendingGroupKey: String? = null,
    onPendingGroupKeyConsumed: () -> Unit = {},
    pendingAi: Boolean = false,
    onPendingAiConsumed: () -> Unit = {}
) {
    val navController: NavHostController = rememberNavController()
    val chatViewModel = remember { ChatViewModel() }
    val context = LocalContext.current

    val startDestination = if (authViewModel.isLoggedIn) Routes.CHAT_LIST else Routes.LOGIN

    // ---- الشاشة المقسومة: على التابلت/الشاشة العريضة بنعرض القايمة والمحادثة جنب بعض ----
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val screenWidthDp = config.screenWidthDp
    com.creatix.chatapp.util.LookPrefs.load(context)
    // الاتجاه المسموح من الإعدادات: العرض بس، أو العرض والطول. الافتراضي الاتنين (زي ما كان)
    val orientationAllowed = com.creatix.chatapp.util.LookPrefs.splitOrientation == 1 ||
        config.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val splitMode = screenWidthDp >= 600 && com.creatix.chatapp.util.LookPrefs.splitView && orientationAllowed
    var splitUser by remember { mutableStateOf<ChatUser?>(null) }
    var splitGroup by remember { mutableStateOf<ChatGroup?>(null) }
    var splitGlobalGroup by remember { mutableStateOf(false) }


    // الحماية بخطوتين إجبارية: أي حساب مسجل لسه ما فعّلهاش (أو داخل من جهاز جديد)
    // لازم يعدي بكود من رَسْل بريد قبل ما يشوف أي شاشة — حتى لو الجلسة لسه شغالة.
    var guardPassed by remember { mutableStateOf(!authViewModel.isLoggedIn) }
    if (!guardPassed) {
        LoadingPane()
        LoginCodeGate(
            onOk = { guardPassed = true },
            onSignedOut = {
                guardPassed = true
                navController.navigate(Routes.LOGIN) { popUpTo(0) { inclusive = true } }
            }
        )
        return
    }

    // قفل المحادثة لازم يتطبّق كمان لو الدخول جاي من إشعار أو لينك chatapp://
    var lockedTarget by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun openIfUnlocked(key: String, action: () -> Unit) {
        com.creatix.chatapp.util.ChatFlags.locked.load(context)
        if (key in com.creatix.chatapp.util.ChatFlags.locked.keys && com.creatix.chatapp.ui.AppLock.isEnabled(context)) {
            lockedTarget = action
        } else action()
    }
    lockedTarget?.let {
        com.creatix.chatapp.ui.ChatLockDialog(
            onDismiss = { lockedTarget = null },
            onUnlocked = { val a = lockedTarget; lockedTarget = null; a?.invoke() }
        )
    }

    // معاينة صورة البروفايل من قايمة الشات (شخص أو جروب) + بروفايل جهة الاتصال من زر «معلومات»
    var avatarUser by remember { mutableStateOf<ChatUser?>(null) }
    var avatarGroup by remember { mutableStateOf<ChatGroup?>(null) }
    // لو المستخدم طلب «معلومات» من المعاينة: بنفتح الشات وبعدها بروفايل جهة الاتصال الحقيقي
    var openProfileFor by remember { mutableStateOf<String?>(null) }
    // صفحة المعلومات: الضغط على الصورة بيفتحها بملء الشاشة على طول (من غير الكارت الصغير)
    var fullPhotoUser by remember { mutableStateOf<ChatUser?>(null) }
    var fullPhotoGroup by remember { mutableStateOf<ChatGroup?>(null) }
    fun startAvatarCall(u: ChatUser, video: Boolean) {
        if (u.uid.isBlank()) return
        context.startActivity(
            com.creatix.chatapp.call.CallActivity.outgoingIntent(
                context = context,
                peerUid = u.uid,
                peerName = u.displayName.ifBlank { u.username.ifBlank { u.email } },
                peerToken = u.fcmToken,
                video = video
            )
        )
    }
    // قايمة الشات / هيدر الشات: كارت صغير الأول، والضغط عليه بيفتح الصورة بملء الشاشة
    avatarUser?.let { u ->
        com.creatix.chatapp.ui.screens.AvatarPreviewOverlay(
            name = u.displayName.ifBlank { u.username.ifBlank { u.email } },
            photoUrl = u.photoUrl,
            isGroup = false,
            onDismiss = { avatarUser = null },
            onMessage = { val id = u.uid; avatarUser = null; navController.navigate(Routes.chat(id)) },
            onVoiceCall = { startAvatarCall(u, false) },
            onVideoCall = { startAvatarCall(u, true) },
            onInfo = { avatarUser = null; openProfileFor = u.uid; navController.navigate(Routes.chat(u.uid)) }
        )
    }
    avatarGroup?.let { g ->
        com.creatix.chatapp.ui.screens.AvatarPreviewOverlay(
            name = g.name,
            photoUrl = g.photoUrl,
            isGroup = true,
            blockScreenshots = false,
            onDismiss = { avatarGroup = null },
            onMessage = { val id = g.id; avatarGroup = null; navController.navigate(Routes.customGroup(id)) },
            onVoiceCall = { },
            onVideoCall = { },
            onInfo = { val id = g.id; avatarGroup = null; navController.navigate(Routes.groupInfo(id)) }
        )
    }
    fullPhotoUser?.let { u ->
        com.creatix.chatapp.ui.screens.AvatarPreviewOverlay(
            name = u.displayName.ifBlank { u.username.ifBlank { u.email } },
            photoUrl = u.photoUrl,
            isGroup = false,
            startExpanded = true,
            onDismiss = { fullPhotoUser = null }
        )
    }
    fullPhotoGroup?.let { g ->
        com.creatix.chatapp.ui.screens.AvatarPreviewOverlay(
            name = g.name,
            photoUrl = g.photoUrl,
            isGroup = true,
            blockScreenshots = false,
            startExpanded = true,
            onDismiss = { fullPhotoGroup = null }
        )
    }

    // لو جاي فاتح التطبيق من إشعار رسالة، نفتحله المحادثة بتاعة اللي بعتها على طول
    LaunchedEffect(pendingChatUid) {
        val uid = pendingChatUid
        if (uid.isNullOrBlank() || !authViewModel.isLoggedIn) return@LaunchedEffect

        val user = chatViewModel.users.value.find { it.uid == uid }
            ?: chatViewModel.fetchUserByUid(uid)

        if (user != null) {
            openIfUnlocked(com.creatix.chatapp.util.MuteStore.userKey(uid)) {
                navController.navigate(Routes.chat(uid)) {
                    popUpTo(Routes.CHAT_LIST)
                }
            }
        }
        MyFirebaseMessagingService.clearConversation(
            context,
            MyFirebaseMessagingService.keyForChat(authViewModel.currentUid.orEmpty(), uid)
        )
        onPendingChatUidConsumed()
    }

    // إشعار رد المساعد الذكي: بيفتح شاشة المساعد
    LaunchedEffect(pendingAi) {
        if (!pendingAi || !authViewModel.isLoggedIn) return@LaunchedEffect
        navController.navigate(Routes.AI_CHAT) { popUpTo(Routes.CHAT_LIST) }
        onPendingAiConsumed()
    }

    // إشعار جروب: بيفتح الجروب نفسه (العام أو جروب مخصص) مش التطبيق بس
    LaunchedEffect(pendingGroupKey) {
        val key = pendingGroupKey
        if (key.isNullOrBlank() || !authViewModel.isLoggedIn) return@LaunchedEffect
        if (key == "global_group") {
            openIfUnlocked(com.creatix.chatapp.util.MuteStore.groupKey(key)) {
                navController.navigate(Routes.GROUP_CHAT) { popUpTo(Routes.CHAT_LIST) }
            }
        } else if (key.startsWith("cg_")) {
            openIfUnlocked(com.creatix.chatapp.util.MuteStore.groupKey(key)) {
                navController.navigate(Routes.customGroup(key.removePrefix("cg_"))) { popUpTo(Routes.CHAT_LIST) }
            }
        }
        MyFirebaseMessagingService.clearConversation(context, MyFirebaseMessagingService.keyForGroup(key))
        onPendingGroupKeyConsumed()
    }

    if (authViewModel.isLoggedIn) authViewModel.currentUid?.let { ShareTargetPicker(chatViewModel, it) }

    SharedTransitionLayout {
        NavHost(navController = navController, startDestination = startDestination) {

            composable(Routes.LOGIN) {
                LoginScreen(
                    viewModel = authViewModel,
                    onLoginSuccess = {
                        navController.navigate(Routes.CHAT_LIST) {
                            popUpTo(Routes.LOGIN) { inclusive = true }
                        }
                    },
                    onGoToRegister = { navController.navigate(Routes.REGISTER) }
                )
            }

            composable(Routes.REGISTER) {
                RegisterScreen(
                    viewModel = authViewModel,
                    chatViewModel = chatViewModel,
                    onRegisterSuccess = {
                        // أول مرة بعد إنشاء الحساب: شاشة البروفايل (فيها "بعدين" اللي مش بتمنع أي حاجة)
                        navController.navigate(Routes.FIRST_RUN) {
                            popUpTo(Routes.LOGIN) { inclusive = true }
                        }
                    },
                    onGoToLogin = { navController.popBackStack() }
                )
            }

            composable(Routes.FIRST_RUN) {
                val uid = authViewModel.currentUid.orEmpty()
                FirstRunProfileScreen(
                    uid = uid,
                    chatViewModel = chatViewModel,
                    onDone = {
                        navController.navigate(Routes.CHAT_LIST) {
                            popUpTo(Routes.FIRST_RUN) { inclusive = true }
                        }
                    }
                )
            }

            composable(Routes.CHAT_LIST) {
                val listPane: @Composable () -> Unit = {
                    ChatListScreen(
                        authViewModel = authViewModel,
                        chatViewModel = chatViewModel,
                        onOpenChat = { user ->
                            if (splitMode) {
                                splitUser = user; splitGroup = null; splitGlobalGroup = false
                            } else {
                                navController.navigate(Routes.chat(user.uid))
                            }
                        },
                        onOpenGroupChat = {
                            if (splitMode) {
                                splitGlobalGroup = true; splitUser = null; splitGroup = null
                            } else {
                                navController.navigate(Routes.GROUP_CHAT)
                            }
                        },
                        onOpenCustomGroup = { group ->
                            if (splitMode) {
                                splitGroup = group; splitUser = null; splitGlobalGroup = false
                            } else {
                                navController.navigate(Routes.customGroup(group.id))
                            }
                        },
                        onOpenCreateGroup = { navController.navigate(Routes.CREATE_GROUP) },
                        onOpenProfile = { navController.navigate(Routes.PROFILE) },
                        onOpenAiChat = { navController.navigate(Routes.AI_CHAT) },
                        onOpenNotes = { navController.navigate(Routes.NOTES) },
                        onOpenProfilePhoto = { user -> avatarUser = user },
                        onOpenGroupAvatarPreview = { g -> avatarGroup = g },
                        sharedTransitionScope = this@SharedTransitionLayout,
                        animatedVisibilityScope = this@composable
                    )
                }
                if (!splitMode) {
                    listPane()
                } else {
                    com.creatix.chatapp.ui.components.SplitChatLayout(
                        listPane = listPane,
                        chatPane = {
                            val su = splitUser
                            val sg = splitGroup
                            when {
                                su != null -> ChatScreen(
                                    authViewModel = authViewModel,
                                    chatViewModel = chatViewModel,
                                    otherUser = su,
                                    onBack = { splitUser = null },
                                    onOpenProfilePhoto = {
                                        navController.navigate(Routes.profilePhoto(su.uid, false))
                                    },
                                    sharedTransitionScope = this@SharedTransitionLayout,
                                    animatedVisibilityScope = this@composable
                                )
                                sg != null -> CustomGroupChatScreen(
                                    authViewModel = authViewModel,
                                    chatViewModel = chatViewModel,
                                    group = sg,
                                    onBack = { splitGroup = null },
                                    sharedTransitionScope = this@SharedTransitionLayout,
                                    animatedVisibilityScope = this@composable
                                )
                                splitGlobalGroup -> GroupChatScreen(
                                    authViewModel = authViewModel,
                                    chatViewModel = chatViewModel,
                                    onBack = { splitGlobalGroup = false }
                                )
                                else -> com.creatix.chatapp.ui.components.SplitChatEmptyPane()
                            }
                        }
                    )
                }
            }

            composable(Routes.PROFILE) {
                ProfileScreen(
                    authViewModel = authViewModel,
                    chatViewModel = chatViewModel,
                    onBack = { navController.popBackStack() },
                    onLoggedOut = {
                        navController.navigate(Routes.LOGIN) {
                            popUpTo(Routes.CHAT_LIST) { inclusive = true }
                        }
                    },
                    onOpenMyPhoto = {
                        authViewModel.currentUid?.let { navController.navigate(Routes.profilePhoto(it, true)) }
                    },
                    sharedTransitionScope = this@SharedTransitionLayout,
                    animatedVisibilityScope = this@composable
                )
            }

            composable(Routes.CHAT) { entry ->
                val uid = entry.arguments?.getString("uid").orEmpty()
                var user by remember(uid) { mutableStateOf<ChatUser?>(null) }
                var failed by remember(uid) { mutableStateOf(false) }
                var attempt by remember(uid) { mutableStateOf(0) }
                LaunchedEffect(uid, attempt) {
                    failed = false
                    user = chatViewModel.users.value.find { it.uid == uid }
                        ?: chatViewModel.fetchUserByUid(uid)
                    if (user == null) failed = true
                }
                val u = user
                when {
                    u != null -> ChatScreen(
                        authViewModel = authViewModel,
                        chatViewModel = chatViewModel,
                        otherUser = u,
                        onBack = { navController.popBackStack() },
                        openProfileOnStart = openProfileFor == u.uid,
                        onProfileRequestConsumed = { openProfileFor = null },
                        onOpenProfilePhoto = {
                            navController.navigate(Routes.profilePhoto(u.uid, false))
                        },
                        sharedTransitionScope = this@SharedTransitionLayout,
                        animatedVisibilityScope = this@composable
                    )
                    failed -> RetryPane(
                        onRetry = { attempt++ },
                        onBack = { navController.popBackStack() }
                    )
                    else -> LoadingPane()
                }
            }

            composable(Routes.NOTES) {
                NotesChatScreen(authViewModel = authViewModel, onBack = { navController.popBackStack() })
            }

            composable(Routes.AI_CHAT) {
                AiChatScreen(
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.GROUP_CHAT) {
                GroupChatScreen(
                    authViewModel = authViewModel,
                    chatViewModel = chatViewModel,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.CREATE_GROUP) {
                CreateGroupScreen(
                    authViewModel = authViewModel,
                    chatViewModel = chatViewModel,
                    onBack = { navController.popBackStack() },
                    onGroupCreated = {
                        // بمجرد ما الجروب يتعمل، نرجع لقائمة المحادثات وهيظهر فيها تلقائيًا
                        navController.popBackStack()
                    }
                )
            }

            composable(Routes.CUSTOM_GROUP_CHAT) { entry ->
                val gid = entry.arguments?.getString("gid").orEmpty()
                val myGroups by chatViewModel.myCustomGroups.collectAsState()
                var fetched by remember(gid) { mutableStateOf<ChatGroup?>(null) }
                var failed by remember(gid) { mutableStateOf(false) }
                LaunchedEffect(gid) {
                    authViewModel.currentUid?.let { chatViewModel.observeMyCustomGroups(it) }
                    if (chatViewModel.myCustomGroups.value.none { it.id == gid }) {
                        fetched = chatViewModel.fetchCustomGroupById(gid)
                        if (fetched == null && chatViewModel.myCustomGroups.value.none { it.id == gid }) failed = true
                    }
                }
                val group = myGroups.find { it.id == gid } ?: fetched
                when {
                    group != null -> CustomGroupChatScreen(
                        authViewModel = authViewModel,
                        chatViewModel = chatViewModel,
                        group = group,
                        onBack = { navController.popBackStack() },
                        onOpenGroupInfo = {
                            navController.navigate(Routes.groupInfo(group.id))
                        },
                        onOpenGroupPhoto = { avatarGroup = group },
                        sharedTransitionScope = this@SharedTransitionLayout,
                        animatedVisibilityScope = this@composable
                    )
                    failed -> LaunchedEffect(Unit) { navController.popBackStack() }
                    else -> LoadingPane()
                }
            }

            composable(Routes.GROUP_INFO) { entry ->
                val gid = entry.arguments?.getString("gid").orEmpty()
                val myGroups by chatViewModel.myCustomGroups.collectAsState()
                var fetched by remember(gid) { mutableStateOf<ChatGroup?>(null) }
                var failed by remember(gid) { mutableStateOf(false) }
                LaunchedEffect(gid) {
                    authViewModel.currentUid?.let { chatViewModel.observeMyCustomGroups(it) }
                    if (chatViewModel.myCustomGroups.value.none { it.id == gid }) {
                        fetched = chatViewModel.fetchCustomGroupById(gid)
                        if (fetched == null && chatViewModel.myCustomGroups.value.none { it.id == gid }) failed = true
                    }
                }
                val group = myGroups.find { it.id == gid } ?: fetched
                when {
                    group != null -> GroupInfoScreen(
                        authViewModel = authViewModel,
                        chatViewModel = chatViewModel,
                        group = group,
                        onBack = { navController.popBackStack() },
                        onOpenGroupPhoto = { fullPhotoGroup = group },
                        onGroupDeleted = {
                            navController.navigate(Routes.CHAT_LIST) {
                                popUpTo(Routes.CHAT_LIST) { inclusive = true }
                            }
                        },
                        sharedTransitionScope = this@SharedTransitionLayout,
                        animatedVisibilityScope = this@composable
                    )
                    failed -> LaunchedEffect(Unit) { navController.popBackStack() }
                    else -> LoadingPane()
                }
            }

            composable(Routes.GROUP_PHOTO) { entry ->
                val gid = entry.arguments?.getString("gid").orEmpty()
                var group by remember(gid) { mutableStateOf<ChatGroup?>(null) }
                var failed by remember(gid) { mutableStateOf(false) }
                LaunchedEffect(gid) {
                    group = chatViewModel.myCustomGroups.value.find { it.id == gid }
                        ?: chatViewModel.fetchCustomGroupById(gid)
                    if (group == null) failed = true
                }
                val g = group
                when {
                    g != null -> ProfilePhotoScreen(
                        photoUrl = g.photoUrl,
                        displayName = g.name,
                        sharedKey = "group-photo-${g.id}",
                        sharedTransitionScope = this@SharedTransitionLayout,
                        animatedVisibilityScope = this@composable,
                        onBack = { navController.popBackStack() }
                    )
                    failed -> LaunchedEffect(Unit) { navController.popBackStack() }
                    else -> LoadingPane()
                }
            }

            composable(
                route = Routes.PROFILE_PHOTO,
                arguments = listOf(navArgument("own") { type = NavType.BoolType; defaultValue = false })
            ) { entry ->
                val uid = entry.arguments?.getString("uid").orEmpty()
                val own = entry.arguments?.getBoolean("own") == true
                val myProfileLive by chatViewModel.myProfile.collectAsState()
                var fetched by remember(uid) { mutableStateOf<ChatUser?>(null) }
                var failed by remember(uid) { mutableStateOf(false) }
                LaunchedEffect(uid, own) {
                    if (own) {
                        chatViewModel.loadMyProfile(uid)
                    } else {
                        fetched = chatViewModel.users.value.find { it.uid == uid }
                            ?: chatViewModel.fetchUserByUid(uid)
                        if (fetched == null) failed = true
                    }
                }
                val user = if (own) myProfileLive else fetched
                when {
                    user != null -> ProfilePhotoScreen(
                        photoUrl = user.photoUrl,
                        displayName = user.displayName.ifBlank { user.email },
                        sharedKey = "profile-${user.uid}",
                        sharedTransitionScope = this@SharedTransitionLayout,
                        animatedVisibilityScope = this@composable,
                        onBack = { navController.popBackStack() },
                        isOwnProfile = own,
                        currentBio = user.bio,
                        myUid = authViewModel.currentUid,
                        chatViewModel = chatViewModel
                    )
                    failed -> LaunchedEffect(Unit) { navController.popBackStack() }
                    else -> LoadingPane()
                }
            }
        }
    }
}
