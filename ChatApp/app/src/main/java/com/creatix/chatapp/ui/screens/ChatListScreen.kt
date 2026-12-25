package com.creatix.chatapp.ui.screens

import com.creatix.chatapp.ui.components.TipIconButton
import com.creatix.chatapp.R
import androidx.compose.ui.res.painterResource
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.creatix.chatapp.data.ChatGroup
import com.creatix.chatapp.data.ChatUser
import com.creatix.chatapp.ui.theme.ChatAppBrandGradient
import com.creatix.chatapp.ui.theme.OnlineGreen
import com.creatix.chatapp.viewmodel.AuthViewModel
import com.creatix.chatapp.viewmodel.ChatViewModel
import com.creatix.chatapp.ui.theme.AccentGreen
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.sp
import com.creatix.chatapp.i18n.I18n

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
fun ChatListScreen(
    authViewModel: AuthViewModel,
    chatViewModel: ChatViewModel,
    onOpenChat: (ChatUser) -> Unit,
    onOpenGroupChat: () -> Unit,
    onOpenCustomGroup: (ChatGroup) -> Unit,
    onOpenCreateGroup: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenProfilePhoto: (ChatUser) -> Unit,
    onOpenGroupAvatarPreview: (ChatGroup) -> Unit = {},
    onOpenAiChat: () -> Unit,
    onOpenNotes: () -> Unit = {},
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope
) {
    val socialVm: com.creatix.chatapp.viewmodel.SocialViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    val hasUsername by socialVm.hasUsername.collectAsState()
    val requests by socialVm.requests.collectAsState()
    val socialMsg by socialVm.message.collectAsState()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val myUid = authViewModel.currentUid.orEmpty()
    val lastRowsFlow = remember {
        com.creatix.chatapp.data.local.ChatDatabase.dao()?.observeLastPerChat()
            ?: kotlinx.coroutines.flow.flowOf(emptyList())
    }
    val lastRows by lastRowsFlow.collectAsState(initial = emptyList())
    val lastByChat = remember(lastRows) { lastRows.associateBy { it.chatKey } }
    // المساعد الذكي: تاريخ محادثاته على التليفون — بنعرض آخر محادثة كصف في القايمة
    remember(myUid) { com.creatix.chatapp.data.local.AiDatabase.init(ctx) }
    val aiDao = remember(myUid) { com.creatix.chatapp.data.local.AiDatabase.dao() }
    val aiConversationsFlow: kotlinx.coroutines.flow.Flow<List<com.creatix.chatapp.data.local.AiConversationEntity>> =
        remember(aiDao, myUid) {
            aiDao?.observeConversations(myUid) ?: kotlinx.coroutines.flow.flowOf(emptyList())
        }
    val aiConversations by aiConversationsFlow.collectAsState(initial = emptyList())
    // وقت ومعاينة آخر رسالة من السيرفر: كل مستند شات فيه lastMessage و lastTimestamp بيتحدثوا مع كل رسالة.
    // كده القايمة بتعرض الوقت لكل المحادثات، مش بس اللي اتفتحت على الجهاز.
    val serverLastState = remember {
        androidx.compose.runtime.mutableStateOf<Map<String, Pair<String, Long>>>(emptyMap())
    }
    androidx.compose.runtime.DisposableEffect(myUid) {
        if (myUid.isBlank()) return@DisposableEffect onDispose { }
        val reg = com.google.firebase.firestore.FirebaseFirestore.getInstance()
            .collection("chats")
            .whereArrayContains("participants", myUid)
            .addSnapshotListener { snap, _ ->
                if (snap != null) {
                    serverLastState.value = snap.documents.associate { d ->
                        d.id to ((d.getString("lastMessage").orEmpty()) to (d.getLong("lastTimestamp") ?: 0L))
                    }
                }
            }
        onDispose { reg.remove() }
    }
    val serverLast = serverLastState.value
    fun lastFor(user: ChatUser): com.creatix.chatapp.data.local.LastMessageRow? {
        val chatKey = "chat:" + com.creatix.chatapp.data.chatIdFor(myUid, user.uid)
        val cached = lastByChat[chatKey]
        val srv = serverLast[com.creatix.chatapp.data.chatIdFor(myUid, user.uid)]
        return when {
            srv != null && srv.second > (cached?.timestamp ?: 0L) ->
                com.creatix.chatapp.data.local.LastMessageRow(chatKey, srv.first, srv.second, "", "")
            else -> cached
        }
    }
    var showUsernameDialog by remember { mutableStateOf(false) }
    var showAddFriend by remember { mutableStateOf(false) }
    var showCallsSheet by remember { mutableStateOf(false) }
    var blockTarget by remember { mutableStateOf<ChatUser?>(null) }
    var groupMuteTarget by remember { mutableStateOf<ChatGroup?>(null) }
    val appCtx = androidx.compose.ui.platform.LocalContext.current
    val mutedKeys = com.creatix.chatapp.util.MuteStore.muted
    var reportTarget by remember { mutableStateOf<ChatUser?>(null) }
    var showArchived by remember { mutableStateOf(false) }
    var leaveTarget by remember { mutableStateOf<ChatGroup?>(null) }
    LaunchedEffect(Unit) {
        com.creatix.chatapp.util.ChatFlags.pinned.load(appCtx)
        com.creatix.chatapp.util.ChatFlags.archived.load(appCtx)
    }
    var filter by remember { mutableStateOf("all") }
    var showJoin by remember { mutableStateOf(false) }
    var showStatus by remember { mutableStateOf(false) }
    // الفلاتر (غير المقروء / المفضلة / الجروبات / القوايم + انضم بكود + الحالات) بقت في شيت صغير
    var showFilterSheet by remember { mutableStateOf(false) }
    var showNewChatSheet by remember { mutableStateOf(false) }
    val searchFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    var gateKey by remember { mutableStateOf<String?>(null) }
    var gateOpen by remember { mutableStateOf<(() -> Unit)?>(null) }
    val gateCtx = androidx.compose.ui.platform.LocalContext.current
    com.creatix.chatapp.util.ChatFlags.locked.load(gateCtx)
    fun gate(key: String, open: () -> Unit) {
        if (key in com.creatix.chatapp.util.ChatFlags.locked.keys && com.creatix.chatapp.ui.AppLock.isEnabled(gateCtx)) {
            gateKey = key; gateOpen = open
        } else open()
    }
    fun toggleChatLock(key: String) {
        if (!com.creatix.chatapp.ui.AppLock.isEnabled(gateCtx)) {
            android.widget.Toast.makeText(gateCtx, I18n.s(R.string.turn_app_lock_first_profile), android.widget.Toast.LENGTH_LONG).show()
        } else com.creatix.chatapp.util.ChatFlags.locked.set(gateCtx, key, key !in com.creatix.chatapp.util.ChatFlags.locked.keys)
    }
    if (gateKey != null) com.creatix.chatapp.ui.ChatLockDialog(
        onDismiss = { gateKey = null },
        onUnlocked = { val o = gateOpen; gateKey = null; gateOpen = null; o?.invoke() }
    )
    var listPickTarget by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        com.creatix.chatapp.util.ChatFlags.favorites.load(appCtx)
        com.creatix.chatapp.util.ChatFlags.unreadMarks.load(appCtx)
        com.creatix.chatapp.util.ChatFlags.lists.load(appCtx)
    }
    val favKeys = com.creatix.chatapp.util.ChatFlags.favorites.keys
    val markKeys = com.creatix.chatapp.util.ChatFlags.unreadMarks.keys
    val listKeys = com.creatix.chatapp.util.ChatFlags.lists.keys
    val pinnedKeys = com.creatix.chatapp.util.ChatFlags.pinned.keys
    val archivedKeys = com.creatix.chatapp.util.ChatFlags.archived.keys
    val myUidNow = authViewModel.currentUid
    val joinName by chatViewModel.myDisplayName.collectAsState()
    if (showNewChatSheet) {
        androidx.compose.material3.ModalBottomSheet(onDismissRequest = { showNewChatSheet = false }) {
            Column(Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
                Text(I18n.s(R.string.new_chat), fontWeight = FontWeight.Bold, fontSize = 17.sp,
                    modifier = Modifier.padding(start = 20.dp, top = 4.dp, bottom = 8.dp))
                SheetMenuItem(R.drawable.ic_app_sparkle, I18n.s(R.string.assistant)) { showNewChatSheet = false; onOpenAiChat() }
                SheetMenuItem(R.drawable.ic_app_user, I18n.s(R.string.global_group_2)) { showNewChatSheet = false; onOpenGroupChat() }
                SheetMenuItem(R.drawable.ic_app_plus, I18n.s(R.string.new_group)) { showNewChatSheet = false; onOpenCreateGroup() }
                SheetMenuItem(R.drawable.ic_app_chat, I18n.s(R.string.add_friend)) { showNewChatSheet = false; showAddFriend = true }
            }
        }
    }

    if (showFilterSheet) {
        androidx.compose.material3.ModalBottomSheet(onDismissRequest = { showFilterSheet = false }) {
            Column(Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
                Text(I18n.s(R.string.more), fontWeight = FontWeight.Bold, fontSize = 17.sp,
                    modifier = Modifier.padding(start = 20.dp, top = 4.dp, bottom = 8.dp))
                SheetMenuItem(R.drawable.ic_app_phone, I18n.s(R.string.calls)) { showFilterSheet = false; showCallsSheet = true }
                SheetMenuItem(R.drawable.ic_app_chat, I18n.s(R.string.add_friend)) { showFilterSheet = false; showAddFriend = true }
                SheetMenuItem(R.drawable.ic_app_camera, I18n.s(R.string.statuses)) { showFilterSheet = false; showStatus = true }
                SheetMenuItem(R.drawable.ic_app_grid, I18n.s(R.string.join_code)) { showFilterSheet = false; showJoin = true }
                SheetMenuItem(R.drawable.ic_app_user, I18n.s(R.string.profile)) { showFilterSheet = false; onOpenProfile() }
                HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
                val filterOptions = listOf("all" to I18n.s(R.string.all), "unread" to I18n.s(R.string.unread), "fav" to I18n.s(R.string.favorites), "groups" to I18n.s(R.string.groups)) +
                    com.creatix.chatapp.util.ChatFlags.listNames().map { "list:$it" to it }
                filterOptions.forEach { (k, label) ->
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .clickable { filter = k; showFilterSheet = false }
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            painter = painterResource(if (filter == k) R.drawable.ic_app_check else R.drawable.ic_app_sliders),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(label, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
    }

    if (showJoin) JoinByCodeDialog(myUidNow ?: "", joinName) { showJoin = false }
    if (showStatus && myUidNow != null) StatusDialog(myUidNow, joinName) { showStatus = false }
    LaunchedEffect(myUidNow) { myUidNow?.let { socialVm.start(it) } }
    LaunchedEffect(socialMsg) {
        socialMsg?.let { android.widget.Toast.makeText(ctx, it, android.widget.Toast.LENGTH_SHORT).show(); socialVm.clearMessage() }
    }
    val users by chatViewModel.filteredUsers.collectAsState()
    val searchQuery by chatViewModel.searchQuery.collectAsState()
    val presenceMap by chatViewModel.presenceMap.collectAsState()
    val unreadCounts by chatViewModel.unreadCounts.collectAsState()
    val typingUsers by chatViewModel.typingUsers.collectAsState()
    val groupUnreadCount by chatViewModel.groupUnreadCount.collectAsState()
    val myCustomGroups by chatViewModel.myCustomGroups.collectAsState()
    val customGroupUnreadCounts by chatViewModel.customGroupUnreadCounts.collectAsState()

    LaunchedEffect(Unit) {
        authViewModel.currentUid?.let { chatViewModel.loadUsers(it) }
        chatViewModel.observePresence()
        authViewModel.currentUid?.let {
            chatViewModel.observeGroupUnreadCount(it)
            chatViewModel.observeMyCustomGroups(it)
        }
    }

    // لما قائمة اليوزرز توصل (أو تتحدث)، ابدأ راقب لكل واحد فيهم: رسايله الغير مقروءة، وهل بيكتب دلوقتي
    LaunchedEffect(users) {
        val myUid = authViewModel.currentUid ?: return@LaunchedEffect
        if (users.isNotEmpty()) chatViewModel.observeChatListExtras(myUid, users)
    }

    // لما قائمة جروباتي المخصصة توصل (أو تتحدث)، ابدأ راقب عدد الرسائل الغير مقروءة لكل واحد فيها
    LaunchedEffect(myCustomGroups) {
        val myUid = authViewModel.currentUid ?: return@LaunchedEffect
        if (myCustomGroups.isNotEmpty()) chatViewModel.observeCustomGroupListExtras(myUid, myCustomGroups)
    }

    if (showUsernameDialog) {
        CreateUsernameDialog(
            onDismiss = { showUsernameDialog = false },
            onConfirm = { name -> showUsernameDialog = false; myUidNow?.let { socialVm.claim(it, name) } }
        )
    }
    if (showAddFriend) AddFriendDialog(vm = socialVm, onDismiss = { showAddFriend = false })
    if (showCallsSheet) {
        CallsSheet(friends = chatViewModel.users.collectAsState().value, onClose = { showCallsSheet = false })
    }
    blockTarget?.let { t ->
        val key = com.creatix.chatapp.util.MuteStore.userKey(t.uid)
        val isMuted = key in mutedKeys
        val isPinned = key in pinnedKeys
        val isArchived = key in archivedKeys
        AlertDialog(
            onDismissRequest = { blockTarget = null },
            title = { Text(t.displayName) },
            text = {
                Column {
                    TextButton(onClick = { toggleChatLock(key); blockTarget = null }) {
                        Text(if (key in com.creatix.chatapp.util.ChatFlags.locked.keys) I18n.s(R.string.unlock_chat) else I18n.s(R.string.lock_chat))
                    }
                    TextButton(onClick = { com.creatix.chatapp.util.ChatFlags.pinned.set(appCtx, key, !isPinned); blockTarget = null }) {
                        Text(if (isPinned) I18n.s(R.string.unpin) else I18n.s(R.string.pin_top))
                    }
                    TextButton(onClick = { com.creatix.chatapp.util.ChatFlags.favorites.set(appCtx, key, key !in favKeys); blockTarget = null }) {
                        Text(if (key in favKeys) I18n.s(R.string.remove_favorites) else I18n.s(R.string.add_favorites))
                    }
                    TextButton(onClick = { com.creatix.chatapp.util.ChatFlags.unreadMarks.set(appCtx, key, key !in markKeys); blockTarget = null }) {
                        Text(if (key in markKeys) I18n.s(R.string.mark_read) else I18n.s(R.string.mark_unread))
                    }
                    TextButton(onClick = { listPickTarget = key; blockTarget = null }) { Text(I18n.s(R.string.add_list)) }
                    TextButton(onClick = { com.creatix.chatapp.util.ChatFlags.archived.set(appCtx, key, !isArchived); blockTarget = null }) {
                        Text(if (isArchived) I18n.s(R.string.back_archive) else I18n.s(R.string.archive_chat))
                    }
                    TextButton(onClick = { com.creatix.chatapp.util.MuteStore.setMuted(appCtx, key, !isMuted); blockTarget = null }) {
                        Text(if (isMuted) I18n.s(R.string.unmute) else I18n.s(R.string.mute_notifications))
                    }
                    TextButton(onClick = {
                        val cur = com.creatix.chatapp.util.ChatSoundStore.get(appCtx, key)
                        com.creatix.chatapp.util.ChatSoundStore.set(appCtx, key, (cur + 1) % 4)
                        blockTarget = null
                    }) {
                        Text(I18n.s(R.string.notification_sound_tap_change, com.creatix.chatapp.util.ChatSoundStore.label(com.creatix.chatapp.util.ChatSoundStore.get(appCtx, key))))
                    }
                    TextButton(onClick = { reportTarget = t; blockTarget = null }) {
                        Text(I18n.s(R.string.report_user), color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { myUidNow?.let { socialVm.block(it, t.uid, t.displayName) }; blockTarget = null }) {
                        Text(I18n.s(R.string.block_removed_friends), color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { blockTarget = null }) { Text(I18n.s(R.string.close)) } }
        )
    }
    reportTarget?.let { t ->
        val reasons = listOf(I18n.s(R.string.spam), I18n.s(R.string.abuse_threats), I18n.s(R.string.impersonation), I18n.s(R.string.inappropriate_content), I18n.s(R.string.another_reason))
        AlertDialog(
            onDismissRequest = { reportTarget = null },
            title = { Text(I18n.s(R.string.report, t.displayName)) },
            text = {
                Column {
                    Text(I18n.s(R.string.pick_reason_reports_go_admin_only_person))
                    reasons.forEach { r ->
                        TextButton(onClick = { myUidNow?.let { socialVm.report(it, t.uid, r) }; reportTarget = null }) { Text(r) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { reportTarget = null }) { Text(I18n.s(R.string.cancel)) } }
        )
    }
    groupMuteTarget?.let { g ->
        val key = com.creatix.chatapp.util.MuteStore.groupKey("cg_${g.id}")
        val isMuted = key in mutedKeys
        val isPinned = key in pinnedKeys
        val isArchived = key in archivedKeys
        AlertDialog(
            onDismissRequest = { groupMuteTarget = null },
            title = { Text(g.name) },
            text = {
                Column {
                    TextButton(onClick = { toggleChatLock(key); groupMuteTarget = null }) {
                        Text(if (key in com.creatix.chatapp.util.ChatFlags.locked.keys) I18n.s(R.string.unlock_chat) else I18n.s(R.string.lock_chat))
                    }
                    TextButton(onClick = { com.creatix.chatapp.util.ChatFlags.pinned.set(appCtx, key, !isPinned); groupMuteTarget = null }) {
                        Text(if (isPinned) I18n.s(R.string.unpin) else I18n.s(R.string.pin_top))
                    }
                    TextButton(onClick = { com.creatix.chatapp.util.ChatFlags.favorites.set(appCtx, key, key !in favKeys); groupMuteTarget = null }) {
                        Text(if (key in favKeys) I18n.s(R.string.remove_favorites) else I18n.s(R.string.add_favorites))
                    }
                    TextButton(onClick = { com.creatix.chatapp.util.ChatFlags.unreadMarks.set(appCtx, key, key !in markKeys); groupMuteTarget = null }) {
                        Text(if (key in markKeys) I18n.s(R.string.mark_read) else I18n.s(R.string.mark_unread))
                    }
                    TextButton(onClick = { listPickTarget = key; groupMuteTarget = null }) { Text(I18n.s(R.string.add_list)) }
                    TextButton(onClick = { com.creatix.chatapp.util.ChatFlags.archived.set(appCtx, key, !isArchived); groupMuteTarget = null }) {
                        Text(if (isArchived) I18n.s(R.string.back_archive) else I18n.s(R.string.archive_group))
                    }
                    TextButton(onClick = { com.creatix.chatapp.util.MuteStore.setMuted(appCtx, key, !isMuted); groupMuteTarget = null }) {
                        Text(if (isMuted) I18n.s(R.string.unmute) else I18n.s(R.string.mute_notifications))
                    }
                    if (!g.isOwner(myUidNow ?: "")) {
                        TextButton(onClick = { leaveTarget = g; groupMuteTarget = null }) {
                            Text(I18n.s(R.string.leave_group), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { groupMuteTarget = null }) { Text(I18n.s(R.string.close)) } }
        )
    }
    leaveTarget?.let { g ->
        AlertDialog(
            onDismissRequest = { leaveTarget = null },
            title = { Text(I18n.s(R.string.leave, g.name)) },
            text = { Text(I18n.s(R.string.wont_see_groups_messages_again_unless)) },
            confirmButton = {
                TextButton(onClick = { myUidNow?.let { chatViewModel.leaveGroup(g.id, it) }; leaveTarget = null }) {
                    Text(I18n.s(R.string.leave_2), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { leaveTarget = null }) { Text(I18n.s(R.string.cancel)) } }
        )
    }

    listPickTarget?.let { tk ->
        var newName by remember { mutableStateOf("") }
        val names = com.creatix.chatapp.util.ChatFlags.listNames()
        AlertDialog(
            onDismissRequest = { listPickTarget = null },
            title = { Text(I18n.s(R.string.lists)) },
            text = {
                Column {
                    names.forEach { n ->
                        val inIt = "$n\u0001$tk" in listKeys
                        TextButton(onClick = { com.creatix.chatapp.util.ChatFlags.lists.set(appCtx, "$n\u0001$tk", !inIt); listPickTarget = null }) {
                            Text((if (inIt) " " else "") + n)
                        }
                    }
                    OutlinedTextField(value = newName, onValueChange = { newName = it.take(20) }, label = { Text(I18n.s(R.string.new_list)) }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(enabled = newName.isNotBlank(), onClick = {
                    com.creatix.chatapp.util.ChatFlags.lists.set(appCtx, "${newName.trim()}\u0001$tk", true); listPickTarget = null
                }) { Text(I18n.s(R.string.create_add)) }
            },
            dismissButton = { TextButton(onClick = { listPickTarget = null }) { Text(I18n.s(R.string.close)) } }
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            androidx.compose.material3.Surface(
                color = MaterialTheme.colorScheme.background,
                tonalElevation = 0.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(if (com.creatix.chatapp.ui.theme.UiSkin.SIGNAL_UI) 56.dp else 46.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.onSurface)
                            .clickable { showNewChatSheet = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_app_plus),
                            contentDescription = I18n.s(R.string.new_chat),
                            tint = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .clip(RoundedCornerShape(23.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { showNewChatSheet = true },
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            I18n.s(R.string.type_message),
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 16.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    TipIconButton(R.drawable.ic_app_camera, I18n.s(R.string.statuses), { showStatus = true }, tint = MaterialTheme.colorScheme.onSurface)
                }
            }
        },
        topBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                TopAppBar(
                    title = {
                        Text(
                            I18n.s(R.string.chats),
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Bold,
                            fontSize = 26.sp
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                    actions = {
                        TipIconButton(R.drawable.ic_app_search, I18n.s(R.string.search), { searchFocus.requestFocus() }, tint = MaterialTheme.colorScheme.onSurface)
                        TipIconButton(R.drawable.ic_app_plus, I18n.s(R.string.new_chat), onOpenCreateGroup, tint = MaterialTheme.colorScheme.onSurface)
                        TipIconButton(R.drawable.ic_app_more, I18n.s(R.string.more), { showFilterSheet = true }, tint = MaterialTheme.colorScheme.onSurface)
                    }
                )
            }
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding)) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { chatViewModel.onSearchQueryChange(it) },
                placeholder = { Text(I18n.s(R.string.search_any_chat), fontSize = 14.sp) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_app_search), contentDescription = null, modifier = Modifier.size(19.dp)) },
                trailingIcon = {
                    if (searchQuery.isNotBlank()) {
                        TipIconButton(R.drawable.ic_app_close, I18n.s(R.string.clear_search), { chatViewModel.onSearchQueryChange("") })
                    }
                },
                singleLine = true,
                textStyle = LocalTextStyle.current.copy(fontSize = 14.sp),
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    unfocusedBorderColor = Color.Transparent,
                    focusedBorderColor = Color.Transparent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .focusRequester(searchFocus)
            )

            LazyColumn(modifier = Modifier.weight(1f)) {
                if (hasUsername == false) {
                    item { UsernameBanner(onClick = { showUsernameDialog = true }) }
                }
                if (requests.isNotEmpty() && searchQuery.isBlank()) {
                    item { SectionLabel(I18n.s(R.string.friend_requests, requests.size)) }
                    items(requests, key = { "req_${it.id}" }) { req ->
                        RequestRow(
                            req = req,
                            onAccept = { myUidNow?.let { socialVm.accept(it, req) } },
                            onDecline = { socialVm.decline(req) }
                        )
                    }
                }
                fun passes(key: String, unread: Int, isGroup: Boolean): Boolean = when {
                    filter == "all" -> true
                    filter == "unread" -> unread > 0 || key in markKeys
                    filter == "fav" -> key in favKeys
                    filter == "groups" -> isGroup
                    filter.startsWith("list:") -> "${filter.removePrefix("list:")}\u0001$key" in listKeys
                    else -> true
                }
                // الترتيب: المثبت الأول، وبعدين الأحدث رسالة فوق، ولو الوقت متساوي بنفس المفتاح
                // عشان الترتيب يبقى ثابت وما يتنططش بين رسمة ورسمة
                fun groupLastTs(g: ChatGroup): Long {
                    val cached = lastByChat["cg_${g.id}"]?.timestamp ?: 0L
                    return maxOf(g.lastTimestamp, cached)
                }
                // أحدث وقت في كل مجتمع: بيه بنرتب الأقسام نفسها
                val communityActivity = HashMap<String, Long>()
                myCustomGroups.forEach { g ->
                    val ts = groupLastTs(g)
                    if ((communityActivity[g.community] ?: 0L) < ts) communityActivity[g.community] = ts
                }
                val groupsShown = myCustomGroups
                    .filter { passes(com.creatix.chatapp.util.MuteStore.groupKey("cg_${it.id}"), customGroupUnreadCounts[it.id] ?: 0, true) }
                    .filter { (com.creatix.chatapp.util.MuteStore.groupKey("cg_${it.id}") in archivedKeys) == showArchived }
                    .sortedWith(
                        com.creatix.chatapp.util.ChatListOrder.sectionedComparator<ChatGroup>(
                            keyOf = { "cg_${it.id}" },
                            sectionOf = { it.community },
                            sectionActivity = { communityActivity[it.community] ?: 0L },
                            isPinned = { com.creatix.chatapp.util.MuteStore.groupKey("cg_${it.id}") in pinnedKeys },
                            lastActivity = { groupLastTs(it) }
                        )
                    )
                val usersShown = users
                    .filter { filter != "groups" && passes(com.creatix.chatapp.util.MuteStore.userKey(it.uid), unreadCounts[it.uid] ?: 0, false) }
                    .filter { (com.creatix.chatapp.util.MuteStore.userKey(it.uid) in archivedKeys) == showArchived || searchQuery.isNotBlank() }
                    .sortedWith(
                        com.creatix.chatapp.util.ChatListOrder.comparator<ChatUser>(
                            keyOf = { "chat:${it.uid}" },
                            isPinned = { com.creatix.chatapp.util.MuteStore.userKey(it.uid) in pinnedKeys },
                            lastActivity = { lastFor(it)?.timestamp ?: 0L }
                        )
                    )
                val archivedCount = users.count { com.creatix.chatapp.util.MuteStore.userKey(it.uid) in archivedKeys } +
                    myCustomGroups.count { com.creatix.chatapp.util.MuteStore.groupKey("cg_${it.id}") in archivedKeys }
                if (archivedCount > 0 && searchQuery.isBlank()) {
                    item {
                        TextButton(onClick = { showArchived = !showArchived }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (showArchived) I18n.s(R.string.back_chats) else I18n.s(R.string.archived, archivedCount))
                        }
                    }
                }
                // الأقسام: كل مجتمع بلوك لوحده، والباقي (أشخاص + جروبات من غير مجتمع + المساعد الذكي)
                // بلوك عادي. الترتيب بالرسالة الأحدث جوه كل بلوك، والبلوكات نفسها بالأحدث الأول.
                val aiLast = aiConversations.firstOrNull()
                val aiEntry = if (aiLast != null && passes("ai", 0, false) && (("ai" in archivedKeys) == showArchived)) {
                    ChatEntry("ai", aiLast.updatedAt, "ai" in pinnedKeys, null, null, true)
                } else null
                fun userEntry(u: ChatUser): ChatEntry {
                    val key = com.creatix.chatapp.util.MuteStore.userKey(u.uid)
                    return ChatEntry(key, lastFor(u)?.timestamp ?: 0L, key in pinnedKeys, u, null, false)
                }
                fun groupEntry(g: ChatGroup): ChatEntry {
                    val key = com.creatix.chatapp.util.MuteStore.groupKey("cg_${g.id}")
                    return ChatEntry(key, groupLastTs(g), key in pinnedKeys, null, g, false)
                }
                val insideBlock = compareByDescending<ChatEntry> { it.pinned }
                    .thenByDescending { it.ts }
                    .thenBy { it.key }
                val normalBlock = buildList {
                    usersShown.forEach { add(userEntry(it)) }
                    groupsShown.filter { it.community.isBlank() }.forEach { add(groupEntry(it)) }
                    aiEntry?.let { add(it) }
                }.sortedWith(insideBlock)
                val communityBlocks = groupsShown
                    .filter { it.community.isNotBlank() }
                    .groupBy { it.community }
                    .map { (name, gs) -> name to gs.map { groupEntry(it) }.sortedWith(insideBlock) }
                    .sortedByDescending { it.second.maxOfOrNull { row -> row.ts } ?: 0L }
                val sections = communityBlocks + listOf("" to normalBlock)

                // «ملاحظاتي» ثابت فوق القايمة، مش من ضمن المثبتين فمينفعش يتشال
                item(key = "notes_row") {
                    NotesListRow(onClick = onOpenNotes)
                }

                if (sections.all { it.second.isEmpty() }) {
                    item {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_app_user),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                    modifier = Modifier.size(40.dp)
                                )
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    if (searchQuery.isBlank()) I18n.s(R.string.no_friends_yet_tap_add_icon_search_friends) else I18n.s(R.string.no_results_name),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyMedium,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            }
                        }
                    }
                }

                sections.forEach { (sectionName, rows) ->
                    if (rows.isEmpty()) return@forEach
                    if (sectionName.isNotBlank()) {
                        item(key = "section_$sectionName") { SectionLabel(" $sectionName") }
                    }
                    itemsIndexed(rows, key = { _, e -> "row_${e.key}" }) { index, e ->
                        val group = e.group
                        val user = e.user
                        when {
                            group != null -> CustomGroupRow(
                                group = group,
                                last = lastByChat["group:${group.id}"],
                                unreadCount = customGroupUnreadCounts[group.id] ?: 0,
                                onClick = {
                                    com.creatix.chatapp.util.ChatFlags.unreadMarks.set(appCtx, com.creatix.chatapp.util.MuteStore.groupKey("cg_${group.id}"), false)
                                    gate(com.creatix.chatapp.util.MuteStore.groupKey("cg_${group.id}")) { onOpenCustomGroup(group) }
                                },
                                onLongClick = { groupMuteTarget = group },
                                muted = com.creatix.chatapp.util.MuteStore.groupKey("cg_${group.id}") in mutedKeys,
                                pinned = com.creatix.chatapp.util.MuteStore.groupKey("cg_${group.id}") in pinnedKeys,
                                onOpenPhoto = { onOpenGroupAvatarPreview(group) }
                            )
                            user != null -> AnimatedListRow(index = index) {
                                if (index > 0) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 70.dp),
                                        thickness = 0.6.dp,
                                        color = MaterialTheme.colorScheme.outlineVariant
                                    )
                                }
                                UserRow(
                                    user = user,
                                    last = lastFor(user),
                                    isOnline = presenceMap[user.uid] == true && !user.hideOnline,
                                    isTyping = typingUsers[user.uid] == true,
                                    unread = unreadCounts[user.uid] ?: 0,
                                    sharedTransitionScope = sharedTransitionScope,
                                    animatedVisibilityScope = animatedVisibilityScope,
                                    onOpenProfilePhoto = onOpenProfilePhoto,
                                    onClick = {
                                        com.creatix.chatapp.util.ChatFlags.unreadMarks.set(appCtx, com.creatix.chatapp.util.MuteStore.userKey(user.uid), false)
                                        gate(com.creatix.chatapp.util.MuteStore.userKey(user.uid)) { onOpenChat(user) }
                                    },
                                    onLongClick = { blockTarget = user },
                                    muted = com.creatix.chatapp.util.MuteStore.userKey(user.uid) in mutedKeys,
                                    pinned = com.creatix.chatapp.util.MuteStore.userKey(user.uid) in pinnedKeys
                                )
                            }
                            else -> AnimatedListRow(index = index) {
                                AiChatRow(
                                    title = I18n.s(R.string.assistant),
                                    preview = aiLast?.title?.ifBlank { null } ?: I18n.s(R.string.ask_anything),
                                    time = e.ts,
                                    onClick = { gate("ai") { onOpenAiChat() } }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** صف واحد في القايمة: شخص، جروب، أو المساعد الذكي */
private data class ChatEntry(
    val key: String,
    val ts: Long,
    val pinned: Boolean,
    val user: ChatUser?,
    val group: ChatGroup?,
    val isAi: Boolean
)

/** صف المساعد الذكي في القايمة — بيتحرك مع باقي المحادثات حسب آخر رسالة */
@Composable
private fun AiChatRow(title: String, preview: String, time: Long, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(46.dp).clip(CircleShape).background(AccentGreen.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painterResource(R.drawable.ic_app_sparkle),
                contentDescription = null,
                tint = AccentGreen,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                preview,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(chatTimeLabel(time), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** صف «ملاحظاتي»: ثابت في أول القايمة، بعلامة كراسة رسم مرسومة */
@Composable
private fun NotesListRow(onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(46.dp).clip(CircleShape).background(AccentGreen.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painterResource(R.drawable.ic_app_notebook),
                contentDescription = null,
                tint = AccentGreen,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(I18n.s(R.string.notes), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                I18n.s(R.string.write_yourself_note_photo_file),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
    )
}

/** لفافة بسيطة بتضيف ظهور تدريجي متدرّج (fade + slide) لكل صف في القايمة */
@Composable
private fun AnimatedListRow(index: Int, content: @Composable () -> Unit) {
    var shown by remember(index) { mutableStateOf(false) }
    LaunchedEffect(index) { shown = true }
    androidx.compose.animation.AnimatedVisibility(
        visible = shown,
        enter = fadeIn(tween(280, delayMillis = (index % 12) * 25)) +
            slideInVertically(tween(280, delayMillis = (index % 12) * 25)) { it / 8 }
    ) {
        content()
    }
}

@OptIn(ExperimentalSharedTransitionApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun UserRow(
    user: ChatUser,
    last: com.creatix.chatapp.data.local.LastMessageRow? = null,
    isOnline: Boolean,
    isTyping: Boolean,
    unread: Int,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onOpenProfilePhoto: (ChatUser) -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    muted: Boolean = false,
    pinned: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(
                horizontal = if (com.creatix.chatapp.ui.theme.UiSkin.SIGNAL_UI) 16.dp else 12.dp,
                vertical = if (com.creatix.chatapp.ui.theme.UiSkin.SIGNAL_UI) 10.dp else 11.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box {
            with(sharedTransitionScope) {
                if (user.photoUrl.isNotBlank() && !user.hidePhoto) {
                    AsyncImage(
                        model = user.photoUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(if (com.creatix.chatapp.ui.theme.UiSkin.SIGNAL_UI) 56.dp else 46.dp)
                            .clip(CircleShape)
                            .sharedElement(
                                state = rememberSharedContentState(key = "profile-${user.uid}"),
                                animatedVisibilityScope = animatedVisibilityScope
                            )
                            .clickable { onOpenProfilePhoto(user) }
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(if (com.creatix.chatapp.ui.theme.UiSkin.SIGNAL_UI) 56.dp else 46.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { onOpenProfilePhoto(user) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            (user.displayName.firstOrNull() ?: '?').toString(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }
            }
            if (isOnline) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(OnlineGreen)
                        .border(2.dp, MaterialTheme.colorScheme.background, CircleShape)
                )
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    user.displayName.ifBlank { user.email },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (pinned) {
                    Spacer(Modifier.width(5.dp))
                    Icon(
                        painter = painterResource(R.drawable.ic_app_pin),
                        contentDescription = I18n.s(R.string.pinned),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(13.dp)
                    )
                }
                if (muted) {
                    Spacer(Modifier.width(5.dp))
                    Icon(
                        painter = painterResource(R.drawable.ic_app_bell_off),
                        contentDescription = I18n.s(R.string.muted),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
            Spacer(Modifier.height(3.dp))
            if (isTyping) {
                Text(
                    I18n.s(R.string.typing),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium
                )
            } else {
                val preview = chatPreviewText(last)
                Text(
                    preview ?: if (user.bio.isNotBlank()) user.bio else (if (isOnline) I18n.s(R.string.online) else I18n.s(R.string.offline)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            val t = chatTimeLabel(last?.timestamp ?: 0L)
            if (t.isNotBlank()) {
                Text(t, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (unread > 0) {
                Spacer(Modifier.height(5.dp))
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 20.dp)
                        .height(20.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurface)
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (unread > 99) "99+" else unread.toString(),
                        color = MaterialTheme.colorScheme.surface,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun CustomGroupRow(group: ChatGroup, last: com.creatix.chatapp.data.local.LastMessageRow? = null, unreadCount: Int, onClick: () -> Unit, onLongClick: () -> Unit = {}, muted: Boolean = false, pinned: Boolean = false, onOpenPhoto: () -> Unit = {}) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(
                horizontal = if (com.creatix.chatapp.ui.theme.UiSkin.SIGNAL_UI) 16.dp else 12.dp,
                vertical = if (com.creatix.chatapp.ui.theme.UiSkin.SIGNAL_UI) 10.dp else 11.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (group.photoUrl.isNotBlank()) {
            AsyncImage(
                model = group.photoUrl,
                contentDescription = group.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(46.dp).clip(CircleShape).clickable { onOpenPhoto() }
            )
        } else {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { onOpenPhoto() },
                contentAlignment = Alignment.Center
            ) {
                Icon(painterResource(R.drawable.ic_app_user), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    group.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (pinned) {
                    Spacer(Modifier.width(5.dp))
                    Icon(painterResource(R.drawable.ic_app_pin), contentDescription = I18n.s(R.string.pinned), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(13.dp))
                }
                if (muted) {
                    Spacer(Modifier.width(5.dp))
                    Icon(painterResource(R.drawable.ic_app_bell_off), contentDescription = I18n.s(R.string.muted), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(13.dp))
                }
            }
            Spacer(Modifier.height(3.dp))
            Text(
                chatPreviewText(last) ?: group.lastMessage.ifBlank { I18n.s(R.string.no_messages_yet) },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (unreadCount > 0) {
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 24.dp)
                    .height(24.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.onSurface)
                    .padding(horizontal = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (unreadCount > 99) "99+" else unreadCount.toString(),
                    color = com.creatix.chatapp.ui.theme.OnAccent,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}


/** معاينة آخر رسالة: نص، أو نوع الملف لو الرسالة مش نص */
private fun chatPreviewText(last: com.creatix.chatapp.data.local.LastMessageRow?): String? {
    if (last == null) return null
    if (last.text.isNotBlank()) return last.text.take(80)
    return when (last.fileType) {
        "image" -> I18n.s(R.string.photo)
        "video" -> I18n.s(R.string.video)
        "audio" -> I18n.s(R.string.voice_message)
        "document" -> I18n.s(R.string.document)
        "sticker" -> I18n.s(R.string.sticker)
        "contact" -> I18n.s(R.string.contact)
        "poll" -> I18n.s(R.string.poll)
        "event" -> I18n.s(R.string.event)
        else -> null
    }
}

/** وقت آخر رسالة بشكل مختصر: الساعة لو النهاردة، أمس، أو التاريخ */
internal fun chatTimeLabel(ts: Long): String {
    if (ts <= 0L) return ""
    val now = java.util.Calendar.getInstance()
    val then = java.util.Calendar.getInstance().apply { timeInMillis = ts }
    val sameDay = now.get(java.util.Calendar.YEAR) == then.get(java.util.Calendar.YEAR) &&
        now.get(java.util.Calendar.DAY_OF_YEAR) == then.get(java.util.Calendar.DAY_OF_YEAR)
    if (sameDay) return "%02d:%02d".format(then.get(java.util.Calendar.HOUR_OF_DAY), then.get(java.util.Calendar.MINUTE))
    val y = java.util.Calendar.getInstance().apply { add(java.util.Calendar.DAY_OF_YEAR, -1) }
    if (y.get(java.util.Calendar.YEAR) == then.get(java.util.Calendar.YEAR) &&
        y.get(java.util.Calendar.DAY_OF_YEAR) == then.get(java.util.Calendar.DAY_OF_YEAR)
    ) return I18n.s(R.string.yesterday)
    return "%02d/%02d".format(then.get(java.util.Calendar.DAY_OF_MONTH), then.get(java.util.Calendar.MONTH) + 1)
}
