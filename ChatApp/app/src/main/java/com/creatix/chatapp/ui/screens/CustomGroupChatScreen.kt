package com.creatix.chatapp.ui.screens

import com.creatix.chatapp.ui.components.TipIconButton
import com.creatix.chatapp.R
import androidx.compose.ui.res.painterResource
import com.creatix.chatapp.util.friendlyError

import androidx.compose.ui.zIndex
import androidx.compose.runtime.DisposableEffect
import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.filled.Call
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.creatix.chatapp.data.StickerStore
import coil.compose.AsyncImage
import com.creatix.chatapp.data.ChatGroup
import com.creatix.chatapp.data.GroupMessage
import com.creatix.chatapp.ui.theme.ChatAppBrandGradient
import com.creatix.chatapp.ui.theme.ChatAppSentBubbleGradient
import com.creatix.chatapp.viewmodel.AuthViewModel
import com.creatix.chatapp.viewmodel.ChatViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import com.creatix.chatapp.ui.theme.onReceivedBubble
import com.creatix.chatapp.ui.theme.onSentBubble
import com.creatix.chatapp.ui.theme.bubbleReceived
import com.creatix.chatapp.i18n.I18n

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
fun CustomGroupChatScreen(
    authViewModel: AuthViewModel,
    chatViewModel: ChatViewModel,
    group: ChatGroup,
    onBack: () -> Unit,
    onOpenGroupInfo: () -> Unit = {},
    onOpenGroupPhoto: () -> Unit = {},
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    val myUid = authViewModel.currentUid ?: return
    val context = LocalContext.current
    LaunchedEffect(myUid) { chatViewModel.loadQuickReactionEmojis(myUid) }
    val quickEmojis by chatViewModel.quickReactionEmojis.collectAsState()
    val myName by chatViewModel.myDisplayName.collectAsState()
    var showGroupCallPicker by remember { mutableStateOf(false) }
    val groupCallScope = rememberCoroutineScope()
    // اختيار أعضاء المكالمة الجماعية (قايمة كاملة بصور وأسماء) ثم بدء المكالمة
    if (showGroupCallPicker) {
        val memberUsers = chatViewModel.users.collectAsState().value.filter { it.uid in group.memberIds && it.uid != myUid }
        PeoplePickerSheet(
            title = I18n.s(R.string.group_call),
            people = memberUsers,
            searchable = true,
            multiSelect = true,
            confirmLabel = I18n.s(R.string.call_2),
            header = I18n.s(R.string.pick_who_want_in_call_up, com.creatix.chatapp.call.GroupCall.MAX_PARTICIPANTS - 1),
            onConfirm = { picked ->
                showGroupCallPicker = false
                val names = memberUsers.filter { it.uid in picked }.associate {
                    it.uid to it.displayName.ifBlank { it.username.ifBlank { it.email } }
                }
                groupCallScope.launch {
                    com.creatix.chatapp.call.GroupCall.start(
                        context = context,
                        memberUids = picked,
                        memberNames = names,
                        video = false,
                        myName = myName
                    )
                    context.startActivity(com.creatix.chatapp.call.CallActivity.incomingIntent(context))
                }
            },
            onClose = { showGroupCallPicker = false }
        )
    }

    LaunchedEffect(myUid) { chatViewModel.loadMyDisplayName(myUid) }

    val messages by chatViewModel.customGroupMessages.collectAsState()
    val chatTools = rememberChatTools("group:${group.id}")
    DisposableEffect(chatTools) {
        ActiveChatTools.tools = chatTools
        com.creatix.chatapp.ui.AppForeground.setActive("group:${group.id}")
        onDispose {
            if (ActiveChatTools.tools === chatTools) ActiveChatTools.tools = null
            com.creatix.chatapp.ui.AppForeground.clearActive("group:${group.id}")
        }
    }
    val shownMessages = chatTools.apply(messages, { it.id }, { it.text }, { it.timestamp })
    chatTools.pins = group.pins
    chatTools.disappearMs = group.disappearMs
    chatTools.disappearSince = group.disappearSince
    chatTools.onSetDisappear = { ms ->
        com.google.firebase.firestore.FirebaseFirestore.getInstance().collection("custom_groups").document(group.id)
            .update(mapOf("disappearMs" to ms, "disappearSince" to System.currentTimeMillis()))
    }
    chatTools.onPinMessage = { id ->
        messages.firstOrNull { it.id == id }?.let { m ->
            val np = (group.pins.filter { it["id"] != id } + mapOf("id" to id, "text" to m.text.ifBlank { I18n.s(R.string.attachment_2) }.take(80), "by" to myUid)).takeLast(3)
            com.google.firebase.firestore.FirebaseFirestore.getInstance().collection("custom_groups").document(group.id).update("pins", np)
        }
    }
    chatTools.onUnpin = { id ->
        com.google.firebase.firestore.FirebaseFirestore.getInstance().collection("custom_groups").document(group.id)
            .update("pins", group.pins.filter { it["id"] != id })
    }

    val typingNames by chatViewModel.customGroupTypingNames.collectAsState()
    val allUsers by chatViewModel.users.collectAsState()
    val myCustomGroups by chatViewModel.myCustomGroups.collectAsState()
    val draftCtx = androidx.compose.ui.platform.LocalContext.current
    var text by remember { mutableStateOf(com.creatix.chatapp.util.ChatFlags.draft(draftCtx, "group:${group.id}")) }
    var tfv by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue("")) }
    var composerFocused by remember { mutableStateOf(false) }
    LaunchedEffect(text) { if (tfv.text != text) tfv = androidx.compose.ui.text.input.TextFieldValue(text, androidx.compose.ui.text.TextRange(text.length)) }
    var editingMessage by remember { mutableStateOf<GroupMessage?>(null) }
    LaunchedEffect(text) { if (editingMessage == null) com.creatix.chatapp.util.ChatFlags.setDraft(draftCtx, "group:${group.id}", text) }
    var forwardTarget by remember { mutableStateOf<GroupMessage?>(null) }
    var deleteTarget by remember { mutableStateOf<GroupMessage?>(null) }
    var viewingImageUrl by remember { mutableStateOf<String?>(null) }
    var viewingVideoUrl by remember { mutableStateOf<String?>(null) }
    var viewingDocumentFile by remember { mutableStateOf<java.io.File?>(null) }
    var viewingDocument by remember { mutableStateOf<Pair<String, String>?>(null) }
    val listState = rememberLazyListState()
    val pinScope = rememberCoroutineScope()
    chatTools.scrollTo = { id ->
        val i = shownMessages.indexOfFirst { it.id == id }
        if (i >= 0) pinScope.launch { listState.animateScrollToItem(i) }
    }
    val coroutineScope = rememberCoroutineScope()
    val clipboardManager = LocalClipboardManager.current

    // ---- حالة قائمة الإرفاق وتسجيل الصوت ----
    var showAttachmentMenu by remember { mutableStateOf(false) }
    val shareLocation = rememberLocationSharer { t -> chatViewModel.sendCustomGroupMessage(context, group.id, myUid, myName, t) }
    var isRecordingAudio by remember { mutableStateOf(false) }
    var uploadError by remember { mutableStateOf<String?>(null) }
    var uploadingCount by remember { mutableStateOf(0) }
    var mediaRecorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var audioFile by remember { mutableStateOf<File?>(null) }

    // ---- الملصقات ----
    var showStickerTray by remember { mutableStateOf(false) }
    var showStickerMaker by remember { mutableStateOf(false) }
    var stickers by remember { mutableStateOf(StickerStore.load(context)) }

    // بيرفع الملف على Cloudflare وبيبعت الرسالة لجروب الأصدقاء، وبيظهر رسالة خطأ لو فشل (كل ملف كرسالة مستقلة)
    fun sendNow(bytes: ByteArray, fileName: String, mimeType: String, fileType: String) {
        uploadingCount++
        coroutineScope.launch {
            try {
                chatViewModel.queueAttachment(
                    context, "custom", group.id, myUid, "", myName,
                    bytes, fileName, mimeType, fileType
                )
            } catch (e: Exception) {
                uploadError = friendlyError(e, I18n.s(R.string.couldnt_prepare_file))
            } finally {
                uploadingCount--
            }
        }
    }
    // الصور والفيديوهات بتعدي على شاشة التعديل الأول (قص/رسم/كتابة/قص مدة)، والباقي بيتبعت على طول
    val editQueue = remember { mutableStateListOf<PendingEdit>() }
    fun uploadAndSend(bytes: ByteArray, fileName: String, mimeType: String, fileType: String) {
        if ((fileType == "image" && !mimeType.endsWith("gif")) || fileType == "video") {
            editQueue.add(PendingEdit(bytes, fileName, mimeType, fileType))
        } else sendNow(bytes, fileName, mimeType, fileType)
    }



    suspend fun readAndUploadDocument(uri: Uri) {
        val bytes = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.readBytes() }
        if (bytes == null) { uploadError = I18n.s(R.string.couldnt_read_one_files); return }
        var name = "document"
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) name = cursor.getString(idx) ?: name
        }
        val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
        // نحدد نوع المرفق الفعلي من الـ mime بدل ما نثبته "document" دايمًا
        val fileType = when {
            mime.startsWith("audio") -> "audio"
            mime.startsWith("image") -> "image"
            mime.startsWith("video") -> "video"
            else -> "document"
        }
        uploadAndSend(bytes, name, mime, fileType)
    }

    suspend fun readAndUploadMedia(uri: Uri) {
        val bytes = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.readBytes() }
        if (bytes == null) { uploadError = I18n.s(R.string.couldnt_read_one_files); return }
        val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
        val kind = if (mime.startsWith("video")) "video" else "image"
        uploadAndSend(bytes, "$kind.${mime.substringAfterLast('/')}", mime, kind)
    }

    // لواتشر اختيار مستندات (بيدعم اختيار أكتر من ملف مرة واحدة)
    val pickDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            uris.forEach { uri -> readAndUploadDocument(uri) }
        }
    }

    // لواتشر اختيار صور أو فيديوهات من المعرض (بيدعم اختيار أكتر من ملف مرة واحدة)
    // فيديو نوت: تسجيل فيديو قصير (لحد 60 ثانية) بالكاميرا وبعدين بيتبعت زي أي فيديو
    val vnFile = remember { File(context.cacheDir, "videonote.mp4") }
    val vnLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == android.app.Activity.RESULT_OK && vnFile.exists() && vnFile.length() > 0) {
            coroutineScope.launch {
                val b = withContext(Dispatchers.IO) { vnFile.readBytes().also { vnFile.delete() } }
                uploadAndSend(b, "video.mp4", "video/mp4", "video")
            }
        }
    }
    fun startVideoNote() {
        vnFile.delete()
        val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".fileprovider", vnFile)
        val i = android.content.Intent(android.provider.MediaStore.ACTION_VIDEO_CAPTURE)
            .putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri)
            .putExtra(android.provider.MediaStore.EXTRA_DURATION_LIMIT, 60)
            .addFlags(android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION or android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { vnLauncher.launch(i) } catch (e: Exception) { uploadError = I18n.s(R.string.couldnt_open_camera) }
    }
    val vnPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) startVideoNote() }

    val pickMediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            uris.forEach { uri -> readAndUploadMedia(uri) }
        }
    }

    // لواتشر تسجيل الصوت (طلب الإذن)
    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val file = File(context.cacheDir, "voice_${System.currentTimeMillis()}.m4a")
            val recorder = MediaRecorder().apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(48000)
                setAudioSamplingRate(44100)
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
            mediaRecorder = recorder
            audioFile = file
            isRecordingAudio = true
        }
    }

    LaunchedEffect(group.id) {
        chatViewModel.loadCustomGroupMessages(group.id)
        chatViewModel.markCustomGroupAsRead(group.id, myUid)
        chatViewModel.observeCustomGroupTyping(group.id, myUid)
    }

    DisposableEffect(group.id) {
        onDispose {
            chatViewModel.setCustomGroupTyping(group.id, myUid, myName, false)
            chatViewModel.markCustomGroupAsRead(group.id, myUid)
        }
    }

    LaunchedEffect(text, myName) {
        if (text.isNotEmpty()) {
            chatViewModel.setCustomGroupTyping(group.id, myUid, myName, true)
            delay(2000)
            chatViewModel.setCustomGroupTyping(group.id, myUid, myName, false)
        }
    }

    com.creatix.chatapp.ui.AutoScrollToBottom(listState, messages.size)

    Scaffold(
        containerColor = com.creatix.chatapp.ui.theme.chatWallpaperColor(MaterialTheme.colorScheme.background),
        topBar = {
            Box(modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)) {
                TopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable { onOpenGroupInfo() }
                        ) {
                            GroupAvatarWithInfoBadge(
                                group = group,
                                sharedTransitionScope = sharedTransitionScope,
                                animatedVisibilityScope = animatedVisibilityScope,
                                onOpenPhoto = onOpenGroupPhoto,
                                onOpenInfo = onOpenGroupInfo
                            )
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(group.name, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
                                // عدد الأعضاء لصاحب الجروب بس
                                val myUid = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
                                if (group.isOwner(myUid)) {
                                    Text(
                                        com.creatix.chatapp.ui.memberCountLabel(group.memberIds.size),
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                    actions = {
                        TipIconButton(R.drawable.ic_app_phone, I18n.s(R.string.group_call), { showGroupCallPicker = true }, tint = MaterialTheme.colorScheme.onSurface)
                        ChatSearchAction(chatTools)
                        DisappearAction(chatTools, group.isAdmin(myUid))
                        ChatMenuAction(
                            onExport = { shownMessages.filter { !it.deleted }.joinToString("\n") { exportLine(it.timestamp, it.senderName, it.text, it.fileName) } },
                            onClear = { shownMessages.forEach { chatTools.hideForMe(it.id) } },
                            media = shownMessages.filter { !it.deleted }.map { MediaEntry(it.fileType, it.fileUrl, it.fileName, it.text) }
                        ,
                            muteKey = com.creatix.chatapp.util.MuteStore.groupKey("cg_${group.id}"),
                            wallpaperKey = "group:${group.id}")
                    },
                    navigationIcon = {
                        com.creatix.chatapp.ui.components.TipIconButton(
                            com.creatix.chatapp.R.drawable.ic_app_back,
                            I18n.s(R.string.back),
                            onBack
                        )
                    }
                )
            }
        },
        bottomBar = {
            Column(modifier = Modifier.fillMaxWidth().imePadding().navigationBarsPadding()) {
                val currentEdit = editingMessage
                if (currentEdit != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(I18n.s(R.string.edit_message), fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                            Text(
                                currentEdit.text,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TipIconButton(R.drawable.ic_app_close, I18n.s(R.string.cancel_edit), { editingMessage = null; text = "" }, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (uploadingCount > 0) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = I18n.s(R.string.uploading, uploadingCount, if (uploadingCount == 1) I18n.s(R.string.file) else I18n.s(R.string.files)),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TipIconButton(R.drawable.ic_app_emoji, I18n.s(R.string.stickers), { showStickerTray = true }, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    TipIconButton(R.drawable.ic_app_attach, I18n.s(R.string.attach), { showAttachmentMenu = true }, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (isRecordingAudio) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(24.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(painterResource(R.drawable.ic_app_mic), contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.width(8.dp))
                            Text(I18n.s(R.string.recording_voice), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        Column(modifier = Modifier.weight(1f)) {
                        if (composerFocused) com.creatix.chatapp.ui.FormatToolbar(tfv) { tfv = it; text = it.text }
                        OutlinedTextField(
                            value = tfv,
                            onValueChange = { tfv = it; text = it.text },
                            modifier = Modifier.fillMaxWidth().onFocusChanged { composerFocused = it.isFocused },
                            placeholder = { Text(I18n.s(R.string.type_message_group)) },
                            shape = RoundedCornerShape(24.dp),
                            maxLines = 4,
                            colors = OutlinedTextFieldDefaults.colors(
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                unfocusedBorderColor = Color.Transparent,
                                focusedBorderColor = Color.Transparent
                            )
                        )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    val canSend = text.isNotBlank() && !(group.onlyAdminsSend && !group.isAdmin(myUid))
                    if (isRecordingAudio) {
                        // زرار إيقاف التسجيل وإرسال الصوت
                        IconButton(
                            onClick = {
                                try {
                                    mediaRecorder?.stop()
                                    mediaRecorder?.release()
                                } catch (e: Exception) { /* تجاهل لو التسجيل كان قصير جدًا */ }
                                mediaRecorder = null
                                isRecordingAudio = false
                                val file = audioFile
                                if (file != null && file.exists() && file.length() > 0) {
                                    uploadAndSend(file.readBytes(), file.name, "audio/mp4", "audio")
                                }
                                audioFile = null
                            },
                            modifier = Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(ChatAppSentBubbleGradient)
                        ) {
                            Icon(painterResource(R.drawable.ic_app_stop), contentDescription = I18n.s(R.string.stop_send), tint = MaterialTheme.colorScheme.onSentBubble)
                        }
                    } else if (!canSend) {
                        // زرار الميكروفون لما مفيش نص متكتوب
                        IconButton(
                            onClick = {
                                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                    val file = File(context.cacheDir, "voice_${System.currentTimeMillis()}.m4a")
                                    val recorder = MediaRecorder().apply {
                                        setAudioSource(MediaRecorder.AudioSource.MIC)
                                        setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                                        setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                                        setAudioEncodingBitRate(48000)
                                        setAudioSamplingRate(44100)
                                        setOutputFile(file.absolutePath)
                                        prepare()
                                        start()
                                    }
                                    mediaRecorder = recorder
                                    audioFile = file
                                    isRecordingAudio = true
                                } else {
                                    audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            },
                            modifier = Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(Brush.linearGradient(
                                    listOf(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.surfaceVariant)
                                ))
                        ) {
                            Icon(painterResource(R.drawable.ic_app_mic), contentDescription = I18n.s(R.string.record_voice), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        IconButton(
                            onClick = {
                                val currentlyEditing = editingMessage
                                if (currentlyEditing != null) {
                                    chatViewModel.editCustomGroupMessage(group.id, currentlyEditing.id, text)
                                    editingMessage = null
                                    text = ""
                                } else {
                                    chatViewModel.sendCustomGroupMessage(context, group.id, myUid, myName, text)
                                    text = ""
                                }
                                chatViewModel.setCustomGroupTyping(group.id, myUid, myName, false)
                            },
                            enabled = canSend,
                            modifier = Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(
                                    if (canSend) androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.onSurface)
                                    else Brush.linearGradient(
                                        listOf(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.surfaceVariant)
                                    )
                                )
                        ) {
                            Icon(painterResource(R.drawable.ic_app_send),
                                contentDescription = I18n.s(R.string.send),
                                tint = if (canSend) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            com.creatix.chatapp.ui.theme.ChatWallpaper(Modifier.matchParentSize(), "group:${group.id}")
            ChatToolsBar(chatTools, Modifier.align(Alignment.TopCenter).zIndex(1f))
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(top = chatTools.topInset.dp),
                modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(shownMessages, key = { it.id.ifBlank { it.timestamp.toString() } }) { message ->
                    CustomGroupMessageBubble(
                        message = message,
                        isMine = message.senderId == myUid,
                        myUid = myUid,
                        onCopy = { clipboardManager.setText(AnnotatedString(message.text)) },
                        onForward = { forwardTarget = message },
                        onEdit = {
                            editingMessage = message
                            text = message.text
                        },
                        onDelete = { deleteTarget = message },
                        onReact = { emoji ->
                            chatViewModel.toggleCustomGroupReaction(group.id, message, myUid, emoji)
                            chatViewModel.recordEmojiUsage(myUid, emoji)
                        },
                        onOpenImage = { url -> viewingImageUrl = url },
                        onOpenVideo = { url -> viewingVideoUrl = url },
                        onOpenDocument = { url, name -> if (url.startsWith("/")) viewingDocumentFile = java.io.File(url) else viewingDocument = url to name },
                        quickEmojis = quickEmojis
                    )
                }
            }

            com.creatix.chatapp.ui.ScrollToBottomButton(listState, Modifier.align(Alignment.BottomEnd).padding(bottom = 22.dp))

            val typingText = when (typingNames.size) {
                0 -> null
                1 -> I18n.s(R.string.typing_3, typingNames[0])
                else -> I18n.s(R.string.typing_4, typingNames.joinToString(I18n.s(R.string.list_separator)))
            }
            if (typingText != null) {
                Text(
                    text = typingText,
                    fontSize = 11.sp,
                    fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 4.dp)
                )
            }
        }
    }

    val currentForward = forwardTarget
    if (currentForward != null) {
        // الملصق بيتبعت ملصق زي ما هو (نفس الملف والنوع)، مش اسم الملف كنص
        val fwdSticker = currentForward.fileType == "sticker" && currentForward.fileUrl.isNotBlank()
        val fwdText = if (fwdSticker) currentForward.fileName else currentForward.text
        val fwdUrl = if (fwdSticker) currentForward.fileUrl else ""
        val fwdName = if (fwdSticker) currentForward.fileName else ""
        val fwdType = if (fwdSticker) "sticker" else ""
        ForwardDialog(
            users = allUsers,
            groups = myCustomGroups.filter { it.id != group.id },
            onDismiss = { forwardTarget = null },
            onForwardToGlobalGroup = {
                chatViewModel.sendGroupMessage(context, myUid, myName, fwdText, forwarded = true, fileUrl = fwdUrl, fileName = fwdName, fileType = fwdType)
                forwardTarget = null
            },
            onForwardToGroup = { targetGroup ->
                chatViewModel.sendCustomGroupMessage(context, targetGroup.id, myUid, myName, fwdText, forwarded = true, fileUrl = fwdUrl, fileName = fwdName, fileType = fwdType)
                forwardTarget = null
            },
            onForwardToUser = { user ->
                chatViewModel.sendMessage(
                    context = context,
                    senderId = myUid,
                    receiverId = user.uid,
                    text = fwdText,
                    forwarded = true,
                    fileUrl = fwdUrl,
                    fileName = fwdName,
                    fileType = fwdType
                )
                forwardTarget = null
            }
        )
    }

    val currentDelete = deleteTarget
    if (currentDelete != null) {
        DeleteMessageConfirmDialog(
            onDismiss = { deleteTarget = null },
            onConfirm = { chatViewModel.deleteCustomGroupMessage(group.id, currentDelete.id) }
        )
    }

    // ---- قائمة الإرفاق ----
    if (showAttachmentMenu) {
        AttachmentMenu(
            onDismiss = { showAttachmentMenu = false },
            onSelect = { type ->
                when (type) {
                    AttachmentType.DOCUMENT -> pickDocumentLauncher.launch("*/*")
                    AttachmentType.MEDIA -> pickMediaLauncher.launch(
                        androidx.activity.result.PickVisualMediaRequest(
                            ActivityResultContracts.PickVisualMedia.ImageAndVideo
                        )
                    )
                    AttachmentType.AUDIO -> {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                            val file = File(context.cacheDir, "voice_${System.currentTimeMillis()}.m4a")
                            val recorder = MediaRecorder().apply {
                                setAudioSource(MediaRecorder.AudioSource.MIC)
                                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                                setAudioEncodingBitRate(48000)
                                setAudioSamplingRate(44100)
                                setOutputFile(file.absolutePath)
                                prepare()
                                start()
                            }
                            mediaRecorder = recorder
                            audioFile = file
                            isRecordingAudio = true
                        } else {
                            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }
                    AttachmentType.VIDEO_NOTE -> {
                        if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) startVideoNote()
                        else vnPermLauncher.launch(android.Manifest.permission.CAMERA)
                    }
                    AttachmentType.LIVE_LOCATION -> android.widget.Toast.makeText(context, I18n.s(R.string.live_location_works_in_private_chats_only), android.widget.Toast.LENGTH_SHORT).show()
                    AttachmentType.LOCATION -> shareLocation()
                    else -> { /* مش مدعوم هنا (كاميرا/جهة اتصال/استطلاع/مناسبة/ملصق) */ }
                }
            }
        )
    }

    val currentUploadError = uploadError
    if (currentUploadError != null) {
        AlertDialog(
            onDismissRequest = { uploadError = null },
            confirmButton = { TextButton(onClick = { uploadError = null }) { Text(I18n.s(R.string.ok)) } },
            title = { Text(I18n.s(R.string.something_went_wrong)) },
            text = { Text(currentUploadError) }
        )
    }


    MediaEditHost(editQueue) { b, n, m, ty -> sendNow(b, n, m, ty) }

    if (showStickerTray) {
        StickerTray(
            stickers = stickers,
            onPick = { st ->
                showStickerTray = false
                coroutineScope.launch {
                    try {
                        if (st.url.isBlank() && st.localPath.isNotBlank()) {
                            val sb = withContext(Dispatchers.IO) { java.io.File(st.localPath).readBytes() }
                            chatViewModel.queueAttachment(
                                context, "custom", group.id, myUid, "", myName, sb,
                                if (st.isVideo) "sticker.mp4" else "sticker.png",
                                if (st.isVideo) "video/mp4" else "image/png", "sticker"
                            )
                            return@launch
                        }
                        val url = StickerStore.ensureUrl(context, st) { b, n, m -> chatViewModel.uploadFile(context, b, n, m) }
                    chatViewModel.sendCustomGroupMessage(
                        context, group.id, myUid, myName, "",
                        fileUrl = url,
                        fileName = if (st.isVideo) "sticker.mp4" else "sticker.png",
                        fileType = "sticker"
                    )
                    } catch (e: Throwable) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        uploadError = friendlyError(e, I18n.s(R.string.couldnt_send_sticker))
                    }
                }
            },
            onNew = { showStickerTray = false; showStickerMaker = true },
            onDelete = { st -> StickerStore.remove(context, st.id); stickers = StickerStore.load(context) },
            onClose = { showStickerTray = false }
        )
    }
    if (showStickerMaker) {
        StickerMakerScreen(
            onClose = { showStickerMaker = false },
            onSaved = {
                stickers = StickerStore.load(context)
                showStickerMaker = false
                showStickerTray = true
            }
        )
    }
    val currentViewingImage = viewingImageUrl
    if (currentViewingImage != null) {
        ImageViewerDialog(url = currentViewingImage, onDismiss = { viewingImageUrl = null }, noCache = currentViewingImage?.contains("_once_") == true)
    }
    val currentViewingVideo = viewingVideoUrl
    if (currentViewingVideo != null) {
        VideoPlayerDialog(url = currentViewingVideo, onDismiss = { viewingVideoUrl = null })
    }
    val currentDocumentFile = viewingDocumentFile
    if (currentDocumentFile != null) {
        com.creatix.chatapp.ui.media.InAppDocumentDialog(
            file = currentDocumentFile,
            fileName = currentDocumentFile.name,
            onDismiss = { viewingDocumentFile = null }
        )
    }
    val currentViewingDocument = viewingDocument
    if (currentViewingDocument != null) {
        DocumentViewerDialog(
            url = currentViewingDocument.first,
            fileName = currentViewingDocument.second,
            onDismiss = { viewingDocument = null }
        )
    }
}

/**
 * صورة بروفايل الجروب في شريط العنوان: بتدوس عليها تتكبر (زي البروفايل العادي)،
 * وفوقيها دايرة صغيرة فيها حرف i بتفتح شاشة معلومات الجروب.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun GroupAvatarWithInfoBadge(
    group: ChatGroup,
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
    onOpenPhoto: () -> Unit,
    onOpenInfo: () -> Unit
) {
    Box(modifier = Modifier.size(40.dp)) {
        val avatarModifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .align(Alignment.Center)

        @Composable
        fun AvatarImage(modifier: Modifier) {
            if (group.photoUrl.isNotBlank()) {
                AsyncImage(
                    model = group.photoUrl,
                    contentDescription = group.name,
                    contentScale = ContentScale.Crop,
                    modifier = modifier.clickable { onOpenPhoto() }
                )
            } else {
                Box(
                    modifier = modifier.background(com.creatix.chatapp.ui.theme.OnDark.copy(alpha = 0.25f)).clickable { onOpenInfo() },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        (group.name.firstOrNull() ?: '#').toString(),
                        color = com.creatix.chatapp.ui.theme.OnDark,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                }
            }
        }

        if (sharedTransitionScope != null && animatedVisibilityScope != null) {
            with(sharedTransitionScope) {
                AvatarImage(
                    avatarModifier.sharedElement(
                        state = rememberSharedContentState(key = "group-photo-${group.id}"),
                        animatedVisibilityScope = animatedVisibilityScope
                    )
                )
            }
        } else {
            AvatarImage(avatarModifier)
        }

        Box(
            modifier = Modifier
                .size(16.dp)
                .align(Alignment.TopEnd)
                .clip(CircleShape)
                .background(com.creatix.chatapp.ui.theme.OnDark)
                .clickable { onOpenInfo() },
            contentAlignment = Alignment.Center
        ) {
            Icon(painterResource(R.drawable.ic_app_shield),
                contentDescription = I18n.s(R.string.group_info),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(12.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CustomGroupMessageBubble(
    message: GroupMessage,
    isMine: Boolean,
    myUid: String = "",
    onCopy: () -> Unit = {},
    onForward: () -> Unit = {},
    onEdit: () -> Unit = {},
    onDelete: () -> Unit = {},
    onReact: (String) -> Unit = {},
    onOpenImage: (String) -> Unit = {},
    onOpenVideo: (String) -> Unit = {},
    onOpenDocument: (String, String) -> Unit = { _, _ -> },
    quickEmojis: List<String> = QUICK_REACTION_EMOJIS
) {
    if (message.fileType == "system") {
        Box(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
            Text(message.text, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val chatTools = ActiveChatTools.tools
    val isSelected = chatTools != null && message.id in chatTools.selected
    val isStarredMsg = chatTools != null && chatTools.isStarred(message.id)
    var menuExpanded by remember(message.id) { mutableStateOf(false) }
    var showFullEmojiPicker by remember(message.id) { mutableStateOf(false) }

    // لون فقاعة الطرف التاني زي واتساب: أبيض في الوضع الفاتح وأسود مزرق في الغامق
    // نفس معاملة الشات الفردي: في الوضع الغامق فقاعة الطرف التاني سودا بنص أبيض
    val darkTheme = androidx.compose.foundation.isSystemInDarkTheme()
    val incomingBubble = MaterialTheme.colorScheme.bubbleReceived
    val incomingText = MaterialTheme.colorScheme.onReceivedBubble
    val incomingSub = MaterialTheme.colorScheme.onReceivedBubble.copy(alpha = 0.8f)
    // أقصى عرض نسبة من الشاشة مش رقم ثابت، عشان مفيش فقاعة تخرج بره الشاشة
    val maxBubbleWidth = (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp * 0.80f)
        .coerceIn(180f, 320f).dp
    val bubbleShape = if (isMine) {
        RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 4.dp)
    } else {
        RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 4.dp, bottomEnd = 18.dp)
    }

    Column(
        modifier = Modifier.fillMaxWidth().background(if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else Color.Transparent),
        horizontalAlignment = if (isMine) Alignment.End else Alignment.Start
    ) {
        if (isStarredMsg) Icon(
            painter = androidx.compose.ui.res.painterResource(R.drawable.ic_app_star),
            contentDescription = I18n.s(R.string.favorite),
            modifier = Modifier.size(11.dp).padding(horizontal = 1.dp),
            tint = if (isMine) MaterialTheme.colorScheme.onSentBubble else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Box(
            modifier = Modifier
                .shadow(if (message.fileType == "sticker" && message.fileUrl.isNotBlank() && !message.deleted) 0.dp else if (isMine) 3.dp else 1.dp, bubbleShape, clip = false)
                .clip(bubbleShape)
                .background(
                    if (message.fileType == "sticker" && message.fileUrl.isNotBlank() && !message.deleted) androidx.compose.ui.graphics.SolidColor(Color.Transparent)
                    else if (isMine) ChatAppSentBubbleGradient
                    else androidx.compose.ui.graphics.SolidColor(incomingBubble)
                )
                .combinedClickable(
                    enabled = !message.deleted,
                    onClick = {
                        if (chatTools?.selectionOn == true) { chatTools.toggleSelect(message.id); return@combinedClickable }
                        when (message.fileType) {
                            "image", "sticker" -> if (message.fileUrl.isNotBlank()) {
                                if (message.fileType == "sticker") Unit
                                else onOpenImage(message.fileUrl)
                            }
                            "video" -> if (message.fileUrl.isNotBlank()) onOpenVideo(message.fileUrl)
                            "document" -> if (message.fileUrl.isNotBlank()) onOpenDocument(message.fileUrl, message.fileName)
                        }
                    },
                    onLongClick = { if (!message.deleted) menuExpanded = true }
                )
                .padding(horizontal = if (message.fileType == "sticker" && message.fileUrl.isNotBlank() && !message.deleted) 0.dp else 14.dp, vertical = if (message.fileType == "sticker" && message.fileUrl.isNotBlank() && !message.deleted) 0.dp else 9.dp)
                .widthIn(max = maxBubbleWidth)
        ) {
            MessageActionsMenu(
                expanded = menuExpanded,
                onDismiss = { menuExpanded = false },
                canEdit = isMine && message.text.isNotBlank(),
                canDelete = isMine,
                onCopy = onCopy,
                onForward = onForward,
                onEdit = onEdit,
                onDelete = onDelete,
                onReact = onReact,
                onAddSticker = if (message.fileType == "sticker" && message.fileUrl.isNotBlank()) addStickerAction(androidx.compose.ui.platform.LocalContext.current, message.fileUrl, message.fileName) else null,
                onMoreReactions = { showFullEmojiPicker = true },
                quickEmojis = quickEmojis,
                translateText = message.text,
                messageId = message.id,
                senderId = message.senderId,
                infoText = messageInfoText(message.timestamp, message.edited, null, isMine, message.reactions.size)
            )
            if (showFullEmojiPicker) {
                FullEmojiPickerDialog(
                    onDismiss = { showFullEmojiPicker = false },
                    onSelect = { emoji -> onReact(emoji) }
                )
            }
            if (message.deleted) {
                Text(
                    text = I18n.s(R.string.message_was_deleted),
                    fontStyle = FontStyle.Italic,
                    fontSize = 13.sp,
                    color = if (isMine) MaterialTheme.colorScheme.onSentBubble.copy(alpha = 0.8f) else incomingSub
                )
                return@Box
            }
            Column {
                if (!isMine) {
                    Text(
                        message.senderName,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (message.forwarded) {
                    Text(
                        text = I18n.s(R.string.forwarded),
                        fontSize = 11.sp,
                        fontStyle = FontStyle.Italic,
                        color = if (isMine) MaterialTheme.colorScheme.onSentBubble.copy(alpha = 0.8f) else incomingSub
                    )
                }
                if (message.fileUrl.isNotBlank()) {
                    when (message.fileType) {
                        "image", "sticker" -> {
                            val isSticker = message.fileType == "sticker"
                            if (isSticker && isVideoSticker(message.fileUrl, message.fileName)) {
                                LoopingVideoSticker(
                                    message.fileUrl,
                                    Modifier.size(150.dp).clip(RoundedCornerShape(12.dp))
                                )
                            } else {
                                AsyncImage(
                                    model = message.fileUrl,
                                    contentDescription = message.fileName,
                                    contentScale = if (isSticker) ContentScale.Fit else ContentScale.Crop,
                                    modifier = Modifier
                                        .widthIn(max = if (isSticker) 150.dp else 220.dp)
                                        .heightIn(max = if (isSticker) 150.dp else 220.dp)
                                        .clip(RoundedCornerShape(if (isSticker) 12.dp else 10.dp))
                                )
                            }
                            if (message.fileType == "image") Spacer(Modifier.height(4.dp))
                        }
                        "video" -> {
                            com.creatix.chatapp.ui.media.DownloadableMedia(
                                url = message.fileUrl,
                                fileName = message.fileName,
                                fileType = "video",
                                isMine = isMine
                            ) { f ->
                                com.creatix.chatapp.ui.media.VideoFirstFrame(file = f) {
                                    onOpenVideo(android.net.Uri.fromFile(f).toString())
                                }
                            }
                        }
                        "audio" -> {
                            com.creatix.chatapp.ui.media.DownloadableMedia(
                                url = message.fileUrl,
                                fileName = message.fileName,
                                fileType = "audio",
                                isMine = isMine
                            ) { f ->
                                AudioPlayerBubble(
                                    url = android.net.Uri.fromFile(f).toString(),
                                    isMine = isMine,
                                    fileName = message.fileName
                                )
                            }
                        }
                        "document" -> {
                            com.creatix.chatapp.ui.media.DownloadableMedia(
                                url = message.fileUrl,
                                fileName = message.fileName,
                                fileType = "document",
                                isMine = isMine
                            ) { f ->
                                Row(
                                    Modifier.clickable { onOpenDocument(f.absolutePath, message.fileName) },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = message.fileName.ifBlank { I18n.s(R.string.document) },
                                        fontSize = 13.sp,
                                        color = if (isMine) MaterialTheme.colorScheme.onSentBubble else incomingText
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        I18n.s(R.string.unlock),
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                        // أي نوع تاني (PDF / RAR / BIN / APK / ZIP ...): نفس الكارت بالظبط
                        else -> {
                            com.creatix.chatapp.ui.media.DownloadableMedia(
                                url = message.fileUrl,
                                fileName = message.fileName,
                                fileType = "file",
                                isMine = isMine
                            ) { f ->
                                Row(
                                    Modifier.clickable { onOpenDocument(f.absolutePath, message.fileName) },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = message.fileName.ifBlank { I18n.s(R.string.file) },
                                        fontSize = 13.sp,
                                        color = if (isMine) MaterialTheme.colorScheme.onSentBubble else incomingText
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        I18n.s(R.string.unlock),
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
                if (message.text.isNotBlank()) {
                    Text(
                        text = com.creatix.chatapp.ui.formatChat(message.text),
                        color = if (isMine) MaterialTheme.colorScheme.onSentBubble else incomingText,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                if (message.text.isNotBlank()) LinkPreviewCard(message.text, isMine)
                // سطر المعلومات زي واتساب: الوقت تحت في آخر الفقاعة
                val infoColor = if (isMine) MaterialTheme.colorScheme.onSentBubble.copy(alpha = 0.75f) else incomingSub
                Row(
                    modifier = Modifier.align(Alignment.End).padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (message.edited) {
                        Text(I18n.s(R.string.edited), fontSize = 10.sp, fontStyle = FontStyle.Italic, color = infoColor)
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(clockText(message.timestamp), fontSize = 10.sp, color = infoColor)
                }
            }
        }
        if (message.reactions.isNotEmpty()) {
            ReactionsChipsRow(
                reactions = message.reactions,
                myUid = myUid,
                onToggle = { emoji -> onReact(emoji) },
                modifier = Modifier
                    .offset(y = (-6).dp)
                    .shadow(1.dp, RoundedCornerShape(12.dp))
            )
        }
    }
}
