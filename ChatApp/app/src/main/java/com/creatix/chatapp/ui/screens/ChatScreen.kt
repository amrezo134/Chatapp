package com.creatix.chatapp.ui.screens

import com.creatix.chatapp.ui.components.TipIconButton
import com.creatix.chatapp.R
import androidx.compose.ui.res.painterResource
import com.creatix.chatapp.util.friendlyError

import androidx.compose.ui.zIndex
import androidx.compose.runtime.DisposableEffect
import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaRecorder
import android.net.Uri
import android.provider.ContactsContract
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Reply
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.creatix.chatapp.data.StickerStore
import coil.compose.AsyncImage
import com.creatix.chatapp.call.CallActivity
import com.creatix.chatapp.data.ChatUser
import com.creatix.chatapp.data.Message
import com.creatix.chatapp.data.chatIdFor
import com.creatix.chatapp.services.MyFirebaseMessagingService
import com.creatix.chatapp.ui.theme.ChatAppBrandGradient
import com.creatix.chatapp.ui.theme.ChatAppSentBubbleGradient
import com.creatix.chatapp.viewmodel.AuthViewModel
import com.creatix.chatapp.viewmodel.ChatViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Calendar
import kotlin.math.roundToInt
import com.creatix.chatapp.ui.theme.onReceivedBubble
import com.creatix.chatapp.ui.theme.onSentBubble
import com.creatix.chatapp.ui.theme.bubbleReceived
import com.creatix.chatapp.i18n.I18n

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
fun ChatScreen(
    authViewModel: AuthViewModel,
    chatViewModel: ChatViewModel,
    otherUser: ChatUser,
    onBack: () -> Unit,
    onOpenProfilePhoto: () -> Unit,
    openProfileOnStart: Boolean = false,
    onProfileRequestConsumed: () -> Unit = {},
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope
) {
    val myUid = authViewModel.currentUid ?: return
    val context = LocalContext.current
    LaunchedEffect(myUid) { chatViewModel.loadQuickReactionEmojis(myUid) }
    val quickEmojis by chatViewModel.quickReactionEmojis.collectAsState()
    val chatId = remember { chatIdFor(myUid, otherUser.uid) }
    val messages by chatViewModel.messages.collectAsState()
    val chatTools = rememberChatTools("chat:$chatId")
    DisposableEffect(chatTools) {
        ActiveChatTools.tools = chatTools
        com.creatix.chatapp.ui.AppForeground.setActive("chat:$chatId")
        onDispose {
            if (ActiveChatTools.tools === chatTools) ActiveChatTools.tools = null
            com.creatix.chatapp.ui.AppForeground.clearActive("chat:$chatId")
        }
    }
    chatTools.otherNoReceipts = otherUser.noReadReceipts
    // الحساب ده كان بيتعمل مع كل إعادة رسم (وكل حرف بيتكتب في الشات)، فبقى محفوظ ومربوط بالحاجات اللي بتغيّره فعلاً
    val shownMessages = remember(messages, chatTools.query, chatTools.starredOnly, chatTools.disappearMs, chatTools.disappearSince) {
        chatTools.apply(messages, { it.id }, { it.text }, { it.timestamp })
    }
    val pinScope = rememberCoroutineScope()
    DisposableEffect(chatId) {
        val ref = com.google.firebase.firestore.FirebaseFirestore.getInstance().collection("chats").document(chatId)
        val reg = ref.addSnapshotListener { d, _ ->
            @Suppress("UNCHECKED_CAST")
            chatTools.pins = (d?.get("pins") as? List<Map<String, String>>) ?: emptyList()
            chatTools.disappearMs = d?.getLong("disappearMs") ?: 0L
            chatTools.disappearSince = d?.getLong("disappearSince") ?: 0L
        }
        chatTools.onSetDisappear = { ms -> ref.update(mapOf("disappearMs" to ms, "disappearSince" to System.currentTimeMillis())) }
        chatTools.onPinMessage = { id ->
            messages.firstOrNull { it.id == id }?.let { m ->
                val np = (chatTools.pins.filter { it["id"] != id } + mapOf("id" to id, "text" to m.text.ifBlank { I18n.s(R.string.attachment_2) }.take(80), "by" to myUid)).takeLast(3)
                ref.update("pins", np)
            }
        }
        chatTools.onUnpin = { id -> ref.update("pins", chatTools.pins.filter { it["id"] != id }) }
        onDispose { reg.remove() }
    }

    val otherUserTyping by chatViewModel.otherUserTyping.collectAsState()
    val allUsers by chatViewModel.users.collectAsState()
    val myCustomGroups by chatViewModel.myCustomGroups.collectAsState()
    val myDisplayName by chatViewModel.myDisplayName.collectAsState()
    var text by remember { mutableStateOf(com.creatix.chatapp.util.ChatFlags.draft(context, "chat:$chatId")) }
    // المسودة بتفضل موجودة لو الشاشة اتلفّت أو التطبيق رجع من الخلفية
    var tfv by androidx.compose.runtime.saveable.rememberSaveable(
        stateSaver = androidx.compose.ui.text.input.TextFieldValue.Saver
    ) { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue("")) }
    var composerFocused by remember { mutableStateOf(false) }
    LaunchedEffect(text) { if (tfv.text != text) tfv = androidx.compose.ui.text.input.TextFieldValue(text, androidx.compose.ui.text.TextRange(text.length)) }
    var replyingTo by remember { mutableStateOf<Message?>(null) }
    var editingMessage by remember { mutableStateOf<Message?>(null) }
    // حفظ المسودة بعد ما يوقف عن الكتابة (قبل كده كان بيكتب على القرص مع كل حرف)
    LaunchedEffect(text) {
        if (editingMessage == null) {
            kotlinx.coroutines.delay(400)
            com.creatix.chatapp.util.ChatFlags.setDraft(context, "chat:$chatId", text)
        }
    }
    var forwardTarget by remember { mutableStateOf<Message?>(null) }
    var deleteTarget by remember { mutableStateOf<Message?>(null) }
    var viewingImageUrl by remember { mutableStateOf<String?>(null) }
    var viewingVideoUrl by remember { mutableStateOf<String?>(null) }
    var viewingDocument by remember { mutableStateOf<Pair<String, String>?>(null) }
    var viewingDocumentFile by remember { mutableStateOf<java.io.File?>(null) }
    val listState = rememberLazyListState()
    chatTools.scrollTo = { id ->
        val i = shownMessages.indexOfFirst { it.id == id }
        if (i >= 0) pinScope.launch { listState.animateScrollToItem(i) }
    }
    val openedAt = remember { System.currentTimeMillis() - 2000L }
    val coroutineScope = rememberCoroutineScope()
    val clipboardManager = LocalClipboardManager.current

    // ---- حالة قائمة الإرفاق والحوارات المرتبطة بيها ----
    var showAttachmentMenu by remember { mutableStateOf(false) }
    // الجدولة و"رسايل بتختفي" بقوا جوه قايمة ⋮ عشان شريط الأزرار يبقى فاضي للاسم والبحث على الشاشات الضيقة
    var showScheduleDialog by remember { mutableStateOf(false) }
    var showDisappearDialog by remember { mutableStateOf(false) }
    val startLive = rememberLiveLocationStarter { t -> chatViewModel.sendMessage(context = context, senderId = myUid, receiverId = otherUser.uid, text = t) }
    val shareLocation = rememberLocationSharer { t -> chatViewModel.sendMessage(context = context, senderId = myUid, receiverId = otherUser.uid, text = t) }
    var showPollDialog by remember { mutableStateOf(false) }
    var showEventDialog by remember { mutableStateOf(false) }
    var isRecordingAudio by remember { mutableStateOf(false) }
    var uploadError by remember { mutableStateOf<String?>(null) }
    var uploadingCount by remember { mutableStateOf(0) }
    var mediaRecorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var audioFile by remember { mutableStateOf<File?>(null) }

    // ---- الملصقات: صندوق محلي + صانع ملصقات ----
    var showStickerTray by remember { mutableStateOf(false) }
    var showStickerMaker by remember { mutableStateOf(false) }
    var stickers by remember { mutableStateOf(StickerStore.load(context)) }

    // بيرفع الملف على Cloudflare وبيبعت الرسالة، وبيظهر رسالة خطأ لو فشل (كل ملف بيتبعت كرسالة مستقلة)
    var pendingCaption by remember { mutableStateOf("") }
    // شاشة تأكيد الإرسال قبل ما أي ملف يتبعت: بتوريه اسمه وحجمه وعدد صفحاته وبيتكتب معاه شرح
    var pendingPreview by remember { mutableStateOf<PendingFilePreview?>(null) }
    suspend fun readPreview(uri: Uri): PendingFilePreview? {
        return withContext(Dispatchers.IO) {
            runCatching {
                var name = I18n.s(R.string.file)
                context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                    val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (i >= 0 && c.moveToFirst()) name = c.getString(i) ?: name
                }
                val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
                val size = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
                var pages = 0
                if (mime == "application/pdf" || name.endsWith(".pdf", true)) {
                    pages = runCatching {
                        context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                            android.graphics.pdf.PdfRenderer(pfd).use { it.pageCount }
                        } ?: 0
                    }.getOrDefault(0)
                }
                val type = when {
                    mime.startsWith("audio") -> "audio"
                    mime.startsWith("image") -> "image"
                    mime.startsWith("video") -> "video"
                    else -> "document"
                }
                PendingFilePreview(uri, name, mime, type, if (size < 0) 0 else size, pages)
            }.getOrNull()
        }
    }
    suspend fun sendPreviewed(pv: PendingFilePreview) {
        val bytes = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(pv.uri)?.readBytes() }
        if (bytes == null) { uploadError = I18n.s(R.string.couldnt_read_file); return }
        val cap = pendingCaption
        pendingCaption = ""
        uploadingCount++
        try {
            chatViewModel.queueAttachment(
                context, "private", "", myUid, otherUser.uid, "",
                bytes, pv.name, pv.mime, pv.type
            )
            if (cap.isNotBlank()) {
                chatViewModel.sendMessage(context = context, senderId = myUid, receiverId = otherUser.uid, text = cap)
            }
        } catch (e: Exception) {
            uploadError = friendlyError(e, I18n.s(R.string.couldnt_prepare_file))
        } finally {
            uploadingCount--
        }
    }

    fun sendNow(bytes: ByteArray, fileNameIn: String, mimeType: String, fileType: String) {
        val once = (chatTools.viewOnceNext || EditOnce.on) && fileType == "image"
        val fileName = if (once) "once_$fileNameIn" else fileNameIn
        if (once) { chatTools.viewOnceNext = false }
        EditOnce.on = false
        uploadingCount++
        coroutineScope.launch {
            try {
                chatViewModel.queueAttachment(
                    context, "private", "", myUid, otherUser.uid, "",
                    bytes, fileName, mimeType, fileType
                )
                if (pendingCaption.isNotBlank()) {
                    val cap = pendingCaption
                    pendingCaption = ""
                    chatViewModel.sendMessage(context = context, senderId = myUid, receiverId = otherUser.uid, text = cap)
                }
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



    // بيقرأ يوري واحد ويبعته كمرفق (بيتستخدم مع كل ملف في حالة الاختيار المتعدد)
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
        if (uris.size == 1) {
            coroutineScope.launch { pendingPreview = readPreview(uris.first()) }
        } else {
            coroutineScope.launch {
                uris.forEach { uri -> readAndUploadDocument(uri) }
            }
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
        // مفيش نافذة "تعليق على الصورة" منفصلة: كل صورة بتفتح المحرر، والتعليق بيتكتب
        // في شريط جوه المحرر نفسه مع زر الإرسال (زي الواتساب) — مسار واحد للإرسال
        coroutineScope.launch { uris.forEach { uri -> readAndUploadMedia(uri) } }
    }

    // لواتشر اختيار ملصق (صورة PNG)
    val pickStickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        coroutineScope.launch {
            val bytes = context.contentResolver.openInputStream(uri)?.readBytes()
            if (bytes == null) { uploadError = I18n.s(R.string.couldnt_read_sticker); return@launch }
            uploadAndSend(bytes, "sticker.png", "image/png", "sticker")
        }
    }

    // لواتشر الكاميرا (بيرجع Bitmap مباشرة، مش محتاج FileProvider)
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bitmap: Bitmap? ->
        bitmap ?: return@rememberLauncherForActivityResult
        val stream = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 85, stream)
        uploadAndSend(stream.toByteArray(), "camera.jpg", "image/jpeg", "image")
    }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) cameraLauncher.launch(null) }

    // لواتشر تسجيل الصوت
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

    // لواتشر اختيار جهة اتصال
    var pickContactLauncherRef by remember { mutableStateOf<androidx.activity.result.ActivityResultLauncher<Void?>?>(null) }
    val contactPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) pickContactLauncherRef?.launch(null) }
    val pickContactLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickContact()
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME)
                val hasPhoneIdx = cursor.getColumnIndex(ContactsContract.Contacts.HAS_PHONE_NUMBER)
                val contactId = cursor.getString(cursor.getColumnIndex(ContactsContract.Contacts._ID))
                val name = if (nameIdx >= 0) cursor.getString(nameIdx) else I18n.s(R.string.contact)
                var phone = ""
                if (hasPhoneIdx >= 0 && cursor.getInt(hasPhoneIdx) > 0) {
                    context.contentResolver.query(
                        ContactsContract.CommonDataKinds.Phone.CONTENT_URI, null,
                        "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
                        arrayOf(contactId), null
                    )?.use { phoneCursor ->
                        if (phoneCursor.moveToFirst()) {
                            val numIdx = phoneCursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                            if (numIdx >= 0) phone = phoneCursor.getString(numIdx) ?: ""
                        }
                    }
                }
                chatViewModel.sendContactMessage(context, myUid, otherUid = otherUser.uid, contactName = name, contactPhone = phone)
            }
        }
    }
    pickContactLauncherRef = pickContactLauncher

    LaunchedEffect(chatId) {
        chatViewModel.loadMessages(chatId, myUid, otherUser.uid)
        chatViewModel.observeTyping(chatId, otherUser.uid)
        MyFirebaseMessagingService.clearConversation(context, "chat:$chatId")
    }

    // مستمعات الشات بتتقفل لما نسيبه أو التطبيق يروح للخلفية، وبترجع لما نرجع (كانت بتفضل شغالة على الفاضي)
    var listenersStopped by remember(chatId) { mutableStateOf(false) }
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, chatId) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                    chatViewModel.stopMessages(); chatViewModel.stopTyping(); listenersStopped = true
                }
                androidx.lifecycle.Lifecycle.Event.ON_START -> {
                    if (listenersStopped) {
                        listenersStopped = false
                        chatViewModel.loadMessages(chatId, myUid, otherUser.uid)
                        chatViewModel.observeTyping(chatId, otherUser.uid)
                    }
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            chatViewModel.stopMessages()
            chatViewModel.stopTyping()
        }
    }

    LaunchedEffect(myUid) { chatViewModel.loadMyDisplayName(myUid) }

    DisposableEffect(chatId) {
        onDispose { chatViewModel.setTyping(chatId, myUid, false) }
    }

    // فتح المحادثة بيصفّر عدّاد المكالمات الفائتة ويشيل إشعارها
    LaunchedEffect(chatId) {
        com.creatix.chatapp.call.MissedCallNotifier.clear(context, otherUser.uid)
    }

    LaunchedEffect(text) {
        if (text.isNotEmpty()) {
            chatViewModel.setTyping(chatId, myUid, true)
            delay(2000)
            chatViewModel.setTyping(chatId, myUid, false)
        }
    }

    com.creatix.chatapp.ui.AutoScrollToBottom(listState, messages.size)

    // حالة الطرف التاني بتيجي من نبضات الأجهزة في RTDB، مش من علم "online" القديم في Firestore
    // (العلم ده كان بيفضل true للأبد لو التطبيق اتقفل بالعافية أو التليفون اتطفي)
    val presenceFlow = remember(otherUser.uid) { chatViewModel.presenceOf(otherUser.uid) }
    val livePresence by presenceFlow.collectAsState(
        initial = com.creatix.chatapp.repository.PresenceRepository.Presence(online = false, lastSeen = 0L)
    )

    // سطر آخر ظهور تحت الاسم: متصل الآن / آخر ظهور ... / فاضي لو الطرف مخبّي حالته
    fun headerLastSeen(u: ChatUser): String = when {
        // المستخدم قافل عرض آخر ظهور: مايشوفش آخر ظهور حد، ومحدش يشوف آخر ظهوره
        !com.creatix.chatapp.util.LookPrefs.showLastSeen -> ""
        u.hideLastSeen || u.hideOnline -> ""
        livePresence.online -> I18n.s(R.string.online)
        livePresence.lastSeen > 0L -> I18n.s(R.string.last_seen) + chatTimeLabel(livePresence.lastSeen)
        u.lastSeen > 0L -> I18n.s(R.string.last_seen) + chatTimeLabel(u.lastSeen)
        else -> ""
    }

    // بروفايل جهة الاتصال: بيتفتح من الضغط على الاسم في الهيدر
    var showContactProfile by remember { mutableStateOf(openProfileOnStart) }
    LaunchedEffect(Unit) { if (openProfileOnStart) onProfileRequestConsumed() }
    // نفس معاينة الصورة بتاعة قايمة الشات، بس من صورة البروفايل اللي فوق في هيدر الشات
    var showAvatarPreview by remember { mutableStateOf(false) }
    // صورة بملء الشاشة على طول (من صفحة المعلومات)
    var showFullPhoto by remember { mutableStateOf(false) }
    // الحظر والإبلاغ من بروفايل جهة الاتصال
    val socialVm = androidx.lifecycle.viewmodel.compose.viewModel<com.creatix.chatapp.viewmodel.SocialViewModel>()
    var showReportReasons by remember { mutableStateOf(false) }
    if (showContactProfile) {
        val lastSeenText = headerLastSeen(otherUser)
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { showContactProfile = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            ContactProfileContent(
                user = otherUser,
                lastSeenText = lastSeenText,
                media = shownMessages.filter { !it.deleted && (it.fileType == "image" || it.fileType == "video") }
                    .map { MediaEntry(it.fileType, it.fileUrl, it.fileName, it.text) }
                    .reversed(),
                muted = com.creatix.chatapp.util.MuteStore.isMuted(
                    context, com.creatix.chatapp.util.MuteStore.userKey(otherUser.uid)
                ),
                onToggleMute = { muted ->
                    com.creatix.chatapp.util.MuteStore.setMuted(
                        context, com.creatix.chatapp.util.MuteStore.userKey(otherUser.uid), muted
                    )
                },
                onOpenAllMedia = { showContactProfile = false },
                onOpenPhoto = { showContactProfile = false; showFullPhoto = true },
                onMessage = { showContactProfile = false },
                onCall = { showContactProfile = false; startCall(context, otherUser, video = false) },
                onVideoCall = { showContactProfile = false; startCall(context, otherUser, video = true) },
                onSearch = { showContactProfile = false; chatTools.searching = true },
                onClearChat = { showContactProfile = false; shownMessages.forEach { chatTools.hideForMe(it.id) } },
                onBlock = {
                    showContactProfile = false
                    if (myUid.isNotBlank()) socialVm.block(myUid, otherUser.uid, otherUser.displayName)
                },
                onReport = { showContactProfile = false; showReportReasons = true },
                onBack = { showContactProfile = false }
            )
        }
    }

    if (showReportReasons) {
        val reasons = listOf(I18n.s(R.string.spam), I18n.s(R.string.abuse_threats), I18n.s(R.string.impersonation), I18n.s(R.string.inappropriate_content), I18n.s(R.string.another_reason))
        AlertDialog(
            onDismissRequest = { showReportReasons = false },
            title = { Text(I18n.s(R.string.report_user)) },
            text = {
                Column {
                    reasons.forEach { r ->
                        TextButton(onClick = {
                            if (myUid.isNotBlank()) socialVm.report(myUid, otherUser.uid, r)
                            showReportReasons = false
                        }) { Text(r) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showReportReasons = false }) { Text(I18n.s(R.string.cancel)) } }
        )
    }

    if (showAvatarPreview) {
        com.creatix.chatapp.ui.screens.AvatarPreviewOverlay(
            name = otherUser.displayName.ifBlank { otherUser.username.ifBlank { otherUser.email } },
            photoUrl = otherUser.photoUrl,
            isGroup = false,
            onDismiss = { showAvatarPreview = false },
            onMessage = { showAvatarPreview = false },
            onVoiceCall = { startCall(context, otherUser, false) },
            onVideoCall = { startCall(context, otherUser, true) },
            onInfo = { showAvatarPreview = false; showContactProfile = true }
        )
    }
    // من صفحة معلومات جهة الاتصال: الضغط على الصورة بيفتحها بملء الشاشة على طول
    if (showFullPhoto) {
        com.creatix.chatapp.ui.screens.AvatarPreviewOverlay(
            name = otherUser.displayName.ifBlank { otherUser.username.ifBlank { otherUser.email } },
            photoUrl = otherUser.photoUrl,
            isGroup = false,
            startExpanded = true,
            onDismiss = { showFullPhoto = false }
        )
    }

    pendingPreview?.let { pv ->
        FileSendPreviewScreen(
            fileName = pv.name,
            sizeBytes = pv.size,
            pageCount = pv.pages,
            onBack = { pendingPreview = null },
            onSend = { caption ->
                pendingPreview = null
                pendingCaption = caption
                coroutineScope.launch { sendPreviewed(pv) }
            }
        )
        return
    }

    Scaffold(
        containerColor = com.creatix.chatapp.ui.theme.chatWallpaperColor(MaterialTheme.colorScheme.background),
        topBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                    title = {
                        // لازم الاسم يفضل ظاهر: الصورة عرضها ثابت والكلام بياخد الباقي وبيتقطع بنقط،
                        // بدل ما الشريط يزحم العنوان لصفر عرض ويطلع شريط مقطوع مكان الاسم
                        ChatHeaderTitle(
                            user = otherUser,
                            typing = otherUserTyping,
                            lastSeenText = headerLastSeen(otherUser),
                            onOpenProfile = { showContactProfile = true },
                            onOpenPhoto = { showAvatarPreview = true }
                        )
                    },
                    actions = {
                        // 4 أيقونات بس في الشريط (بحث، قايمة، مكالمة، فيديو) — الباقي جوه قايمة ⋮
                        // عشان الاسم في النص يفضل ظاهر على الشاشات الضيقة ومفيش حاجة تتقطع
                        ChatSearchAction(chatTools)
                        ChatMenuAction(
                            onExport = { shownMessages.filter { !it.deleted }.joinToString("\n") { exportLine(it.timestamp, if (it.senderId == myUid) I18n.s(R.string.me) else otherUser.displayName, it.text, it.fileName) } },
                            onClear = { shownMessages.forEach { chatTools.hideForMe(it.id) } },
                            media = shownMessages.filter { !it.deleted }.map { MediaEntry(it.fileType, it.fileUrl, it.fileName, it.text) },
                            onScheduleClick = { showScheduleDialog = true },
                            onDisappearClick = { showDisappearDialog = true }
                        ,
                            muteKey = com.creatix.chatapp.util.MuteStore.userKey(otherUser.uid),
                            wallpaperKey = "chat:$chatId")
                        TipIconButton(R.drawable.ic_app_phone, I18n.s(R.string.voice_call), {
                            startCall(context, otherUser, video = false)
                        }, tint = MaterialTheme.colorScheme.onSurface)
                        TipIconButton(R.drawable.ic_app_video, I18n.s(R.string.video_call), {
                            startCall(context, otherUser, video = true)
                        }, tint = MaterialTheme.colorScheme.onSurface)
                        if (showScheduleDialog) {
                            ScheduleMessageDialog(
                                onSchedule = { t, d -> com.creatix.chatapp.services.ScheduledSendWorker.schedule(context, myUid, otherUser.uid, t, d) },
                                onDismiss = { showScheduleDialog = false }
                            )
                        }
                        if (showDisappearDialog) {
                            DisappearDialog(chatTools) { showDisappearDialog = false }
                        }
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
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(32.dp)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = I18n.s(R.string.edit_message),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = currentEdit.text,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TipIconButton(R.drawable.ic_app_close, I18n.s(R.string.cancel_edit), {
                            editingMessage = null
                            text = ""
                        }, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                val currentReply = replyingTo
                if (currentReply != null && currentEdit == null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(32.dp)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (currentReply.senderId == myUid) I18n.s(R.string.me) else otherUser.displayName.ifBlank { otherUser.email },
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = currentReply.text.ifBlank {
                                    if (currentReply.fileType == "image") I18n.s(R.string.photo) else if (currentReply.fileType == "sticker") I18n.s(R.string.sticker) else if (currentReply.fileType.isNotBlank()) currentReply.fileName else ""
                                },
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TipIconButton(R.drawable.ic_app_close, I18n.s(R.string.cancel_reply), { replyingTo = null }, tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TipIconButton(
                        R.drawable.ic_app_emoji, I18n.s(R.string.stickers), { showStickerTray = true },
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TipIconButton(
                        R.drawable.ic_app_attach, I18n.s(R.string.attach), { showAttachmentMenu = true },
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (isRecordingAudio) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(20.dp))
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
                            placeholder = { Text(I18n.s(R.string.type_message)) },
                            shape = RoundedCornerShape(if (com.creatix.chatapp.ui.theme.UiSkin.SIGNAL_UI) 24.dp else 20.dp),
                            maxLines = 4,
                            colors = OutlinedTextFieldDefaults.colors(
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(
                                    alpha = if (com.creatix.chatapp.ui.theme.UiSkin.SIGNAL_UI) 1f else 0.6f
                                ),
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(
                                    alpha = if (com.creatix.chatapp.ui.theme.UiSkin.SIGNAL_UI) 1f else 0.6f
                                ),
                                unfocusedBorderColor = Color.Transparent,
                                focusedBorderColor = Color.Transparent
                            )
                        )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    val canSend = text.isNotBlank()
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
                                .background(com.creatix.chatapp.ui.theme.AccentGreen)
                        ) {
                            Icon(painterResource(R.drawable.ic_app_stop), contentDescription = I18n.s(R.string.stop_send), tint = com.creatix.chatapp.ui.theme.OnAccent)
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
                                chatViewModel.editMessage(chatId, currentlyEditing.id, text)
                                editingMessage = null
                                text = ""
                            } else {
                                chatViewModel.sendMessage(
                                    context = context,
                                    senderId = myUid,
                                    receiverId = otherUser.uid,
                                    text = text,
                                    replyTo = replyingTo,
                                    replyToSenderName = replyingTo?.let {
                                        if (it.senderId == myUid) I18n.s(R.string.me) else otherUser.displayName.ifBlank { otherUser.email }
                                    } ?: ""
                                )
                                text = ""
                                replyingTo = null
                            }
                            chatViewModel.setTyping(chatId, myUid, false)
                        },
                        enabled = canSend,
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(if (canSend) androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.onSurface) else Brush.linearGradient(
                                listOf(
                                    MaterialTheme.colorScheme.surfaceVariant,
                                    MaterialTheme.colorScheme.surfaceVariant
                                )
                            ))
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
        com.creatix.chatapp.ui.theme.ChatWallpaper(Modifier.matchParentSize(), "chat:$chatId")
        LiveLocationBanner(otherUser.uid, otherUser.displayName, Modifier.align(Alignment.TopCenter).zIndex(2f))
    // سجلات المكالمات الفائتة في المحادثة دي: بتترسم كسطر نظام في مكانها الزمني وقت الرسم بس،
    // ومش بتتكتب في قاعدة البيانات ولا في قائمة الرسايل، فمفيش أي مساس بالكاش أو بالحذف.
    val missedCalls = remember(otherUser.uid, messages.size) {
        com.creatix.chatapp.call.CallLog.all(context)
            .filter { it.incoming && it.outcome == "missed" && it.peerUid == otherUser.uid }
    }
    val missedRows = remember(missedCalls, shownMessages) {
        val before = HashMap<Int, MutableList<com.creatix.chatapp.call.CallLog.Entry>>()
        val after = ArrayList<com.creatix.chatapp.call.CallLog.Entry>()
        for (c in missedCalls) {
            val idx = shownMessages.indexOfFirst { it.timestamp > c.at }
            if (idx < 0) after.add(c) else before.getOrPut(idx) { ArrayList() }.add(c)
        }
        before to after
    }
    val missedBefore = missedRows.first
    val missedAfter = missedRows.second

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            contentPadding = PaddingValues(top = (chatTools.topInset + 10).dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            itemsIndexed(shownMessages, key = { index, message -> message.id.ifBlank { "t${message.timestamp}_$index" } }) { index, message ->
                missedBefore[index]?.forEach { m -> MissedCallLine(m.at, m.video) }
                // تجميع الرسايل: رسايل نفس الشخص ورا بعض في نفس اليوم بتقرب من بعض،
                // وأول رسالة في يوم جديد بيطلع فوقها فاصل تاريخ.
                val prev = shownMessages.getOrNull(index - 1)
                val newDay = prev == null || !sameChatDay(prev.timestamp, message.timestamp)
                val sameGroup = prev != null && !newDay &&
                    prev.senderId == message.senderId &&
                    message.timestamp - prev.timestamp < 5 * 60_000L
                val row: @Composable () -> Unit = {
                  Column(Modifier.padding(top = if (sameGroup) 0.dp else 6.dp)) {
                    if (newDay) {
                        Box(
                            Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                chatDayLabel(message.timestamp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                    SwipeToReplyBubble(
                        message = message,
                        isMine = message.senderId == myUid,
                        myUid = myUid,
                        onReply = { replyingTo = it; editingMessage = null },
                        onReplyPreviewClick = { replyToId ->
                            val replyIndex = shownMessages.indexOfFirst { it.id == replyToId }
                            if (replyIndex >= 0) {
                                coroutineScope.launch { listState.animateScrollToItem(replyIndex) }
                            }
                        },
                        onCopy = { clipboardManager.setText(AnnotatedString(message.text)) },
                        onForward = { forwardTarget = message },
                        onEdit = {
                            editingMessage = message
                            replyingTo = null
                            text = message.text
                        },
                        onDelete = { deleteTarget = message },
                        onReact = { emoji ->
                            chatViewModel.toggleReaction(chatId, message, myUid, emoji, context)
                            chatViewModel.recordEmojiUsage(myUid, emoji)
                        },
                        onOpenImage = { url -> viewingImageUrl = url },
                        onOpenVideo = { url -> viewingVideoUrl = url },
                        onOpenDocument = { url, name -> if (url.startsWith("/")) viewingDocumentFile = java.io.File(url) else viewingDocument = url to name },
                        quickEmojis = quickEmojis
                    )
                  }
                }
                if (message.timestamp >= openedAt) {
                    var shown by remember(message.id) { mutableStateOf(false) }
                    LaunchedEffect(message.id) { shown = true }
                    AnimatedVisibility(
                        visible = shown,
                        enter = fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 5 }
                    ) { row() }
                } else row()
            }
            if (missedAfter.isNotEmpty()) {
                item(key = "missed_tail") {
                    Column {
                        missedAfter.forEach { m -> MissedCallLine(m.at, m.video) }
                    }
                }
            }
        }
        ChatToolsBar(chatTools, Modifier.align(Alignment.TopCenter))
        com.creatix.chatapp.ui.ScrollToBottomButton(listState, Modifier.align(Alignment.BottomEnd))
        }
    }

    // التعليق اللي بيتكتب جوه المحرر بيتبعت مع الصورة زي أي تعليق عادي
    MediaEditHost(editQueue, allowOnce = true, onCaption = { pendingCaption = it }) { b, n, m, ty -> sendNow(b, n, m, ty) }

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
                                context, "private", "", myUid, otherUser.uid, "", sb,
                                if (st.isVideo) "sticker.mp4" else "sticker.png",
                                if (st.isVideo) "video/mp4" else "image/png", "sticker"
                            )
                            return@launch
                        }
                        val url = StickerStore.ensureUrl(context, st) { b, n, m -> chatViewModel.uploadFile(context, b, n, m) }
                    chatViewModel.sendMessage(
                        context = context,
                        senderId = myUid,
                        receiverId = otherUser.uid,
                        text = "",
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
            groups = myCustomGroups,
            onDismiss = { forwardTarget = null },
            onForwardToGlobalGroup = {
                chatViewModel.sendGroupMessage(context, myUid, myDisplayName, fwdText, forwarded = true, fileUrl = fwdUrl, fileName = fwdName, fileType = fwdType)
                forwardTarget = null
            },
            onForwardToGroup = { group ->
                chatViewModel.sendCustomGroupMessage(context, group.id, myUid, myDisplayName, fwdText, forwarded = true, fileUrl = fwdUrl, fileName = fwdName, fileType = fwdType)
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
            onConfirm = { chatViewModel.deleteMessage(chatId, currentDelete.id) }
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
                    AttachmentType.CAMERA -> {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                            cameraLauncher.launch(null)
                        } else {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    }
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
                    AttachmentType.CONTACT -> {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
                            pickContactLauncher.launch(null)
                        } else {
                            contactPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                        }
                    }
                    AttachmentType.VIDEO_NOTE -> {
                        if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) startVideoNote()
                        else vnPermLauncher.launch(android.Manifest.permission.CAMERA)
                    }
                    AttachmentType.LIVE_LOCATION -> startLive()
                    AttachmentType.LOCATION -> shareLocation()
                    AttachmentType.POLL -> showPollDialog = true
                    AttachmentType.EVENT -> showEventDialog = true
                    AttachmentType.STICKER -> pickStickerLauncher.launch("image/png")
                }
            }
        )
    }

    if (showPollDialog) {
        PollCreationDialog(
            onDismiss = { showPollDialog = false },
            onCreate = { question, options ->
                chatViewModel.sendPollMessage(context, myUid, otherUser.uid, question, options)
                showPollDialog = false
            }
        )
    }

    if (showEventDialog) {
        val calendar = remember { Calendar.getInstance() }
        LaunchedEffect(showEventDialog) {
            DatePickerDialog(
                context,
                { _, year, month, day ->
                    calendar.set(year, month, day)
                    TimePickerDialog(
                        context,
                        { _, hour, minute ->
                            calendar.set(Calendar.HOUR_OF_DAY, hour)
                            calendar.set(Calendar.MINUTE, minute)
                            chatViewModel.sendEventMessage(
                                context, myUid, otherUser.uid,
                                eventTitle = I18n.s(R.string.event),
                                eventTimestamp = calendar.timeInMillis
                            )
                            showEventDialog = false
                        },
                        calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE), true
                    ).apply { setOnCancelListener { showEventDialog = false } }.show()
                },
                calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH), calendar.get(Calendar.DAY_OF_MONTH)
            ).apply { setOnCancelListener { showEventDialog = false } }.show()
        }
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
}

/** حوار بسيط لإنشاء استطلاع رأي: سؤال + 2 لحد 4 خيارات */
@Composable
private fun PollCreationDialog(
    onDismiss: () -> Unit,
    onCreate: (question: String, options: List<String>) -> Unit
) {
    var question by remember { mutableStateOf("") }
    val options = remember { mutableStateListOf("", "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(I18n.s(R.string.poll_3)) },
        text = {
            Column {
                OutlinedTextField(
                    value = question,
                    onValueChange = { question = it },
                    label = { Text(I18n.s(R.string.question)) },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                options.forEachIndexed { index, opt ->
                    OutlinedTextField(
                        value = opt,
                        onValueChange = { options[index] = it },
                        label = { Text(I18n.s(R.string.option, index + 1)) },
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                    )
                }
                if (options.size < 4) {
                    TextButton(onClick = { options.add("") }) { Text(I18n.s(R.string.add_option)) }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val cleanOptions = options.map { it.trim() }.filter { it.isNotBlank() }
                    if (question.isNotBlank() && cleanOptions.size >= 2) {
                        onCreate(question.trim(), cleanOptions)
                    }
                }
            ) { Text(I18n.s(R.string.create)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(I18n.s(R.string.cancel)) } }
    )
}

/** لفافة بتضيف خاصية "اسحب لليمين عشان ترد" فوق أي رسالة */
@Composable
private fun SwipeToReplyBubble(
    message: Message,
    isMine: Boolean,
    myUid: String,
    onReply: (Message) -> Unit,
    onReplyPreviewClick: (String) -> Unit,
    onCopy: () -> Unit,
    onForward: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onReact: (String) -> Unit,
    onOpenImage: (String) -> Unit = {},
    onOpenVideo: (String) -> Unit = {},
    onOpenDocument: (String, String) -> Unit = { _, _ -> },
    quickEmojis: List<String> = QUICK_REACTION_EMOJIS
) {
    val density = LocalDensity.current
    val triggerPx = with(density) { 64.dp.toPx() }
    val maxSwipePx = with(density) { 96.dp.toPx() }
    // في العربي السحب بيروح ناحية الشمال، وفي الإنجليزي ناحية اليمين.
    // offsetX دايمًا موجب (مقدار السحب)، والاتجاه بيتحدد من هنا.
    val swipeDir = if (androidx.compose.ui.platform.LocalLayoutDirection.current ==
        androidx.compose.ui.unit.LayoutDirection.Rtl) -1f else 1f
    val offsetX = remember(message.id) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var triggered by remember(message.id) { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxWidth()) {
        // أيقونة الرد اللي بتظهر تدريجيًا وراء الرسالة وإحنا بنسحب
        Icon(
            painter = painterResource(R.drawable.ic_app_reply),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 16.dp)
                .alpha((offsetX.value / triggerPx).coerceIn(0f, 1f))
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset((offsetX.value * swipeDir).roundToInt(), 0) }
                .pointerInput(message.id) {
                    detectHorizontalDragGestures(
                        onDragStart = { triggered = false },
                        onDragEnd = {
                            scope.launch {
                                if (offsetX.value >= triggerPx && !triggered) {
                                    triggered = true
                                    onReply(message)
                                }
                                offsetX.animateTo(0f, animationSpec = spring())
                            }
                        },
                        onDragCancel = {
                            scope.launch { offsetX.animateTo(0f, animationSpec = spring()) }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val newValue = (offsetX.value + dragAmount).coerceIn(0f, maxSwipePx)
                            scope.launch { offsetX.snapTo(newValue) }
                        }
                    )
                }
        ) {
            MessageBubble(
                message = message,
                isMine = isMine,
                myUid = myUid,
                onReplyPreviewClick = onReplyPreviewClick,
                onCopy = onCopy,
                onForward = onForward,
                onEdit = onEdit,
                onDelete = onDelete,
                onReact = onReact,
                onOpenImage = onOpenImage,
                onOpenVideo = onOpenVideo,
                onOpenDocument = onOpenDocument,
                quickEmojis = quickEmojis
            )
        }
    }
}

/** وقت الرسالة زي واتساب: الساعة والدقيقة بس (فورماتير واحد متخزن بدل واحد لكل رسالة) */
internal val clockFmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
internal fun clockText(ts: Long): String = if (ts <= 0L) "" else clockFmt.format(java.util.Date(ts))

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MessageBubble(
    message: Message,
    isMine: Boolean,
    myUid: String = "",
    onReplyPreviewClick: (String) -> Unit = {},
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
    val chatTools = ActiveChatTools.tools
    val menuCtxForOnce = androidx.compose.ui.platform.LocalContext.current
    val isSelected = chatTools != null && message.id in chatTools.selected
    val isStarredMsg = chatTools != null && chatTools.isStarred(message.id)
    var menuExpanded by remember(message.id) { mutableStateOf(false) }
    var showFullEmojiPicker by remember(message.id) { mutableStateOf(false) }

    // لون فقاعة الطرف التاني: أبيض في الفاتح، وأسود بنص أبيض في الغامق (زي ما اتطلب)
    val darkTheme = androidx.compose.foundation.isSystemInDarkTheme()
    val incomingBubble = MaterialTheme.colorScheme.bubbleReceived
    val incomingText = MaterialTheme.colorScheme.onReceivedBubble
    val incomingSub = MaterialTheme.colorScheme.onReceivedBubble.copy(alpha = 0.8f)
    // أقصى عرض للفقاعة نسبة من عرض الشاشة، مش رقم ثابت، عشان ماتخرجش بره الشاشة على أي موبايل
    val signalSkin = com.creatix.chatapp.ui.theme.UiSkin.SIGNAL_UI
    val maxBubbleWidth = (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp * (if (signalSkin) 0.78f else 0.80f))
        .coerceIn(180f, if (signalSkin) 300f else 320f).dp
    // الشكل الجديد: زاوية كبيرة وذيل صغير عند صاحب الرسالة. القديم زي ما هو ورا المفتاح.
    val bubbleShape = if (signalSkin) {
        if (isMine) com.creatix.chatapp.ui.theme.Signal.OutgoingBubbleShape
        else com.creatix.chatapp.ui.theme.Signal.IncomingBubbleShape
    } else if (isMine) {
        RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 16.dp, bottomEnd = 6.dp)
    } else {
        RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 6.dp, bottomEnd = 16.dp)
    }
    val bubblePadH = if (signalSkin) 12.dp else 14.dp
    val bubblePadV = if (signalSkin) 8.dp else 9.dp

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
                .shadow(0.dp, bubbleShape, clip = false)
                .clip(bubbleShape)
                .background(
                    if (message.fileType == "sticker" && message.fileUrl.isNotBlank() && !message.deleted) androidx.compose.ui.graphics.SolidColor(Color.Transparent)
                    else if (isMine) androidx.compose.ui.graphics.SolidColor(
                        com.creatix.chatapp.ui.theme.bubbleSent
                    )
                    else androidx.compose.ui.graphics.SolidColor(incomingBubble)
                )
                .combinedClickable(
                    enabled = !message.deleted,
                    onClick = {
                        if (chatTools?.selectionOn == true) { chatTools.toggleSelect(message.id); return@combinedClickable }
                        when (message.fileType) {
                            "image", "sticker" -> if (message.fileUrl.isNotBlank()) {
                                if (message.fileType == "image" && message.fileName.startsWith("once_")) {
                                    if (!isMine && ("once|" + message.id) !in MessageLocalStore.hidden) {
                                        MessageLocalStore.hide(menuCtxForOnce, listOf("once|" + message.id))
                                        onOpenImage(message.fileUrl)
                                    }
                                } else
                                if (message.fileType == "sticker") Unit
                                else onOpenImage(message.fileUrl)
                            }
                            "video" -> if (message.fileUrl.isNotBlank()) onOpenVideo(message.fileUrl)
                            "document" -> if (message.fileUrl.isNotBlank()) onOpenDocument(message.fileUrl, message.fileName)
                        }
                    },
                    onLongClick = { if (!message.deleted) menuExpanded = true }
                )
                .padding(horizontal = if (message.fileType == "sticker" && message.fileUrl.isNotBlank() && !message.deleted) 0.dp else bubblePadH, vertical = if (message.fileType == "sticker" && message.fileUrl.isNotBlank() && !message.deleted) 0.dp else bubblePadV)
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
                infoText = messageInfoText(message.timestamp, message.edited, message.seen, isMine, message.reactions.size, ActiveChatTools.tools?.otherNoReceipts == true)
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
                if (message.forwarded) {
                    Text(
                        text = I18n.s(R.string.forwarded),
                        fontSize = 11.sp,
                        fontStyle = FontStyle.Italic,
                        color = if (isMine) MaterialTheme.colorScheme.onSentBubble.copy(alpha = 0.8f) else incomingSub
                    )
                }
                if (message.replyToText.isNotBlank() || message.replyToId.isNotBlank()) {
                    val quoteColor = if (isMine) MaterialTheme.colorScheme.onSentBubble else MaterialTheme.colorScheme.primary
                    Row(
                        modifier = Modifier
                            .height(androidx.compose.foundation.layout.IntrinsicSize.Min)
                            .clip(RoundedCornerShape(8.dp))
                            .background(quoteColor.copy(alpha = 0.12f))
                            .clickable(enabled = message.replyToId.isNotBlank()) {
                                onReplyPreviewClick(message.replyToId)
                            }
                    ) {
                        Box(Modifier.width(3.dp).fillMaxHeight().background(quoteColor))
                        Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                            Text(
                                text = message.replyToSenderName.ifBlank { I18n.s(R.string.message) },
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = quoteColor
                            )
                            Text(
                                text = replyPreviewText(message.replyToText),
                                fontSize = 11.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                color = if (isMine) MaterialTheme.colorScheme.onSentBubble.copy(alpha = 0.85f) else incomingSub
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }
                if (message.fileUrl.isNotBlank()) {
                    val onceImg = message.fileType == "image" && message.fileName.startsWith("once_")
                    if (onceImg) {
                        val openedKey = "once|" + message.id
                        val opened = openedKey in MessageLocalStore.hidden
                        Text(
                            text = if (isMine) I18n.s(R.string.view_once_photo_sent)
                                else if (opened) I18n.s(R.string.opened_view_once) else I18n.s(R.string.view_once_photo_tap_open),
                            color = if (isMine) MaterialTheme.colorScheme.onSentBubble else incomingText
                        )
                    } else when (message.fileType) {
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
                            // مش على التليفون؟ زرار تحميل بالحجم. نزل؟ أول فريم كصورة مصغّرة والتشغيل من الملف المحلي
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
                if (message.contactName.isNotBlank()) {
                    Text(
                        text = " ${message.contactName}${if (message.contactPhone.isNotBlank()) " - ${message.contactPhone}" else ""}",
                        color = if (isMine) MaterialTheme.colorScheme.onSentBubble else incomingText
                    )
                }
                if (message.pollQuestion.isNotBlank()) {
                    Column {
                        Text(
                            text = " ${message.pollQuestion}",
                            fontWeight = FontWeight.SemiBold,
                            color = if (isMine) MaterialTheme.colorScheme.onSentBubble else incomingText
                        )
                        message.pollOptions.forEach { opt ->
                            Text(
                                text = "• $opt",
                                fontSize = 13.sp,
                                color = if (isMine) MaterialTheme.colorScheme.onSentBubble.copy(alpha = 0.9f) else incomingSub
                            )
                        }
                    }
                }
                if (message.eventTitle.isNotBlank()) {
                    Text(
                        text = " ${message.eventTitle}",
                        color = if (isMine) MaterialTheme.colorScheme.onSentBubble else incomingText
                    )
                }
                if (message.text.isNotBlank()) {
                    Text(
                        text = com.creatix.chatapp.ui.formatChat(message.text),
                        color = if (isMine) MaterialTheme.colorScheme.onSentBubble else incomingText,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                if (message.text.isNotBlank()) LinkPreviewCard(message.text, isMine)
                // سطر المعلومات زي واتساب: الوقت تحت في آخر الفقاعة، وعلامة الإرسال للمرسَل بس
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
                    if (isMine) {
                        Spacer(Modifier.width(3.dp))
                        // أربع حالات زي واتساب: ساعة (لسه بتبعت)، شرطة (اتبعتت)،
                        // شرطتين (اتسلّمت)، وشرطتين أزرق (اتقريت)
                        val noReceipts = ActiveChatTools.tools?.otherNoReceipts == true
                        val delivered = message.deliveredTo.any { it.isNotBlank() && it != message.senderId }
                        when {
                            message.pending -> Icon(
                                painter = painterResource(R.drawable.ic_app_clock),
                                contentDescription = I18n.s(R.string.sending),
                                tint = infoColor,
                                modifier = Modifier.size(12.dp)
                            )
                            message.seen && !noReceipts -> Icon(
                                painter = painterResource(R.drawable.ic_app_check_double),
                                contentDescription = I18n.s(R.string.read),
                                tint = com.creatix.chatapp.ui.theme.SeenBlue,
                                modifier = Modifier.size(14.dp)
                            )
                            delivered -> Icon(
                                painter = painterResource(R.drawable.ic_app_check_double),
                                contentDescription = I18n.s(R.string.delivered),
                                tint = infoColor,
                                modifier = Modifier.size(14.dp)
                            )
                            else -> Icon(
                                painter = painterResource(R.drawable.ic_app_check),
                                contentDescription = I18n.s(R.string.sent_2),
                                tint = infoColor,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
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


/** بيبدأ مكالمة صوت أو فيديو مع الشخص اللي في الشات */
private fun startCall(context: android.content.Context, otherUser: ChatUser, video: Boolean) {
    if (otherUser.uid.isBlank()) return
    // مش بنوقف هنا لو التوكن المحفوظ في الواجهة فاضي: CallManager بيجيب أحدث توكن
    // من Firestore لحظة الرنة، عشان لو الطرف التاني عمل دخول جديد التوكن القديم ما يوقفناش
    context.startActivity(
        CallActivity.outgoingIntent(
            context = context,
            peerUid = otherUser.uid,
            peerName = otherUser.displayName.ifBlank { otherUser.email },
            peerToken = otherUser.fcmToken,
            video = video
        )
    )
}

/** ملصق صوتي = فيديو قصير مرفوع كملصق (بنعرفها من امتداد الملف). */
internal fun isVideoSticker(url: String, fileName: String): Boolean =
    url.contains(".mp4", true) || url.contains(".webm", true) ||
        fileName.contains(".mp4", true) || fileName.contains(".webm", true)


/** نفس اليوم؟ (لمقارنة وقت الرسايل) */
private fun sameChatDay(a: Long, b: Long): Boolean {
    val ca = java.util.Calendar.getInstance().apply { timeInMillis = a }
    val cb = java.util.Calendar.getInstance().apply { timeInMillis = b }
    return ca.get(java.util.Calendar.YEAR) == cb.get(java.util.Calendar.YEAR) &&
        ca.get(java.util.Calendar.DAY_OF_YEAR) == cb.get(java.util.Calendar.DAY_OF_YEAR)
}

/** فاصل اليوم فوق أول رسالة في يوم جديد */
private fun chatDayLabel(ts: Long): String {
    if (ts <= 0L) return ""
    val now = java.util.Calendar.getInstance()
    val then = java.util.Calendar.getInstance().apply { timeInMillis = ts }
    if (now.get(java.util.Calendar.YEAR) == then.get(java.util.Calendar.YEAR) &&
        now.get(java.util.Calendar.DAY_OF_YEAR) == then.get(java.util.Calendar.DAY_OF_YEAR)
    ) return I18n.s(R.string.today)
    val y = java.util.Calendar.getInstance().apply { add(java.util.Calendar.DAY_OF_YEAR, -1) }
    if (y.get(java.util.Calendar.YEAR) == then.get(java.util.Calendar.YEAR) &&
        y.get(java.util.Calendar.DAY_OF_YEAR) == then.get(java.util.Calendar.DAY_OF_YEAR)
    ) return I18n.s(R.string.yesterday)
    return "%02d/%02d/%d".format(
        then.get(java.util.Calendar.DAY_OF_MONTH),
        then.get(java.util.Calendar.MONTH) + 1,
        then.get(java.util.Calendar.YEAR)
    )
}

/** سطر "مكالمة فائتة" جوه المحادثة: بيتعرض وقت الرسم بس، ومش رسالة ولا بيتخزن */
@Composable
private fun MissedCallLine(at: Long, video: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painterResource(if (video) R.drawable.ic_app_video else R.drawable.ic_app_phone),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(14.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            I18n.s(R.string.missed_call_2) + chatTimeLabel(at),
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.error
        )
    }
}

/** ملف مستني تأكيد الإرسال من شاشة المعاينة. */
data class PendingFilePreview(
    val uri: Uri,
    val name: String,
    val mime: String,
    val type: String,
    val size: Long,
    val pages: Int
)
