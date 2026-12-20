package com.creatix.chatapp.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.creatix.chatapp.R
import com.creatix.chatapp.data.ChatUser
import com.creatix.chatapp.ui.theme.AccentGreen
import com.creatix.chatapp.ui.theme.OnAccent
import com.creatix.chatapp.ui.theme.chatSwitchColors
import com.creatix.chatapp.util.MuteStore
import com.creatix.chatapp.viewmodel.AuthViewModel
import com.creatix.chatapp.viewmodel.ChatViewModel
import com.creatix.chatapp.viewmodel.CreateGroupState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.creatix.chatapp.i18n.I18n

/**
 * شاشة "مجموعة جديدة" زي واتساب: صورة الجروب، الاسم، الرسائل ذاتية الاختفاء،
 * إشعارات المجموعة، أدونات المجموعة، والأعضاء مع زرار "إضافة".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateGroupScreen(
    authViewModel: AuthViewModel,
    chatViewModel: ChatViewModel,
    onBack: () -> Unit,
    onGroupCreated: (String) -> Unit
) {
    val myUid = authViewModel.currentUid ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val users by chatViewModel.users.collectAsState()
    val createState by chatViewModel.createGroupState.collectAsState()

    var groupName by remember { mutableStateOf("") }
    var isChannel by remember { mutableStateOf(false) }
    var photoUri by remember { mutableStateOf<Uri?>(null) }
    var disappearMs by remember { mutableStateOf(0L) }
    var notify by remember { mutableStateOf(true) }
    var permTarget by remember { mutableStateOf<String?>(null) }
    var showAddMembers by remember { mutableStateOf(false) }
    val selectedMemberIds = remember { mutableStateListOf<String>() }
    // نفس افتراضيات واتساب
    val perms = remember {
        mutableStateMapOf(
            "permAddMembers" to "all",
            "permInviteShare" to "admins",
            "permSendHistory" to "all",
            "permEditSettings" to "all",
            "onlyAdminsSend" to "all",
            "permAppointAdmins" to "admins"
        )
    }

    LaunchedEffect(Unit) { chatViewModel.loadUsers(myUid) }

    LaunchedEffect(createState) {
        val state = createState
        if (state is CreateGroupState.Success) {
            val gid = state.groupId
            val uri = photoUri
            if (uri != null) {
                // الصورة بتترفع بعد ما الجروب يتعمل (محتاجة id الجروب)
                withContext(Dispatchers.IO) {
                    val bytes = runCatching { context.contentResolver.openInputStream(uri)?.readBytes() }.getOrNull()
                    val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
                    if (bytes != null) chatViewModel.updateGroupPhoto(context, gid, bytes, "group.${mime.substringAfterLast('/')}", mime)
                }
            }
            if (!notify) MuteStore.setMuted(context, MuteStore.groupKey("cg_$gid"), true)
            onGroupCreated(gid)
            chatViewModel.resetCreateGroupState()
        }
    }

    DisposableEffect(Unit) {
        onDispose { chatViewModel.resetCreateGroupState() }
    }

    val pickPhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? -> if (uri != null) photoUri = uri }

    val filteredUsers = remember(users) { users.filter { !it.noGroupAdds } }
    val selectedUsers = remember(users, selectedMemberIds.toList()) {
        selectedMemberIds.map { id -> users.find { it.uid == id } ?: ChatUser(uid = id, displayName = I18n.s(R.string.user)) }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = {
                    com.creatix.chatapp.ui.components.TipIconButton(
                        R.drawable.ic_app_back, I18n.s(R.string.back), onBack, tint = MaterialTheme.colorScheme.onBackground
                    )
                },
                title = { Text(I18n.s(R.string.new_group_2), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground) }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    chatViewModel.createCustomGroup(
                        groupName, myUid, selectedMemberIds.toList(), isChannel, perms.toMap(), disappearMs
                    )
                },
                containerColor = AccentGreen,
                contentColor = OnAccent
            ) {
                if (createState == CreateGroupState.Loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = OnAccent)
                else Icon(Icons.Filled.Check, contentDescription = I18n.s(R.string.create))
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(56.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { pickPhotoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    contentAlignment = Alignment.Center
                ) {
                    val uri = photoUri
                    if (uri != null) {
                        AsyncImage(model = uri, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    } else {
                        Icon(Icons.Filled.PhotoCamera, contentDescription = I18n.s(R.string.group_photo), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.width(12.dp))
                OutlinedTextField(
                    value = groupName,
                    onValueChange = { groupName = it },
                    placeholder = { Text(I18n.s(R.string.group_name)) },
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(14.dp))

            // الرسائل ذاتية الاختفاء
            SettingLine(
                title = I18n.s(R.string.disappearing_messages_2),
                value = disappearLabel(disappearMs)
            ) { disappearMs = nextDisappear(disappearMs) }

            // قناة: المشرفين بس اللي بينشروا
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(I18n.s(R.string.make_channel), fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
                    Text(I18n.s(R.string.only_post_everyone_else_reads_invite_code), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(colors = chatSwitchColors(), checked = isChannel, onCheckedChange = { isChannel = it })
            }

            // إشعارات المجموعة
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(I18n.s(R.string.group_notifications), fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
                    Text(if (notify) I18n.s(R.string.on) else I18n.s(R.string.off_3), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(colors = chatSwitchColors(), checked = notify, onCheckedChange = { notify = it })
            }

            // أدونات المجموعة
            SettingLine(
                title = I18n.s(R.string.group_permissions),
                value = I18n.s(R.string.who_can_add_send_edit)
            ) { permTarget = "menu" }

            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(I18n.s(R.string.members_3), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                if (selectedUsers.isEmpty()) {
                    Text(I18n.s(R.string.none), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (selectedUsers.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.size(52.dp).clip(CircleShape).background(AccentGreen).clickable { showAddMembers = true },
                        contentAlignment = Alignment.Center
                    ) { Icon(androidx.compose.material.icons.Icons.Filled.PersonAdd, contentDescription = I18n.s(R.string.add), tint = OnAccent) }
                }
                Text(I18n.s(R.string.add), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth())
            } else {
                Column(Modifier.weight(1f).padding(top = 6.dp)) {
                    selectedUsers.forEach { u ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            UserAvatar(u)
                            Spacer(Modifier.width(12.dp))
                            Text(u.displayName.ifBlank { u.email }, modifier = Modifier.weight(1f), fontSize = 15.sp)
                            TextButton(onClick = { selectedMemberIds.remove(u.uid) }) { Text(I18n.s(R.string.remove)) }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).background(AccentGreen).clickable { showAddMembers = true },
                            contentAlignment = Alignment.Center
                        ) { Icon(androidx.compose.material.icons.Icons.Filled.PersonAdd, contentDescription = I18n.s(R.string.add), tint = OnAccent) }
                        Spacer(Modifier.width(12.dp))
                        Text(I18n.s(R.string.add_members), fontSize = 15.sp)
                    }
                }
            }

            if (createState is CreateGroupState.Error) {
                Text((createState as CreateGroupState.Error).message, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
            }
        }
    }

    if (showAddMembers) {
        PeoplePickerSheet(
            title = I18n.s(R.string.add_members),
            people = filteredUsers,
            searchable = true,
            multiSelect = true,
            preselect = selectedMemberIds.toSet(),
            confirmLabel = I18n.s(R.string.add),
            onConfirm = { ids ->
                selectedMemberIds.clear()
                selectedMemberIds.addAll(ids)
                showAddMembers = false
            },
            onClose = { showAddMembers = false }
        )
    }

    // أدونات المجموعة قبل الإنشاء: بتتحفظ على الجروب أول ما يتعمل
    val target = permTarget
    if (target != null) {
        GroupPermDraftDialog(
            perms = perms,
            onDismiss = { permTarget = null }
        )
    }
}

private fun disappearLabel(ms: Long): String = when {
    ms <= 0L -> I18n.s(R.string.off_2)
    ms < 86_400_000L -> I18n.s(R.string.hours_24)
    ms < 7L * 86_400_000L -> I18n.s(R.string.days_7)
    else -> I18n.s(R.string.days_90)
}

private fun nextDisappear(ms: Long): Long = when {
    ms <= 0L -> 86_400_000L
    ms < 7L * 86_400_000L -> 7L * 86_400_000L
    ms < 90L * 86_400_000L -> 90L * 86_400_000L
    else -> 0L
}

@Composable
private fun SettingLine(title: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
            Text(value, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** نافذة أدونات المجموعة وقت الإنشاء (قبل ما الجروب يتعمل) */
@Composable
private fun GroupPermDraftDialog(perms: MutableMap<String, String>, onDismiss: () -> Unit) {
    val rows = listOf(
        Triple("permAddMembers", I18n.s(R.string.add_new_members), I18n.s(R.string.who_can_add_new_members)),
        Triple("permInviteShare", I18n.s(R.string.share_invite_link), I18n.s(R.string.who_can_share_invite)),
        Triple("onlyAdminsSend", I18n.s(R.string.send_new_messages), I18n.s(R.string.who_can_send_new_messages)),
        Triple("permSendHistory", I18n.s(R.string.send_message_history), I18n.s(R.string.who_can_send_message_history)),
        Triple("permEditSettings", I18n.s(R.string.edit_group_settings), I18n.s(R.string.who_can_edit_group_settings)),
        Triple("permAppointAdmins", I18n.s(R.string.appoint_admins), I18n.s(R.string.who_can_appoint_admins))
    )
    var open by remember { mutableStateOf<Triple<String, String, String>?>(null) }
    val cur = open
    if (cur != null) {
        AlertDialog(
            onDismissRequest = { open = null },
            title = { Text(cur.third) },
            text = {
                Column {
                    val opts = if (cur.first == "permAppointAdmins") listOf("admins" to I18n.s(R.string.any_admin), "owner" to I18n.s(R.string.group_owner))
                               else listOf("all" to I18n.s(R.string.everyone), "admins" to I18n.s(R.string.admins_only))
                    opts.forEach { (v, label) ->
                        Row(
                            Modifier.fillMaxWidth().clickable { perms[cur.first] = v; open = null }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(label, modifier = Modifier.weight(1f))
                            RadioButton(selected = perms[cur.first] == v, onClick = null)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { open = null }) { Text(I18n.s(R.string.back)) } }
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(I18n.s(R.string.group_permissions)) },
        text = {
            Column {
                rows.forEach { (k, title, header) ->
                    Row(
                        Modifier.fillMaxWidth().clickable { open = Triple(k, title, header) }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(title, fontSize = 14.sp)
                            Text(
                                if (k == "permAppointAdmins") (if (perms[k] == "owner") I18n.s(R.string.group_owner) else I18n.s(R.string.any_admin))
                                else (if (perms[k] == "admins") I18n.s(R.string.admins_only) else I18n.s(R.string.everyone)),
                                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(I18n.s(R.string.done)) } }
    )
}

@Composable
private fun UserAvatar(user: ChatUser) {
    if (user.photoUrl.isNotBlank()) {
        AsyncImage(
            model = user.photoUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(44.dp).clip(CircleShape)
        )
    } else {
        Box(
            modifier = Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Text(
                (user.displayName.firstOrNull() ?: '?').toString(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
