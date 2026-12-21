package com.creatix.chatapp.ui.screens

import com.creatix.chatapp.ui.components.TipIconButton
import androidx.compose.ui.res.painterResource
import com.creatix.chatapp.R
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.VolumeUp
import com.creatix.chatapp.voice.AiSpeech
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import com.creatix.chatapp.data.AiChatMessage
import com.creatix.chatapp.data.AiQuote
import kotlin.math.roundToInt
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.viewmodel.compose.viewModel
import com.creatix.chatapp.data.local.AiConversationEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.creatix.chatapp.ui.theme.ChatAppBrandGradient
import com.creatix.chatapp.ui.theme.ChatAppSentBubbleGradient
import com.creatix.chatapp.ui.theme.bubbleReceived
import com.creatix.chatapp.ui.theme.onReceivedBubble
import com.creatix.chatapp.ui.theme.onSentBubble
import com.creatix.chatapp.viewmodel.AiChatViewModel
import kotlinx.coroutines.launch
import com.creatix.chatapp.i18n.I18n

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiChatScreen(
    viewModel: AiChatViewModel = viewModel(),
    onBack: () -> Unit
) {
    val messages by viewModel.messages.collectAsState()
    val isSending by viewModel.isSending.collectAsState()
    val provider by viewModel.provider.collectAsState()
    val usage by viewModel.usage.collectAsState()
    val conversations by viewModel.conversations.collectAsState()
    val conversationId by viewModel.conversationId.collectAsState()
    var showHistory by remember { mutableStateOf(false) }
    var showVoiceCall by remember { mutableStateOf(false) }
    // شاشة المساعد مفتوحة = مفيش إشعار لرد المساعد، وأي شاشة تانية = الإشعار بيوصل
    androidx.compose.runtime.DisposableEffect(Unit) {
        com.creatix.chatapp.ui.AppForeground.setActive("ai")
        onDispose { com.creatix.chatapp.ui.AppForeground.clearActive("ai") }
    }
    // الرسالة اللي بترد عليها دلوقتي (بتتحط من السحب أو من قائمة الضغط المطول)
    var replyTo by remember { mutableStateOf<AiChatMessage?>(null) }
    val context = LocalContext.current
    LaunchedEffect(Unit) { viewModel.init(context) }
    val currentTitle = conversations.firstOrNull { it.id == conversationId }?.title

    if (showHistory) {
        BackHandler { showHistory = false }
        AiHistoryScreen(
            conversations = conversations,
            currentId = conversationId,
            onClose = { showHistory = false },
            onOpen = { viewModel.openConversation(it); showHistory = false; replyTo = null },
            onNew = { viewModel.newConversation(); showHistory = false; replyTo = null },
            onDelete = { viewModel.deleteConversation(it) }
        )
        return
    }
    var inputText by remember { mutableStateOf("") }
    val speech by AiSpeech.state.collectAsState()
    LaunchedEffect(speech.error) {
        if (speech.error.isNotBlank()) {
            android.widget.Toast.makeText(context, speech.error, android.widget.Toast.LENGTH_LONG).show()
            AiSpeech.stop()
        }
    }
    if (showVoiceCall) {
        BackHandler { showVoiceCall = false }
        AiVoiceCallScreen(viewModel = viewModel, onEnd = { showVoiceCall = false })
        return
    }
    val pendingImage by viewModel.pendingImage.collectAsState()
    val isTranscribing by viewModel.isTranscribing.collectAsState()
    val transcript by viewModel.transcript.collectAsState()
    val notice by viewModel.notice.collectAsState()
    val ctx = LocalContext.current
    var recording by remember { mutableStateOf(false) }
    var recorder by remember { mutableStateOf<android.media.MediaRecorder?>(null) }
    var recFile by remember { mutableStateOf<java.io.File?>(null) }

    LaunchedEffect(transcript) {
        transcript?.let { inputText = if (inputText.isBlank()) it else "$inputText $it"; viewModel.consumeTranscript() }
    }
    LaunchedEffect(notice) {
        notice?.let { android.widget.Toast.makeText(ctx, it, android.widget.Toast.LENGTH_SHORT).show(); viewModel.consumeNotice() }
    }
    DisposableEffect(Unit) {
        onDispose { try { recorder?.release() } catch (_: Exception) {} }
    }


    val pickImage = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) viewModel.attachImage(ctx, uri) }

    fun startRecording() {
        try {
            val f = java.io.File(ctx.cacheDir, "ai_voice_${System.currentTimeMillis()}.m4a")
            val r = android.media.MediaRecorder().apply {
                setAudioSource(android.media.MediaRecorder.AudioSource.MIC)
                setOutputFormat(android.media.MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(android.media.MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(16000)
                setAudioEncodingBitRate(32000)
                setMaxDuration(120_000)
                setOutputFile(f.absolutePath)
                prepare(); start()
            }
            recorder = r; recFile = f; recording = true
        } catch (e: Exception) {
            android.widget.Toast.makeText(ctx, I18n.s(R.string.couldnt_start_recording), android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    fun stopRecording() {
        val r = recorder; val f = recFile
        recording = false; recorder = null
        try { r?.stop() } catch (_: Exception) { f?.delete(); return }
        try { r?.release() } catch (_: Exception) {}
        if (f != null && f.length() > 1000) viewModel.transcribe(f)
    }
    val micPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) startRecording() }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    com.creatix.chatapp.ui.AutoScrollToBottom(listState, messages.size + if (isSending) 1 else 0)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                TopAppBar(
                    navigationIcon = {
                        TipIconButton(R.drawable.ic_app_back, I18n.s(R.string.back), onBack)
                    },
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(painterResource(R.drawable.ic_app_sparkle), contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
                            }
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(
                                    currentTitle ?: I18n.s(R.string.assistant),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    if (isSending) I18n.s(R.string.typing) else I18n.s(R.string.always_available),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = { showVoiceCall = true }, enabled = !isSending) {
                            Icon(painterResource(R.drawable.ic_app_phone), contentDescription = I18n.s(R.string.voice_call_assistant), tint = MaterialTheme.colorScheme.onSurface)
                        }
                        IconButton(onClick = { viewModel.newConversation() }, enabled = !isSending) {
                            Icon(painterResource(R.drawable.ic_app_plus), contentDescription = I18n.s(R.string.new_chat), tint = MaterialTheme.colorScheme.onSurface)
                        }
                        TipIconButton(R.drawable.ic_app_folder, I18n.s(R.string.history), { showHistory = true })
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
                )
            }
        },
        bottomBar = {
            Surface(
                modifier = Modifier.imePadding(),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 3.dp
            ) {
              Column(modifier = Modifier.navigationBarsPadding()) {
                UsageBar(usage = usage)
                replyTo?.let { q ->
                    val qBody = AiQuote.split(q.text).second
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 2.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 10.dp, end = 2.dp, top = 4.dp, bottom = 4.dp)
                        ) {
                            Icon(painterResource(R.drawable.ic_app_reply),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    if (q.isFromUser) I18n.s(R.string.replying_question) else I18n.s(R.string.replying_assistant),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    qBody.lineSequence().firstOrNull().orEmpty(),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            IconButton(onClick = { replyTo = null }, modifier = Modifier.size(34.dp)) {
                                Icon(painterResource(R.drawable.ic_app_close),
                                    contentDescription = I18n.s(R.string.cancel_reply),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
                if (pendingImage != null || isTranscribing || recording) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            when {
                                recording -> I18n.s(R.string.recording_tap_mic_again_stop)
                                isTranscribing -> I18n.s(R.string.turning_speech_into_text)
                                else -> I18n.s(R.string.photo_ready_send)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f)
                        )
                        if (pendingImage != null) TextButton(onClick = { viewModel.clearImage() }) { Text(I18n.s(R.string.cancel)) }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        enabled = !isSending && !recording,
                        onClick = {
                            pickImage.launch(androidx.activity.result.PickVisualMediaRequest(
                                androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                    ) { Icon(painterResource(R.drawable.ic_app_image), contentDescription = I18n.s(R.string.attach_photo)) }
                    IconButton(
                        enabled = !isSending && !isTranscribing,
                        onClick = {
                            if (recording) stopRecording()
                            else if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO)
                                == android.content.pm.PackageManager.PERMISSION_GRANTED) startRecording()
                            else micPermission.launch(android.Manifest.permission.RECORD_AUDIO)
                        }
                    ) {
                        Icon(
                            painterResource(if (recording) R.drawable.ic_app_stop else R.drawable.ic_app_mic),
                            contentDescription = I18n.s(R.string.voice_recording),
                            tint = if (recording) MaterialTheme.colorScheme.error else LocalContentColor.current
                        )
                    }
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        placeholder = { Text(I18n.s(R.string.type_question_here)) },
                        shape = RoundedCornerShape(20.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                            unfocusedBorderColor = Color.Transparent,
                            focusedBorderColor = MaterialTheme.colorScheme.primary
                        ),
                        maxLines = 4,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    val canSend = (inputText.isNotBlank() || pendingImage != null) && !isSending && !recording
                    // الزرار بيبان "شغال" بلونه لما فيه كلام، وبيرجع رمادي هادي لما الخانة فاضية
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(
                                if (canSend) androidx.compose.ui.graphics.SolidColor(com.creatix.chatapp.ui.theme.AccentGreen)
                                else androidx.compose.ui.graphics.Brush.linearGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.surfaceVariant,
                                        MaterialTheme.colorScheme.surfaceVariant
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        IconButton(
                            onClick = {
                                if (canSend) {
                                    viewModel.sendMessage(inputText, replyTo?.let { AiQuote.split(it.text).second })
                                    inputText = ""
                                    replyTo = null
                                }
                            },
                            enabled = canSend
                        ) {
                            Icon(painterResource(R.drawable.ic_app_send),
                                contentDescription = I18n.s(R.string.send),
                                tint = if (canSend) com.creatix.chatapp.ui.theme.OnAccent else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
              }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(messages, key = { it.id }) { message ->
                AiMessageBubble(
                    message = message,
                    onCopy = {
                        val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("message", AiQuote.split(message.text).second))
                        android.widget.Toast.makeText(context, I18n.s(R.string.message_copied), android.widget.Toast.LENGTH_SHORT).show()
                    },
                    onReply = { replyTo = message },
                    onDelete = {
                        viewModel.deleteMessage(message.id)
                        android.widget.Toast.makeText(context, I18n.s(R.string.message_deleted), android.widget.Toast.LENGTH_SHORT).show()
                    }
                )
            }
            if (isSending) {
                item(key = "typing_indicator") {
                    TypingBubble()
                }
            }
        }
        com.creatix.chatapp.ui.ScrollToBottomButton(listState, Modifier.align(Alignment.BottomEnd))
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun AiMessageBubble(
    message: AiChatMessage,
    onCopy: () -> Unit,
    onReply: () -> Unit,
    onDelete: () -> Unit
) {
    val isFromUser = message.isFromUser
    val isError = message.isError
    val provider = message.provider
    val (quoted, body) = AiQuote.split(message.text)
    var menuOpen by remember { mutableStateOf(false) }

    // اتجاه سحب الرد: دايمًا ناحية نص الشاشة (جوه) مش ناحية الحيطة.
    // في العربي (RTL) ردود المساعد بتبقى على اليمين فالسحب بيبقى شمال، وفي الإنجليزي العكس.
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val bubbleOnRight = if (rtl) !isFromUser else isFromUser
    val inward = if (bubbleOnRight) -1f else 1f
    val maxPx = with(LocalDensity.current) { 96.dp.toPx() }
    val thresholdPx = with(LocalDensity.current) { 64.dp.toPx() }
    var drag by remember(message.id) { mutableFloatStateOf(0f) }
    val shift by animateFloatAsState(targetValue = drag, animationSpec = tween(90), label = "replySwipe")

    Box(modifier = Modifier.fillMaxWidth()) {
        // سهم صغير بيبان في المساحة اللي الرسالة بتسيبها وانت بتسحب
        Icon(painterResource(R.drawable.ic_app_reply),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .align(if (bubbleOnRight) Alignment.CenterEnd else Alignment.CenterStart)
                .padding(horizontal = 12.dp)
                .size(18.dp)
                .alpha((shift / thresholdPx).coerceIn(0f, 1f))
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = if (isFromUser) Arrangement.End else Arrangement.Start
        ) {
            Column(
                horizontalAlignment = if (isFromUser) Alignment.End else Alignment.Start,
                modifier = Modifier
                    .offset { IntOffset((shift * inward).roundToInt(), 0) }
                    .pointerInput(message.id) {
                        detectHorizontalDragGestures(
                            onHorizontalDrag = { change, amount ->
                                change.consume()
                                drag = (drag + amount * inward).coerceIn(0f, maxPx)
                            },
                            onDragEnd = {
                                if (drag >= thresholdPx) onReply()
                                drag = 0f
                            },
                            onDragCancel = { drag = 0f }
                        )
                    }
            ) {
                Box {
                    Box(
                        modifier = Modifier
                            .widthIn(max = if (isFromUser) 280.dp else 330.dp)
                            .clip(
                                RoundedCornerShape(
                                    topStart = 16.dp,
                                    topEnd = 16.dp,
                                    bottomStart = if (isFromUser) 16.dp else 6.dp,
                                    bottomEnd = if (isFromUser) 6.dp else 16.dp
                                )
                            )
                            .then(
                                if (isFromUser) Modifier.background(com.creatix.chatapp.ui.theme.bubbleSent)
                                else Modifier.background(
                                    if (isError) MaterialTheme.colorScheme.errorContainer
                                    else MaterialTheme.colorScheme.bubbleReceived
                                )
                            )
                            .combinedClickable(onClick = {}, onLongClick = { menuOpen = true })
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        val tc = if (isFromUser) MaterialTheme.colorScheme.onSentBubble
                            else if (isError) MaterialTheme.colorScheme.onErrorContainer
                            else MaterialTheme.colorScheme.onReceivedBubble
                        Column {
                            if (quoted != null) {
                                Row(
                                    modifier = Modifier
                                        .widthIn(max = 280.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(tc.copy(alpha = 0.16f))
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(painterResource(R.drawable.ic_app_reply),
                                        contentDescription = null,
                                        tint = tc.copy(alpha = 0.8f),
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        quoted,
                                        color = tc.copy(alpha = 0.9f),
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                            }
                            if (isFromUser || isError) Text(body, color = tc, style = MaterialTheme.typography.bodyMedium)
                            else com.creatix.chatapp.ui.MarkdownText(body, tc)
                        }
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(I18n.s(R.string.copy)) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_app_copy), contentDescription = null) },
                            onClick = { menuOpen = false; onCopy() }
                        )
                        DropdownMenuItem(
                            text = { Text(I18n.s(R.string.answer)) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_app_reply), contentDescription = null) },
                            onClick = { menuOpen = false; onReply() }
                        )
                        DropdownMenuItem(
                            text = { Text(I18n.s(R.string.delete)) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_app_trash), contentDescription = null) },
                            onClick = { menuOpen = false; onDelete() }
                        )
                    }
                }
                if (!isFromUser && !isError) {
                    val bubbleCtx = LocalContext.current
                    val speechState by AiSpeech.state.collectAsState()
                    val busyHere = speechState.messageId == message.id && (speechState.loading || speechState.playing)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { AiSpeech.toggle(bubbleCtx, message.id, body) },
                            modifier = Modifier.size(30.dp)
                        ) {
                            when {
                                speechState.messageId == message.id && speechState.loading ->
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                busyHere -> Icon(painterResource(R.drawable.ic_app_stop),
                                    contentDescription = I18n.s(R.string.stop_reading),
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                else -> Icon(painterResource(R.drawable.ic_app_volume),
                                    contentDescription = I18n.s(R.string.read_reply_aloud),
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (provider != null) {
                            Text(
                                "via $provider",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(start = 2.dp)
                            )
                        }
                    }
                } else if (!isFromUser && provider != null) {
                    Text(
                        "via $provider",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(start = 6.dp, top = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TypingBubble() {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 4.dp, bottomEnd = 18.dp))
                .background(MaterialTheme.colorScheme.bubbleReceived)
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                repeat(3) { index ->
                    val transition = rememberInfiniteTransition(label = "typing")
                    val alpha by transition.animateFloat(
                        initialValue = 0.25f,
                        targetValue = 1f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(500, delayMillis = index * 150, easing = LinearEasing),
                            repeatMode = RepeatMode.Reverse
                        ),
                        label = "dot$index"
                    )
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha))
                    )
                }
            }
        }
    }
}


@Composable
private fun UsageBar(usage: com.creatix.chatapp.repository.AiUsage?) {
    // مفيش رقم حقيقي من Groq؟ مفيش بار خالص — بدل ما نعرض رقم من عندنا
    if (usage == null || usage.limit <= 0) return

    val remaining = usage.remaining.coerceIn(0, usage.limit)
    val fraction = remaining.toFloat() / usage.limit
    val low = fraction < 0.1f

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                I18n.s(R.string.groq_requests_left, remaining, usage.limit),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                lastSeenLabel(usage.savedAt),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(3.dp))
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
            color = if (low) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
        )
        val reset = resetLabel(usage.reset)
        if (reset != null) {
            Spacer(Modifier.height(3.dp))
            Text(
                I18n.s(R.string.limit_resets_in, reset),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** "2m59.56s" -> "3 دقيقة" (نفس الصيغة اللي Groq بيبعتها في هيدر x-ratelimit-reset-requests) */
private fun resetLabel(raw: String): String? {
    if (raw.isBlank()) return null
    fun num(unit: String): Double =
        Regex("(\\d+(?:\\.\\d+)?)" + unit).find(raw)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
    val total = num("h") * 3600 + num("m") * 60 + num("s")
    if (total <= 0) return null
    return when {
        total < 60 -> I18n.s(R.string.seconds, total.toInt())
        total < 3600 -> I18n.s(R.string.minutes, (total / 60).toInt())
        else -> I18n.s(R.string.h_min, (total / 3600).toInt(), ((total % 3600) / 60).toInt())
    }
}

/** آخر مرة جالنا فيها رقم حقيقي من Groq */
private fun lastSeenLabel(savedAt: Long): String {
    val mins = ((System.currentTimeMillis() - savedAt) / 60_000).coerceAtLeast(0)
    return when {
        mins < 1 -> I18n.s(R.string.replied_just_now)
        mins < 60 -> I18n.s(R.string.last_reply_min_ago, mins)
        else -> I18n.s(R.string.last_reply_h_ago, mins / 60)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AiHistoryScreen(
    conversations: List<AiConversationEntity>,
    currentId: String?,
    onClose: () -> Unit,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    onDelete: (String) -> Unit
) {
    var toDelete by remember { mutableStateOf<AiConversationEntity?>(null) }
    val fmt = remember { SimpleDateFormat("yyyy/MM/dd  HH:mm", Locale.getDefault()) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Box(modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)) {
                TopAppBar(
                    navigationIcon = {
                        TipIconButton(R.drawable.ic_app_back, I18n.s(R.string.back), onClose)
                    },
                    title = { Text(I18n.s(R.string.chat_history), color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold) },
                    actions = {
                        TipIconButton(R.drawable.ic_app_plus, I18n.s(R.string.new_chat), onNew)
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
                )
            }
        }
    ) { padding ->
        if (conversations.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(I18n.s(R.string.no_saved_chats_yet), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(conversations, key = { it.id }) { c ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (c.id == currentId) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth().clickable { onOpen(c.id) }
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    c.title.ifBlank { I18n.s(R.string.chat) },
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    fmt.format(Date(c.updatedAt)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TipIconButton(R.drawable.ic_app_trash, I18n.s(R.string.delete), { toDelete = c })
                        }
                    }
                }
            }
        }
    }

    toDelete?.let { c ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text(I18n.s(R.string.delete_chat)) },
            text = { Text(I18n.s(R.string.will_permanently_deleted_phone, c.title)) },
            confirmButton = {
                TextButton(onClick = { onDelete(c.id); toDelete = null }) { Text(I18n.s(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { toDelete = null }) { Text(I18n.s(R.string.cancel)) }
            }
        )
    }
}
