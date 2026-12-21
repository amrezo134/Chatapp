package com.creatix.chatapp.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.creatix.chatapp.R
import com.creatix.chatapp.data.Message
import com.creatix.chatapp.data.Note
import com.creatix.chatapp.data.NotesStore
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.viewmodel.AuthViewModel
import java.io.File

/**
 * «ملاحظاتي»: نفس شاشة المحادثة العادية بالظبط — نفس الفقاعات والشريط العلوي وشريط الكتابة
 * وكروت الملفات والصور — بس من طرف واحد: كل حاجة بتبان كرسالة منك، ومفيش طرف تاني،
 * ومفيش مؤشر كتابة ولا «متصل الآن» ولا علامات استلام، ومفيش أي حاجة بتتكتب على السيرفر.
 * كل حاجة على التليفون بس (NotesStore).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesChatScreen(authViewModel: AuthViewModel, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val myUid = authViewModel.currentUid.orEmpty()
    val myName = I18n.s(R.string.notes_title)

    var notes by remember { mutableStateOf(NotesStore.load(ctx)) }
    var draft by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var viewingImage by remember { mutableStateOf<String?>(null) }
    var viewingVideo by remember { mutableStateOf<String?>(null) }
    var viewingDoc by remember { mutableStateOf<File?>(null) }
    var viewingDocName by remember { mutableStateOf("") }
    // تسجيل صوتي جوه الملاحظات بنفس مسجل الصوت بتاع الشات
    var recorder by remember { mutableStateOf<android.media.MediaRecorder?>(null) }
    var recording by remember { mutableStateOf(false) }
    val voiceFile = remember { File(ctx.cacheDir, "note_voice.m4a") }

    fun stopRecording(save: Boolean) {
        try { recorder?.stop() } catch (_: Exception) { /* تسجيل قصير جدًا */ }
        try { recorder?.release() } catch (_: Exception) { }
        recorder = null
        recording = false
        if (save && voiceFile.exists() && voiceFile.length() > 0) {
            val dest = File(NotesStore.dir(ctx), System.currentTimeMillis().toString() + "_voice.m4a")
            runCatching { voiceFile.copyTo(dest, overwrite = true) }
            voiceFile.delete()
            NotesStore.add(
                ctx,
                Note(
                    id = java.util.UUID.randomUUID().toString(),
                    filePath = dest.absolutePath,
                    fileName = "voice.m4a",
                    fileType = "audio"
                )
            )
            notes = NotesStore.load(ctx)
        } else {
            voiceFile.delete()
        }
    }

    fun startRecording() {
        runCatching {
            voiceFile.delete()
            recorder = android.media.MediaRecorder().apply {
                setAudioSource(android.media.MediaRecorder.AudioSource.MIC)
                setOutputFormat(android.media.MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(android.media.MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(64000)
                setAudioSamplingRate(44100)
                setOutputFile(voiceFile.absolutePath)
                prepare()
                start()
            }
            recording = true
        }.onFailure { recording = false }
    }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startRecording()
    }

    // أدوات الشات (نجوم/تحديد/بحث) بتشتغل هنا كمان عشان الشكل والسلوك يبقوا نفس المحادثة
    val chatTools = rememberChatTools("notes:self")
    DisposableEffect(chatTools) {
        ActiveChatTools.tools = chatTools
        onDispose { if (ActiveChatTools.tools === chatTools) ActiveChatTools.tools = null }
    }

    fun refresh() { notes = NotesStore.load(ctx) }

    // اختيار ملف أو صورة من الجهاز: بيتنسخ في مجلد التطبيق وبيتسجل في الملاحظات
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            val n = NotesStore.importFile(ctx, uri)
            if (n != null) refresh()
        }
    }

    // الملاحظات → رسايل بنفس شكل رسايل الشات (كلها مني)
    val messages = remember(notes) {
        notes.map { n ->
            Message(
                id = n.id,
                senderId = myUid,
                receiverId = "",
                text = n.text,
                timestamp = n.ts,
                // مسار محلي: بنحوّله لـ file:// عشان الصور والملفات تفتح من الجهاز على طول
                fileUrl = if (n.filePath.startsWith("/")) "file://" + n.filePath else n.filePath,
                fileName = n.fileName,
                fileType = when (n.fileType) {
                    "image" -> "image"
                    "video" -> "video"
                    "audio" -> "audio"
                    else -> if (n.filePath.isNotBlank()) "document" else ""
                }
            )
        }
    }
    val shown = if (query.isBlank()) messages else messages.filter { it.text.contains(query, true) || it.fileName.contains(query, true) }

    Scaffold(
        containerColor = com.creatix.chatapp.ui.theme.chatWallpaperColor(MaterialTheme.colorScheme.background),
        topBar = {
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    com.creatix.chatapp.ui.components.TipIconButton(
                        R.drawable.ic_app_back, I18n.s(R.string.back), onBack,
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                    Box(
                        Modifier.size(38.dp).clip(CircleShape)
                            .background(com.creatix.chatapp.ui.theme.AccentGreen.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_app_notebook),
                            contentDescription = null,
                            tint = com.creatix.chatapp.ui.theme.AccentGreen,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(myName, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground, maxLines = 1)
                        // سطر صغير بيوضح إنها من طرف واحد ومحلية — مش «متصل الآن»
                        Text(
                            I18n.s(R.string.notes_local_only),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { searching = !searching; if (!searching) query = "" }) {
                        Icon(painterResource(R.drawable.ic_app_search), I18n.s(R.string.search), tint = MaterialTheme.colorScheme.onBackground)
                    }
                }
                if (searching) {
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TextStyle(color = MaterialTheme.colorScheme.onBackground, fontSize = 14.sp),
                        cursorBrush = SolidColor(com.creatix.chatapp.ui.theme.AccentGreen),
                        modifier = Modifier.fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        decorationBox = { inner ->
                            if (query.isEmpty()) Text(I18n.s(R.string.search), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                            inner()
                        }
                    )
                }
            }
        },
        bottomBar = {
            Row(
                Modifier.fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                    .imePadding()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { pickFile.launch("*/*") }) {
                    Icon(painterResource(R.drawable.ic_app_plus), I18n.s(R.string.attach), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    maxLines = 4,
                    textStyle = TextStyle(color = MaterialTheme.colorScheme.onBackground, fontSize = 15.sp),
                    cursorBrush = SolidColor(com.creatix.chatapp.ui.theme.AccentGreen),
                    modifier = Modifier.weight(1f)
                        .clip(RoundedCornerShape(22.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    decorationBox = { inner ->
                        if (draft.isEmpty()) Text(I18n.s(R.string.type_message), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp)
                        inner()
                    }
                )
                Spacer(Modifier.width(8.dp))
                if (recording) {
                    // تسجيل شغال: زرار إيقاف وإرسال + عدّاد
                    var secs by remember { mutableStateOf(0) }
                    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1000); secs++ } }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("$secs", color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                        Spacer(Modifier.width(6.dp))
                        Box(
                            Modifier.size(46.dp).clip(CircleShape).background(MaterialTheme.colorScheme.error)
                                .clickable { stopRecording(true) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(painterResource(R.drawable.ic_app_send), I18n.s(R.string.send), tint = com.creatix.chatapp.ui.theme.OnAccent, modifier = Modifier.size(20.dp))
                        }
                    }
                } else if (draft.isBlank()) {
                    IconButton(onClick = {
                        val granted = androidx.core.content.ContextCompat.checkSelfPermission(
                            ctx, android.Manifest.permission.RECORD_AUDIO
                        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                        if (granted) startRecording() else micPermission.launch(android.Manifest.permission.RECORD_AUDIO)
                    }) {
                        Icon(painterResource(R.drawable.ic_app_mic), I18n.s(R.string.voice_message), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else Box(
                    Modifier.size(46.dp).clip(CircleShape).background(com.creatix.chatapp.ui.theme.AccentGreen)
                        .clickable(enabled = draft.isNotBlank()) {
                            if (draft.isNotBlank()) {
                                NotesStore.addText(ctx, draft.trim())
                                draft = ""
                                refresh()
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(painterResource(R.drawable.ic_app_send), I18n.s(R.string.send), tint = com.creatix.chatapp.ui.theme.OnAccent, modifier = Modifier.size(22.dp))
                }
            }
        }
    ) { pad ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
        ) {
            items(shown, key = { it.id }) { m ->
                MessageBubble(
                    message = m,
                    isMine = true,
                    myUid = myUid,
                    onCopy = {},
                    onDelete = { NotesStore.delete(ctx, m.id); refresh() },
                    onOpenImage = { viewingImage = it },
                    onOpenVideo = { viewingVideo = it },
                    onOpenDocument = { path, name -> viewingDoc = File(path); viewingDocName = name }
                )
            }
        }
    }

    viewingImage?.let { url ->
        ImageViewerDialog(url = url, onDismiss = { viewingImage = null })
    }
    viewingVideo?.let { url ->
        VideoPlayerDialog(url = url, onDismiss = { viewingVideo = null })
    }
    viewingDoc?.let { f ->
        com.creatix.chatapp.ui.media.InAppDocumentDialog(file = f, fileName = viewingDocName, onDismiss = { viewingDoc = null })
    }
}
