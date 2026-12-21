package com.creatix.chatapp.ui.screens

import com.creatix.chatapp.ui.components.TipIconButton
import com.creatix.chatapp.R
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.launch
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.creatix.chatapp.data.ChatGroup
import com.creatix.chatapp.data.ChatUser
import com.creatix.chatapp.i18n.I18n

/** الإيموجيهات السريعة اللي بتظهر لما تعمل ضغطة طويلة على أي رسالة */
val QUICK_REACTION_EMOJIS = listOf("👍", "❤️", "😂", "😮", "😢", "🙏")

/**
 * قائمة الإجراءات اللي بتظهر لما تعمل ضغطة طويلة على أي رسالة:
 * رد (اختياري) / نسخ / إعادة توجيه / تعديل (لو رسالتي) / حذف (لو رسالتي)
 */
@Composable
fun MessageActionsMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    canEdit: Boolean,
    canDelete: Boolean,
    onCopy: () -> Unit,
    onForward: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onReply: (() -> Unit)? = null,
    onPin: (() -> Unit)? = null,
    onReact: ((String) -> Unit)? = null,
    onMoreReactions: (() -> Unit)? = null,
    quickEmojis: List<String> = QUICK_REACTION_EMOJIS,
    messageId: String? = null,
    senderId: String? = null,
    infoText: String? = null,
    pinText: String? = null,
    translateText: String? = null,
    onAddSticker: (() -> Unit)? = null
) {
    var translating by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var translation by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    val trScope = androidx.compose.runtime.rememberCoroutineScope()
    if (translation != null) {
        AlertDialog(
            onDismissRequest = { translation = null },
            title = { Text(I18n.s(R.string.translation)) },
            text = { Text(translation ?: "") },
            confirmButton = { TextButton(onClick = { translation = null }) { Text(I18n.s(R.string.close)) } }
        )
    }
    var showInfo by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    if (showInfo && infoText != null) {
        AlertDialog(
            onDismissRequest = { showInfo = false },
            title = { Text(I18n.s(R.string.message_info)) },
            text = { Text(infoText) },
            confirmButton = { TextButton(onClick = { showInfo = false }) { Text(I18n.s(R.string.close)) } }
        )
    }
    val menuCtx = androidx.compose.ui.platform.LocalContext.current
    val tools = ActiveChatTools.tools
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (onAddSticker != null) DropdownMenuItem(text = { Text(I18n.s(R.string.save_sticker)) }, onClick = { onDismiss(); onAddSticker() })
        if (onReact != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                quickEmojis.forEach { emoji ->
                    Text(
                        text = emoji,
                        fontSize = 22.sp,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                onDismiss()
                                onReact(emoji)
                            }
                            .padding(4.dp)
                    )
                }
                if (onMoreReactions != null) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable {
                                onDismiss()
                                onMoreReactions()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(text = "⋯", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Divider()
        }
        if (onReply != null) {
            DropdownMenuItem(
                text = { Text(I18n.s(R.string.answer)) },
                onClick = {
                    onDismiss()
                    onReply()
                }
            )
        }
        DropdownMenuItem(
            text = { Text(I18n.s(R.string.copy)) },
            onClick = {
                onDismiss()
                onCopy()
            }
        )
        if (!translateText.isNullOrBlank()) {
            DropdownMenuItem(
                text = { Text(if (translating) I18n.s(R.string.translating) else I18n.s(R.string.translate)) },
                onClick = {
                    onDismiss()
                    translating = true
                    trScope.launch {
                        translation = try {
                            com.creatix.chatapp.repository.AiChatRepository.translate(translateText)
                        } catch (e: Exception) { I18n.s(R.string.couldnt_translate_right_now_try_again) }
                        translating = false
                    }
                }
            )
        }
        DropdownMenuItem(
            text = { Text(I18n.s(R.string.forward)) },
            onClick = {
                onDismiss()
                onForward()
            }
        )
        if (onPin != null) {
            DropdownMenuItem(
                text = { Text(I18n.s(R.string.pin)) },
                onClick = {
                    onDismiss()
                    onPin()
                }
            )
        }
        if (tools != null && !messageId.isNullOrBlank()) {
            val starred = tools.isStarred(messageId)
            DropdownMenuItem(
                text = { Text(if (starred) I18n.s(R.string.remove_star) else I18n.s(R.string.star_2)) },
                onClick = { onDismiss(); tools.toggleStar(messageId) }
            )
            if (onPin == null && tools.onPinMessage != null) DropdownMenuItem(
                text = { Text(I18n.s(R.string.pin)) },
                onClick = { onDismiss(); tools.onPinMessage?.invoke(messageId) }
            )
            if (infoText != null) DropdownMenuItem(
                text = { Text(I18n.s(R.string.info)) },
                onClick = { onDismiss(); showInfo = true }
            )
            DropdownMenuItem(
                text = { Text(I18n.s(R.string.select)) },
                onClick = { onDismiss(); tools.startSelect(messageId) }
            )
            DropdownMenuItem(
                text = { Text(I18n.s(R.string.delete_only)) },
                onClick = { onDismiss(); tools.hideForMe(messageId) }
            )
        }
        val me = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid
        if (tools != null && !messageId.isNullOrBlank() && !senderId.isNullOrBlank() && me != null && senderId != me) {
            DropdownMenuItem(
                text = { Text(I18n.s(R.string.report_message), color = MaterialTheme.colorScheme.error) },
                onClick = {
                    onDismiss()
                    com.google.firebase.firestore.FirebaseFirestore.getInstance().collection("reports").add(
                        mapOf("reporter" to me, "target" to senderId, "reason" to I18n.s(R.string.message), "messageId" to tools.key(messageId),
                            "at" to System.currentTimeMillis())
                    ).addOnSuccessListener {
                        android.widget.Toast.makeText(menuCtx, I18n.s(R.string.report_sent_admin), android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            )
        }
        if (canEdit) {
            DropdownMenuItem(
                text = { Text(I18n.s(R.string.adjust)) },
                onClick = {
                    onDismiss()
                    onEdit()
                }
            )
        }
        if (canDelete) {
            DropdownMenuItem(
                text = { Text(I18n.s(R.string.delete), color = MaterialTheme.colorScheme.error) },
                onClick = {
                    onDismiss()
                    onDelete()
                }
            )
        }
    }
}

/**
 * نافذة اختيار وجهة إعادة التوجيه: الجروب العام / جروباتي المخصصة / أي مستخدم.
 */
@Composable
fun ForwardDialog(
    users: List<ChatUser>,
    groups: List<ChatGroup>,
    onDismiss: () -> Unit,
    onForwardToGlobalGroup: () -> Unit,
    onForwardToGroup: (ChatGroup) -> Unit,
    onForwardToUser: (ChatUser) -> Unit
) {
    PeoplePickerSheet(
        title = I18n.s(R.string.forward_2),
        people = users,
        groups = groups,
        searchable = true,
        extraTop = {
            PickerRow(
                name = I18n.s(R.string.global_group_2),
                sub = I18n.s(R.string.all_app_users),
                photoUrl = "",
                isGroup = true,
                selected = false,
                multi = false,
                onClick = { onForwardToGlobalGroup() }
            )
        },
        onPickPerson = { u -> onForwardToUser(u) },
        onPickGroup = { g -> onForwardToGroup(g) },
        onClose = onDismiss
    )
}

/**
 * شريط صغير بيظهر تحت الرسالة يلخص التفاعلات (إيموجي + عدد)،
 * وبيسمح بإزالة/تغيير تفاعل المستخدم نفسه بالضغط عليه.
 */
@Composable
fun ReactionsChipsRow(
    reactions: Map<String, String>,
    myUid: String,
    onToggle: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (reactions.isEmpty()) return
    val counts = reactions.values.groupingBy { it }.eachCount()
    val myReaction = reactions[myUid]

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        counts.forEach { (emoji, count) ->
            val mine = emoji == myReaction
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (mine) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                        else Color.Transparent
                    )
                    .clickable { onToggle(emoji) }
                    .padding(horizontal = 5.dp, vertical = 1.dp)
            ) {
                Text(text = emoji, fontSize = 13.sp)
                if (count > 1) {
                    Text(
                        text = " $count",
                        fontSize = 11.sp,
                        fontWeight = if (mine) FontWeight.Bold else FontWeight.Normal,
                        color = if (mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/**
 * نافذة اختيار الإيموجي الكاملة - بتظهر لما تدوس على زرار الـ "⋯" جنب
 * الإيموجيهات السريعة. كل الإيموجي متخزّن جوه التطبيق نفسه (EMOJI_CATEGORIES)
 * ومش معتمد على كيبورد الجهاز، مقسّم لتصنيفات مع بحث بالاسم مش متاح
 * (البحث بيفلتر بالإيموجي المطابق حرفيًا لو اتلصق، والأساسي هو التصنيفات).
 */
@Composable
fun FullEmojiPickerDialog(
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    var selectedCategory by rememberSaveable { mutableIntStateOf(0) }
    var searchQuery by rememberSaveable { mutableStateOf("") }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(min = 420.dp, max = 560.dp),
            shape = RoundedCornerShape(16.dp),
            tonalElevation = 4.dp
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = I18n.s(R.string.pick_emoji),
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    TipIconButton(R.drawable.ic_app_close, I18n.s(R.string.close), onDismiss)
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    placeholder = { Text(I18n.s(R.string.search_paste_emoji)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    shape = RoundedCornerShape(12.dp)
                )

                Spacer(Modifier.height(8.dp))

                if (searchQuery.isBlank()) {
                    ScrollableTabRow(
                        selectedTabIndex = selectedCategory,
                        edgePadding = 8.dp
                    ) {
                        EMOJI_CATEGORIES.forEachIndexed { index, category ->
                            Tab(
                                selected = selectedCategory == index,
                                onClick = { selectedCategory = index },
                                text = { Text(category.icon, fontSize = 18.sp) }
                            )
                        }
                    }
                }

                val displayedEmojis = if (searchQuery.isNotBlank()) {
                    // البحث بيدور على الإيموجي في كل التصنيفات (مفيد لو المستخدم لصق إيموجي)
                    EMOJI_CATEGORIES.flatMap { it.emojis }.filter { it.contains(searchQuery) }
                } else {
                    EMOJI_CATEGORIES[selectedCategory].emojis
                }

                if (displayedEmojis.isEmpty()) {
                    Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Text(I18n.s(R.string.no_results), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(8),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 8.dp),
                        contentPadding = PaddingValues(vertical = 8.dp)
                    ) {
                        items(displayedEmojis) { emoji ->
                            Box(
                                modifier = Modifier
                                    .padding(2.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        onSelect(emoji)
                                        onDismiss()
                                    }
                                    .padding(6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(text = emoji, fontSize = 24.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** نافذة تأكيد بسيطة بتتستخدم لتأكيد حذف رسالة */
@Composable
fun DeleteMessageConfirmDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(I18n.s(R.string.delete_message)) },
        text = { Text(I18n.s(R.string.sure_want_delete_message)) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) { Text(I18n.s(R.string.delete), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(I18n.s(R.string.cancel)) }
        }
    )
}

/** نص "معلومات الرسالة": وقت الإرسال والحالة. seen = null يعني جروب (مفيش تتبع قراءة لكل واحد). */
fun messageInfoText(timestamp: Long, edited: Boolean, seen: Boolean?, isMine: Boolean, reactions: Int, hideSeen: Boolean = false): String {
    val fmt = { t: Long -> com.creatix.chatapp.i18n.Bidi.ltr(android.text.format.DateFormat.format("yyyy-MM-dd hh:mm a", t).toString()) }
    val sb = StringBuilder(I18n.s(R.string.time, fmt(timestamp)))
    if (edited) sb.append(I18n.s(R.string.nedited))
    if (isMine && seen != null) sb.append(if (seen && !hideSeen) I18n.s(R.string.nstatus_read) else I18n.s(R.string.nstatus_delivered))
    if (isMine && seen == null) sb.append(I18n.s(R.string.ngroups_dont_record_who_read_when))
    if (reactions > 0) sb.append(I18n.s(R.string.nreactions, reactions))
    return sb.toString()
}
