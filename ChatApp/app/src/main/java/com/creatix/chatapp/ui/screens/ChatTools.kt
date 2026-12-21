package com.creatix.chatapp.ui.screens

import com.creatix.chatapp.ui.components.TipIconButton
import com.creatix.chatapp.R
import androidx.compose.ui.res.painterResource
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.creatix.chatapp.i18n.I18n

/**
 * نجمة + "حذف عندي بس": محفوظين على الجهاز بس (SharedPreferences)، من غير أي كتابة على السيرفر
 * وبدون أي تغيير في قاعدة بيانات الرسايل. المفتاح: "<chatKey>|<messageId>".
 */
object MessageLocalStore {
    private const val PREFS = "msg_local_prefs"
    private var loaded = false
    var starred by mutableStateOf<Set<String>>(emptySet()); private set
    var hidden by mutableStateOf<Set<String>>(emptySet()); private set

    fun load(context: Context) {
        if (loaded) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        starred = p.getStringSet("starred", emptySet())?.toSet() ?: emptySet()
        hidden = p.getStringSet("hidden", emptySet())?.toSet() ?: emptySet()
        loaded = true
    }

    private fun save(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putStringSet("starred", starred).putStringSet("hidden", hidden).apply()
    }

    fun setStarred(context: Context, key: String, value: Boolean) {
        load(context); starred = if (value) starred + key else starred - key; save(context)
    }

    fun hide(context: Context, keys: Collection<String>) {
        load(context); hidden = hidden + keys; save(context)
    }
}

/** أدوات الشات المحلية: بحث، فلتر المميزة بنجمة، وتحديد عدة رسايل */
class ChatTools(val chatKey: String, private val context: Context) {
    var searching by mutableStateOf(false)
    var query by mutableStateOf("")
    var starredOnly by mutableStateOf(false)
    var otherNoReceipts by mutableStateOf(false)
    /** رسايل بتختفي: المدة بالمللي ثانية (0 = مقفول) والوقت اللي بدأ منه. بتتطبق على الرسايل الجديدة بس. */
    var disappearMs by mutableStateOf(0L)
    var disappearSince by mutableStateOf(0L)
    var onSetDisappear: ((Long) -> Unit)? = null
    var viewOnceNext by mutableStateOf(false)
    /** رسايل مثبتة: كل واحدة id/text/by */
    var pins by mutableStateOf<List<Map<String, String>>>(emptyList())
    var onPinMessage: ((String) -> Unit)? = null
    var onUnpin: ((String) -> Unit)? = null
    var scrollTo: ((String) -> Unit)? = null
    val topInset get() = (if (barVisible) 70 else 0) + (if (pins.isNotEmpty()) 44 else 0)
    var selectionOn by mutableStateOf(false)
    val selected: SnapshotStateList<String> = mutableStateListOf()

    val barVisible get() = searching || selectionOn

    fun key(id: String) = "$chatKey|$id"
    fun isStarred(id: String) = key(id) in MessageLocalStore.starred
    fun toggleStar(id: String) = MessageLocalStore.setStarred(context, key(id), !isStarred(id))
    fun hideForMe(id: String) = MessageLocalStore.hide(context, listOf(key(id)))

    fun startSelect(id: String) { selectionOn = true; if (id !in selected) selected.add(id) }
    fun toggleSelect(id: String) {
        if (id in selected) selected.remove(id) else selected.add(id)
        if (selected.isEmpty()) selectionOn = false
    }
    fun clearSelection() { selected.clear(); selectionOn = false }

    /** بيشيل الرسايل المحذوفة عندي، وبيطبق البحث وفلتر النجمة */
    fun <T> apply(list: List<T>, id: (T) -> String, text: (T) -> String, ts: (T) -> Long = { 0L }): List<T> {
        val hid = MessageLocalStore.hidden
        val q = query.trim()
        val now = System.currentTimeMillis()
        return list.filter { m ->
            key(id(m)) !in hid &&
                !(disappearMs > 0 && ts(m) >= disappearSince && ts(m) > 0 && now > ts(m) + disappearMs) &&
                (!searching || !starredOnly || isStarred(id(m))) &&
                (!searching || q.isEmpty() || text(m).contains(q, ignoreCase = true))
        }
    }
}

/** الشات المفتوح حاليًا (بتحطه الشاشة، والقوائم بتقراه) */
object ActiveChatTools { var tools by mutableStateOf<ChatTools?>(null) }

@Composable
fun rememberChatTools(chatKey: String): ChatTools {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) { MessageLocalStore.load(ctx) }
    return remember(chatKey) { ChatTools(chatKey, ctx) }
}

@Composable
fun ChatSearchAction(tools: ChatTools) {
    TipIconButton(
        icon = R.drawable.ic_app_search,
        label = I18n.s(R.string.search_in_chat),
        onClick = { tools.searching = !tools.searching; if (!tools.searching) { tools.query = ""; tools.starredOnly = false } },
        active = tools.searching
    )
}

/** الشريط اللي بيظهر فوق الرسايل: بحث، أو أدوات التحديد */
@Composable
fun ChatToolsBar(tools: ChatTools, modifier: Modifier = Modifier) {
    if (!tools.barVisible && tools.pins.isEmpty()) return
    Column(modifier = modifier.fillMaxWidth()) {
    val pin = tools.pins.lastOrNull()
    if (pin != null) {
        Surface(tonalElevation = 3.dp, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth().height(44.dp)) {
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(" ${if (tools.pins.size > 1) "(${tools.pins.size}) " else ""}", fontSize = 13.sp)
                Text(
                    pin["text"].orEmpty().ifBlank { I18n.s(R.string.message) },
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).clickable { pin["id"]?.let { tools.scrollTo?.invoke(it) } }
                )
                TextButton(onClick = { pin["id"]?.let { tools.onUnpin?.invoke(it) } }) { Text(I18n.s(R.string.remove)) }
            }
        }
    }
    if (tools.barVisible)
    Surface(modifier = Modifier.fillMaxWidth(), tonalElevation = 3.dp, shadowElevation = 3.dp) {
        if (tools.selectionOn) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TipIconButton(R.drawable.ic_app_close, I18n.s(R.string.cancel_selection), { tools.clearSelection() })
                Text(I18n.s(R.string.selected, tools.selected.size), modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    val ids = tools.selected.toList()
                    val allStarred = ids.all { tools.isStarred(it) }
                    ids.forEach { if (tools.isStarred(it) == allStarred) tools.toggleStar(it) }
                    tools.clearSelection()
                }) { Text(I18n.s(R.string.star)) }
                TextButton(onClick = {
                    tools.selected.toList().forEach { tools.hideForMe(it) }
                    tools.clearSelection()
                }) { Text(I18n.s(R.string.delete_2), color = MaterialTheme.colorScheme.error) }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = tools.query,
                    onValueChange = { tools.query = it },
                    placeholder = { Text(I18n.s(R.string.search_messages)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions.Default,
                    modifier = Modifier.weight(1f)
                )
                FilterChip(
                    selected = tools.starredOnly,
                    onClick = { tools.starredOnly = !tools.starredOnly },
                    label = {
                        Icon(
                            painter = androidx.compose.ui.res.painterResource(R.drawable.ic_app_star),
                            contentDescription = I18n.s(R.string.favorites_only),
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    modifier = Modifier.padding(start = 6.dp)
                )
                TipIconButton(R.drawable.ic_app_close, I18n.s(R.string.close_search), { tools.searching = false; tools.query = ""; tools.starredOnly = false })
            }
        }
    }
}
}

@Composable
fun DisappearAction(tools: ChatTools, canChange: Boolean = true) {
    var show by remember { mutableStateOf(false) }
    TipIconButton(
        icon = com.creatix.chatapp.R.drawable.ic_app_hourglass,
        label = I18n.s(R.string.disappearing_messages),
        onClick = { show = true },
        active = tools.disappearMs > 0
    )
    if (show) DisappearDialog(tools, canChange) { show = false }
}

/** نافذة "رسايل بتختفي" لوحدها، عشان تتفتح من قايمة ⋮ كمان مش من أيقونة في الشريط */
@Composable
fun DisappearDialog(tools: ChatTools, canChange: Boolean = true, onDismiss: () -> Unit) {
    run {
        val opts = listOf(0L to I18n.s(R.string.off_2), 86_400_000L to I18n.s(R.string.hours_24), 7 * 86_400_000L to I18n.s(R.string.days_7), 90 * 86_400_000L to I18n.s(R.string.days_90))
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(I18n.s(R.string.disappearing_messages)) },
            text = {
                Column {
                    Text(I18n.s(R.string.only_new_messages_disappear_screen_after), style = MaterialTheme.typography.bodySmall)
                    opts.forEach { (ms, label) ->
                        TextButton(enabled = canChange, onClick = { tools.onSetDisappear?.invoke(ms); onDismiss() }) {
                            Text((if (tools.disappearMs == ms) " " else "") + label)
                        }
                    }
                    if (!canChange) Text(I18n.s(R.string.only_admins_can_change_in_group), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text(I18n.s(R.string.close)) } }
        )
    }
}

@Composable
fun ViewOnceAction(tools: ChatTools) {
    IconButton(onClick = { tools.viewOnceNext = !tools.viewOnceNext }) {
        Text("①", fontSize = 20.sp, color = if (tools.viewOnceNext) com.creatix.chatapp.ui.theme.AccentGreen else MaterialTheme.colorScheme.onSurface)
    }
}

/** قايمة ⋮ في الشات: تصدير المحادثة ومسحها (مسح عندي بس) */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ChatMenuAction(
    onExport: () -> String,
    onClear: () -> Unit,
    media: List<MediaEntry> = emptyList(),
    onScheduleClick: (() -> Unit)? = null,
    onDisappearClick: (() -> Unit)? = null,
    muteKey: String? = null,
    wallpaperKey: String? = null
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var open by remember { mutableStateOf(false) }
    var showWallpaper by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var showMedia by remember { mutableStateOf(false) }
    TipIconButton(icon = R.drawable.ic_app_more, label = I18n.s(R.string.chat_options), onClick = { open = true })
    // قائمة كاملة (بوتوم شيت) بأيقونات وأسماء، مش دروب داون صغير
    if (open) {
        val sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
        androidx.compose.material3.ModalBottomSheet(
            onDismissRequest = { open = false },
            sheetState = sheetState
        ) {
            androidx.compose.foundation.layout.Column(
                Modifier.fillMaxWidth().padding(bottom = 18.dp)
            ) {
                Text(
                    I18n.s(R.string.chat_options),
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    modifier = Modifier.padding(start = 20.dp, top = 4.dp, bottom = 8.dp)
                )
                SheetMenuItem(com.creatix.chatapp.R.drawable.ic_app_download, I18n.s(R.string.export_chat)) {
                    open = false
                    val txt = onExport()
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                        type = "text/plain"; putExtra(android.content.Intent.EXTRA_TEXT, txt)
                    }
                    ctx.startActivity(android.content.Intent.createChooser(send, I18n.s(R.string.export_chat)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                if (onScheduleClick != null) {
                    SheetMenuItem(com.creatix.chatapp.R.drawable.ic_app_clock, I18n.s(R.string.schedule_message)) { open = false; onScheduleClick() }
                }
                if (onDisappearClick != null) {
                    SheetMenuItem(com.creatix.chatapp.R.drawable.ic_app_hourglass, I18n.s(R.string.disappearing_messages)) { open = false; onDisappearClick() }
                }
                if (muteKey != null) {
                    val mutedNow = com.creatix.chatapp.util.MuteStore.isMuted(ctx, muteKey)
                    SheetMenuItem(
                        if (mutedNow) com.creatix.chatapp.R.drawable.ic_app_bell_off else com.creatix.chatapp.R.drawable.ic_app_bell,
                        if (mutedNow) I18n.s(R.string.notifications) else I18n.s(R.string.mute_notifications_2)
                    ) {
                        open = false
                        com.creatix.chatapp.util.MuteStore.setMuted(ctx, muteKey, !mutedNow)
                    }
                }
                if (wallpaperKey != null) {
                    SheetMenuItem(com.creatix.chatapp.R.drawable.ic_app_image, I18n.s(R.string.chat_background)) { open = false; showWallpaper = true }
                }
                SheetMenuItem(com.creatix.chatapp.R.drawable.ic_app_folder, I18n.s(R.string.media_files_links)) { open = false; showMedia = true }
                SheetMenuItem(com.creatix.chatapp.R.drawable.ic_app_trash, I18n.s(R.string.clear_chat_only), danger = true) { open = false; confirmClear = true }
            }
        }
    }
    if (showMedia) MediaListDialog(media) { showMedia = false }
    if (showWallpaper && wallpaperKey != null) WallpaperPickerDialog(wallpaperKey) { showWallpaper = false }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(I18n.s(R.string.clear_all_messages)) },
            text = { Text(I18n.s(R.string.theyre_removed_screen_only_other_side)) },
            confirmButton = { TextButton(onClick = { confirmClear = false; onClear() }) { Text(I18n.s(R.string.clear), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(I18n.s(R.string.cancel)) } }
        )
    }
}

fun exportLine(ts: Long, sender: String, text: String, fileName: String): String {
    val t = android.text.format.DateFormat.format("yyyy-MM-dd HH:mm", ts).toString()
    return "[$t] $sender: " + text.ifBlank { if (fileName.isNotBlank()) I18n.s(R.string.file_2, fileName) else I18n.s(R.string.attachment_3) }
}

data class MediaEntry(val kind: String, val url: String, val name: String, val text: String)

private val linkRegex = Regex("https?://[^\\s]+")

@Composable
fun MediaListDialog(items: List<MediaEntry>, onClose: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var tab by remember { mutableStateOf(0) }
    val images = items.filter { it.kind == "image" && it.url.isNotBlank() && !it.name.startsWith("once_") && !it.name.startsWith("sticker") }
    val files = items.filter { (it.kind == "document" || it.kind == "audio" || it.kind == "video") && it.url.isNotBlank() }
    val links = items.flatMap { m -> linkRegex.findAll(m.text).map { it.value }.toList() }.distinct()
    var viewing by remember { mutableStateOf<String?>(null) }
    val download = com.creatix.chatapp.util.rememberFileDownloader()
    viewing?.let { u ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { viewing = null }) {
            coil.compose.AsyncImage(model = u, contentDescription = null, modifier = Modifier.fillMaxWidth().clickable { viewing = null })
        }
    }
    fun open(u: String) {
        runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(u)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = {
            Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = tab == 0, onClick = { tab = 0 }, label = { Text(I18n.s(R.string.photos, images.size)) })
                FilterChip(selected = tab == 1, onClick = { tab = 1 }, label = { Text(I18n.s(R.string.files_2, files.size)) })
                FilterChip(selected = tab == 2, onClick = { tab = 2 }, label = { Text(I18n.s(R.string.links, links.size)) })
            }
        },
        text = {
            Box(Modifier.heightIn(max = 420.dp)) {
                when (tab) {
                    0 -> androidx.compose.foundation.lazy.grid.LazyVerticalGrid(columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(3), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp)) {
                        items(images.size) { i ->
                            coil.compose.AsyncImage(model = images[i].url, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                modifier = Modifier.aspectRatio(1f).clickable { viewing = images[i].url })
                        }
                    }
                    1 -> androidx.compose.foundation.lazy.LazyColumn {
                        items(files.size) { i ->
                            Text(files[i].name.ifBlank { I18n.s(R.string.file) }, modifier = Modifier.fillMaxWidth().clickable { download(files[i].url, files[i].name) }.padding(vertical = 10.dp))
                        }
                    }
                    else -> androidx.compose.foundation.lazy.LazyColumn {
                        items(links.size) { i ->
                            Text(links[i], color = MaterialTheme.colorScheme.primary, modifier = Modifier.fillMaxWidth().clickable { open(links[i]) }.padding(vertical = 10.dp))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(I18n.s(R.string.close)) } }
    )
}

/** ⏰ رسالة مجدولة: بتتبعت في الوقت اللي تختاره حتى لو التطبيق اتقفل */
@Composable
fun ScheduleMessageAction(onSchedule: (text: String, delayMs: Long) -> Unit) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }) { Text("⏰", fontSize = 18.sp) }
    if (open) ScheduleMessageDialog(onSchedule) { open = false }
}

/** نافذة جدولة الرسالة لوحدها، عشان تتفتح من قايمة ⋮ كمان */
@Composable
fun ScheduleMessageDialog(onSchedule: (text: String, delayMs: Long) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    run {
        fun pick(ms: Long) {
            if (text.isBlank()) return
            onSchedule(text.trim(), ms)
            android.widget.Toast.makeText(ctx, I18n.s(R.string.message_scheduled), android.widget.Toast.LENGTH_SHORT).show()
            onDismiss()
        }
        fun tomorrow9(): Long {
            val c = java.util.Calendar.getInstance()
            c.add(java.util.Calendar.DAY_OF_YEAR, 1); c.set(java.util.Calendar.HOUR_OF_DAY, 9); c.set(java.util.Calendar.MINUTE, 0)
            return c.timeInMillis - System.currentTimeMillis()
        }
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(I18n.s(R.string.schedule_message)) },
            text = {
                Column {
                    OutlinedTextField(value = text, onValueChange = { text = it }, placeholder = { Text(I18n.s(R.string.type_message_2)) })
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = { pick(15 * 60_000L) }) { Text(I18n.s(R.string.in_15_minutes)) }
                    TextButton(onClick = { pick(60 * 60_000L) }) { Text(I18n.s(R.string.in_1_hour)) }
                    TextButton(onClick = { pick(3 * 60 * 60_000L) }) { Text(I18n.s(R.string.in_3_hours)) }
                    TextButton(onClick = { pick(tomorrow9()) }) { Text(I18n.s(R.string.tomorrow_9_am)) }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = onDismiss) { Text(I18n.s(R.string.cancel)) } }
        )
    }
}


/** نص مختصر للرد على رسالة: الملصق بيتكتب "ملصق" مش اسم الملف. */
fun replyPreviewText(t: String): String =
    if (t.startsWith("sticker") && t.contains('.')) I18n.s(R.string.sticker) else t


/**
 * «احفظ الستيكر» لملصق وصلك: بيتحفظ في ستيكراتك الخاصة على تليفونك، ويفضل زي ما هو —
 * صورة صورة، وفيديو فيديو (مش بيتحول لصورة ثابتة). نفس البايتات اللي على السيرفر،
 * فمفيش نسخة تانية بتترفع، ومفيش حاجة بتتنشر في المكتبة العامة.
 */
fun addStickerAction(ctx: android.content.Context, url: String, name: String): () -> Unit = {
    val video = isVideoSticker(url, name)
    com.creatix.chatapp.data.StickerStore.add(ctx, com.creatix.chatapp.data.Sticker(
        id = "rx_" + Math.abs(url.hashCode()),
        url = url,
        isVideo = video,
        // ملصق الفيديو بيتحفظ بصوته: الرسالة نفسها مش بتسجل لو فيه صوت،
        // فبنخليه مفعّل للفيديو (الفيديو الساكت مش هيتأثر) بدل ما نسلبه صوته.
        hasSound = video
    ))
    android.widget.Toast.makeText(ctx, I18n.s(R.string.saved_stickers), android.widget.Toast.LENGTH_SHORT).show()
}

/** صف في البوتوم شيت: أيقونة + اسم، بنفس المقاس في كل القوايم */
@Composable
fun SheetMenuItem(icon: Int, label: String, danger: Boolean = false, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = androidx.compose.ui.res.painterResource(icon),
            contentDescription = null,
            tint = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(14.dp))
        Text(
            label,
            fontSize = 15.sp,
            color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
        )
    }
}
