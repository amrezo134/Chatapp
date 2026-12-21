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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.creatix.chatapp.R
import com.creatix.chatapp.data.Note
import com.creatix.chatapp.data.NotesStore
import com.creatix.chatapp.util.DeviceMedia
import com.creatix.chatapp.ui.theme.AccentGreen
import com.creatix.chatapp.ui.theme.OnAccent
import com.creatix.chatapp.ui.theme.bubbleSent
import com.creatix.chatapp.ui.theme.onSentBubble
import java.io.File
import java.util.UUID
import com.creatix.chatapp.i18n.I18n

/**
 * «ملاحظاتي»: مكان خاص تكتب فيه لنفسك — نص أو أي ملف.
 * كله على التليفون: مفيش سيرفر، مفيش جهة اتصال، مفيش حصة.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var notes by remember { mutableStateOf(NotesStore.load(context)) }
    var draft by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var viewingImage by remember { mutableStateOf<String?>(null) }
    var viewingDoc by remember { mutableStateOf<File?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val name = queryName(context, uri) ?: I18n.s(R.string.file)
        val mime = context.contentResolver.getType(uri)
        val (path, safeName) = NotesStore.importAttachment(context, uri, name, NotesStore.typeOf(name, mime))
        notes = NotesStore.add(
            context,
            Note(
                id = UUID.randomUUID().toString(),
                filePath = path,
                fileName = safeName,
                fileType = NotesStore.typeOf(name, mime)
            )
        )
    }

    fun addText() {
        val t = draft.trim()
        if (t.isEmpty()) return
        notes = NotesStore.add(context, Note(id = UUID.randomUUID().toString(), text = t))
        draft = ""
    }

    val shown = remember(notes, search) {
        if (search.isBlank()) notes else notes.filter {
            it.text.contains(search, true) || it.fileName.contains(search, true)
        }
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
                title = {
                    if (searchOpen) {
                        OutlinedTextField(
                            value = search, onValueChange = { search = it },
                            placeholder = { Text(I18n.s(R.string.search_notes)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                painterResource(R.drawable.ic_app_notebook), contentDescription = null,
                                tint = MaterialTheme.colorScheme.onBackground, modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(I18n.s(R.string.notes), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground)
                        }
                    }
                },
                actions = {
                    com.creatix.chatapp.ui.components.TipIconButton(
                        if (searchOpen) R.drawable.ic_app_close else R.drawable.ic_app_search,
                        if (searchOpen) I18n.s(R.string.close_search_2) else I18n.s(R.string.search),
                        {
                            searchOpen = !searchOpen
                            if (!searchOpen) search = ""
                        },
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
            )
        },
        bottomBar = {
            Row(
                Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                com.creatix.chatapp.ui.components.TipIconButton(
                    R.drawable.ic_app_attach, I18n.s(R.string.add_file),
                    { picker.launch(arrayOf("*/*")) },
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = draft, onValueChange = { draft = it },
                    placeholder = { Text(I18n.s(R.string.write_note_yourself)) },
                    shape = RoundedCornerShape(22.dp),
                    maxLines = 4,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier.size(46.dp).clip(CircleShape).background(AccentGreen)
                        .clickable { addText() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painterResource(R.drawable.ic_app_send), contentDescription = I18n.s(R.string.save),
                        tint = OnAccent, modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    ) { pad ->
        if (shown.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        painterResource(R.drawable.ic_app_notebook), contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        if (search.isBlank()) I18n.s(R.string.write_anything_yourself_note_photo_file) else I18n.s(R.string.no_results_2),
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(pad),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(shown, key = { it.id }) { n ->
                    NoteRow(
                        note = n,
                        onDelete = { notes = NotesStore.delete(context, n.id) },
                        onOpenImage = { viewingImage = it },
                        onOpenDoc = { viewingDoc = it }
                    )
                }
            }
        }
    }

    val img = viewingImage
    if (img != null) {
        ImageViewerDialog(url = img, onDismiss = { viewingImage = null })
    }
    val doc = viewingDoc
    if (doc != null) {
        com.creatix.chatapp.ui.media.InAppDocumentDialog(
            file = doc, fileName = doc.name, onDismiss = { viewingDoc = null }
        )
    }
}

@Composable
private fun NoteRow(
    note: Note,
    onDelete: () -> Unit,
    onOpenImage: (String) -> Unit,
    onOpenDoc: (File) -> Unit
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Column(
            Modifier
                .widthIn(max = 300.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(bubbleSent)
                .clickable(enabled = false) { }
                .padding(10.dp)
        ) {
            if (note.text.isNotBlank()) {
                Text(note.text, color = MaterialTheme.colorScheme.onSentBubble, fontSize = 14.sp)
            }
            if (note.filePath.isNotBlank()) {
                val f = File(note.filePath)
                Spacer(Modifier.height(6.dp))
                when (note.fileType) {
                    "image" -> AsyncImage(
                        model = f,
                        contentDescription = note.fileName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .widthIn(max = 240.dp).heightIn(max = 240.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onOpenImage(Uri.fromFile(f).toString()) }
                    )
                    else -> Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.25f))
                            .clickable { onOpenDoc(f) }
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_app_folder), contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSentBubble, modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                note.fileName, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSentBubble,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                DeviceMedia.sizeLabel(f.length()), fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSentBubble.copy(alpha = 0.75f)
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    com.creatix.chatapp.ui.screens.chatTimeLabel(note.ts),
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSentBubble.copy(alpha = 0.7f),
                    modifier = Modifier.weight(1f)
                )
                Text(
                    I18n.s(R.string.erase), fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSentBubble.copy(alpha = 0.8f),
                    modifier = Modifier.clickable { onDelete() }
                )
            }
        }
    }
}

/** اسم الملف من الـ content resolver */
private fun queryName(context: android.content.Context, uri: Uri): String? {
    return try {
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (i >= 0 && c.moveToFirst()) c.getString(i) else null
        }
    } catch (_: Exception) { null }
}
