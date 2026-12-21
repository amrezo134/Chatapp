package com.creatix.chatapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ManageAccounts
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.creatix.chatapp.data.ChatGroup
import com.creatix.chatapp.ui.components.TipIconButton
import com.creatix.chatapp.R
import com.creatix.chatapp.ui.theme.chatSwitchColors
import com.creatix.chatapp.viewmodel.ChatViewModel
import com.creatix.chatapp.i18n.I18n

/** أذونات المجموعة (زي واتساب): كل إذن بيتحفظ في الجروب والسيرفر بيفرضه، مش بس الشاشة. */
private enum class GroupPerm(val field: String, val title: String, val icon: ImageVector, val header: String) {
    ADD_MEMBERS("permAddMembers", I18n.s(R.string.add_new_members), Icons.Filled.PersonAdd, I18n.s(R.string.who_can_add_new_members)),
    INVITE_SHARE("permInviteShare", I18n.s(R.string.share_invite_link), Icons.Filled.Share, I18n.s(R.string.who_can_share_invite)),
    SEND_MESSAGES("onlyAdminsSend", I18n.s(R.string.send_new_messages), Icons.Filled.Send, I18n.s(R.string.who_can_send_new_messages)),
    SEND_HISTORY("permSendHistory", I18n.s(R.string.send_message_history), Icons.Filled.History, I18n.s(R.string.who_can_send_message_history)),
    EDIT_SETTINGS("permEditSettings", I18n.s(R.string.edit_group_settings), Icons.Filled.Edit, I18n.s(R.string.who_can_edit_group_settings)),
    APPOINT_ADMINS("permAppointAdmins", I18n.s(R.string.appoint_admins), Icons.Filled.ManageAccounts, I18n.s(R.string.who_can_appoint_admins))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupPermissionsScreen(
    group: ChatGroup,
    myUid: String,
    chatViewModel: ChatViewModel,
    onBack: () -> Unit
) {
    var editing by remember { mutableStateOf<GroupPerm?>(null) }
    val canEdit = group.canEditSettings(myUid)

    fun valueOf(p: GroupPerm): String = when (p) {
        GroupPerm.ADD_MEMBERS -> group.permAddMembers
        GroupPerm.INVITE_SHARE -> group.permInviteShare
        GroupPerm.SEND_MESSAGES -> if (group.onlyAdminsSend) "admins" else "all"
        GroupPerm.SEND_HISTORY -> group.permSendHistory
        GroupPerm.EDIT_SETTINGS -> group.permEditSettings
        GroupPerm.APPOINT_ADMINS -> group.permAppointAdmins
    }

    val target = editing
    if (target != null) {
        val current = valueOf(target)
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                    navigationIcon = {
                        TipIconButton(R.drawable.ic_app_back, I18n.s(R.string.back), { editing = null }, tint = MaterialTheme.colorScheme.onBackground)
                    },
                    title = { Text(target.title, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground) }
                )
            }
        ) { pad ->
            Column(Modifier.padding(pad).fillMaxSize()) {
                Text(
                    target.header,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)
                )
                optionsFor(target).forEach { (value, label) ->
                    PermRadio(label, current == value, enabled = canEdit) {
                        if (target == GroupPerm.SEND_MESSAGES) chatViewModel.setGroupOnlyAdminsSend(group.id, value == "admins")
                        else chatViewModel.setGroupPermission(group.id, target.field, value)
                        editing = null
                    }
                }
            }
        }
        return
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = {
                    TipIconButton(R.drawable.ic_app_back, I18n.s(R.string.back), onBack, tint = MaterialTheme.colorScheme.onBackground)
                },
                title = { Text(I18n.s(R.string.group_permissions), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground) }
            )
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState())) {
            if (!canEdit) {
                Text(
                    I18n.s(R.string.these_permissions_set_whoever_allowed_edit),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }
            SectionLabel(I18n.s(R.string.joining_group))
            PermRow(GroupPerm.ADD_MEMBERS, labelOf(GroupPerm.ADD_MEMBERS, valueOf(GroupPerm.ADD_MEMBERS)), enabled = canEdit) { editing = GroupPerm.ADD_MEMBERS }
            PermRow(GroupPerm.INVITE_SHARE, labelOf(GroupPerm.INVITE_SHARE, valueOf(GroupPerm.INVITE_SHARE)), enabled = canEdit) { editing = GroupPerm.INVITE_SHARE }
            // موافقة المشرف: مفتاح تشغيل/إيقاف
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.VerifiedUser, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(I18n.s(R.string.needs_admin_approval), fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        if (group.joinApproval) I18n.s(R.string.on) else I18n.s(R.string.off_3),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    colors = chatSwitchColors(),
                    checked = group.joinApproval,
                    enabled = canEdit,
                    onCheckedChange = { chatViewModel.setGroupJoinApproval(group.id, it) }
                )
            }
            SectionLabel(I18n.s(R.string.messaging))
            PermRow(GroupPerm.SEND_MESSAGES, labelOf(GroupPerm.SEND_MESSAGES, valueOf(GroupPerm.SEND_MESSAGES)), enabled = canEdit) { editing = GroupPerm.SEND_MESSAGES }
            PermRow(GroupPerm.SEND_HISTORY, labelOf(GroupPerm.SEND_HISTORY, valueOf(GroupPerm.SEND_HISTORY)), enabled = canEdit) { editing = GroupPerm.SEND_HISTORY }
            SectionLabel(I18n.s(R.string.managing_group))
            PermRow(GroupPerm.EDIT_SETTINGS, labelOf(GroupPerm.EDIT_SETTINGS, valueOf(GroupPerm.EDIT_SETTINGS)), enabled = canEdit) { editing = GroupPerm.EDIT_SETTINGS }
            PermRow(GroupPerm.APPOINT_ADMINS, labelOf(GroupPerm.APPOINT_ADMINS, valueOf(GroupPerm.APPOINT_ADMINS)), enabled = canEdit) { editing = GroupPerm.APPOINT_ADMINS }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** خيارات كل إذن: (القيمة اللي بتتخزن، النص اللي بيظهر) */
private fun optionsFor(p: GroupPerm): List<Pair<String, String>> = when (p) {
    GroupPerm.APPOINT_ADMINS -> listOf("admins" to I18n.s(R.string.any_admin), "owner" to I18n.s(R.string.group_owner))
    else -> listOf("all" to I18n.s(R.string.everyone), "admins" to I18n.s(R.string.admins_only))
}

private fun labelOf(p: GroupPerm, v: String): String = when (p) {
    GroupPerm.APPOINT_ADMINS -> if (v == "owner") I18n.s(R.string.group_owner) else I18n.s(R.string.any_admin)
    else -> if (v == "admins") I18n.s(R.string.admins_only) else I18n.s(R.string.everyone)
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 4.dp)
    )
}

@Composable
private fun PermRow(p: GroupPerm, value: String, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (enabled) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(p.icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(p.title, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
            Text(value, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PermRadio(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        RadioButton(selected = selected, onClick = null, enabled = enabled)
    }
}
