package com.creatix.chatapp.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.creatix.chatapp.repository.ChatRepository
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/** حالة واحدة: نص، صورة، أو فيديو (واحد بس منهم بيتعرض) وبتختفي بعد ٢٤ ساعة */
data class StatusItem(
    val id: String,
    val uid: String,
    val name: String,
    val text: String,
    val imageUrl: String,
    val videoUrl: String,
    val bg: Long,
    val at: Long
)

private const val DAY_MS = 24L * 60 * 60 * 1000
private val statusColors = listOf(0xFF1FA67A, 0xFF3E7BFA, 0xFFE5484D, 0xFF7F66FF, 0xFFFF9F5A, 0xFF333333)

/** الحالات: نص أو صورة أو فيديو بتختفي بعد 24 ساعة. الأصحاب بس بيشوفوها (القواعد بتحمي القراءة). */
@Composable
fun StatusDialog(myUid: String, myName: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val db = remember { FirebaseFirestore.getInstance() }
    val byUser = remember { mutableStateMapOf<String, List<StatusItem>>() }
    val names = remember { mutableStateMapOf<String, String>() }
    var viewing by remember { mutableStateOf<List<StatusItem>?>(null) }
    var addText by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // الصورة/الفيديو المختار بيتعدّل قبل النشر (نفس محرر الصور بتاع الشات)
    var pendingImage by remember { mutableStateOf<ByteArray?>(null) }
    var pendingVideo by remember { mutableStateOf<Uri?>(null) }
    var captureFile by remember { mutableStateOf<File?>(null) }
    var captureUri by remember { mutableStateOf<Uri?>(null) }
    val scope = rememberCoroutineScope()

    // أي حالة عدّى عليها وقتها بتتشال من كاش التليفون أول ما الشاشة تتفتح
    LaunchedEffect(Unit) { com.creatix.chatapp.util.StatusMediaCache.sweep(ctx) }

    DisposableEffect(myUid) {
        val regs = mutableMapOf<String, ListenerRegistration>()
        fun watch(uid: String) {
            if (uid in regs) return
            regs[uid] = db.collection("users").document(uid).collection("statuses")
                .whereGreaterThan("at", System.currentTimeMillis() - DAY_MS)
                .addSnapshotListener { s, e ->
                    if (e != null || s == null) return@addSnapshotListener
                    val list = s.documents.map { d ->
                        StatusItem(
                            d.id, uid, d.getString("name") ?: "", d.getString("text") ?: "",
                            d.getString("imageUrl") ?: "", d.getString("videoUrl") ?: "",
                            d.getLong("bg") ?: 0xFF1FA67A, d.getLong("at") ?: 0L
                        )
                    }.sortedBy { it.at }
                    // بنسجّل ملفات الحالة ووقت انتهائها (٢٤ ساعة) عشان تتشال من الكاش لما تخلص
                    list.forEach { st ->
                        com.creatix.chatapp.util.StatusMediaCache.remember(
                            ctx, listOf(st.imageUrl, st.videoUrl), st.at
                        )
                    }
                    byUser[uid] = list
                    list.firstOrNull()?.let { names[uid] = it.name }
                }
        }
        watch(myUid)
        val fr = db.collection("users").document(myUid).collection("friends").addSnapshotListener { s, e ->
            if (e != null || s == null) return@addSnapshotListener
            s.documents.forEach { watch(it.id) }
        }
        // تنظيف حالاتي المنتهية
        db.collection("users").document(myUid).collection("statuses")
            .whereLessThan("at", System.currentTimeMillis() - DAY_MS).get()
            .addOnSuccessListener { q -> q.documents.forEach { it.reference.delete() } }
        onDispose { fr.remove(); regs.values.forEach { it.remove() } }
    }

    fun post(text: String, imageUrl: String, videoUrl: String, bg: Long) {
        db.collection("users").document(myUid).collection("statuses").add(
            mapOf(
                "name" to myName, "text" to text, "imageUrl" to imageUrl,
                "videoUrl" to videoUrl, "bg" to bg, "at" to System.currentTimeMillis()
            )
        )
    }

    /**
     * رفع مرفق الحالة. المرفقات بتتمسح من السيرفر بعد ٣٠ يوم زي أي ملف مرفوع (expire = true)،
     * والحالة نفسها بتختفي بعد ٢٤ ساعة. الفيديو بيوصل هنا مضغوط وجاهز فمش بيتعاد ترميزه.
     */
    suspend fun upload(bytes: ByteArray, fileName: String, mime: String): String? = withContext(Dispatchers.IO) {
        try {
            ChatRepository().uploadFileToCloudflare(
                ctx.applicationContext, bytes, fileName, mime, expire = true, precompressed = true
            )
        } catch (e: Exception) {
            null
        }
    }

    fun publishImage(bytes: ByteArray) {
        busy = true
        error = null
        scope.launch {
            val url = upload(bytes, "status.jpg", "image/jpeg")
            busy = false
            if (url == null) error = I18n.s(R.string.couldnt_upload_status) else post("", url, "", 0xFF000000)
        }
    }

    /**
     * صورة غلاف من أول الفيديو: بتترفع مع الفيديو وبتتحط في imageUrl، عشان أي نسخة قديمة من التطبيق
     * (اللي مبتعرفش videoUrl) تعرض صورة ثابتة بدل حالة فاضية.
     */
    fun posterJpeg(bytes: ByteArray): ByteArray? = try {
        val f = File.createTempFile("status_poster_", ".mp4", ctx.cacheDir)
        f.writeBytes(bytes)
        val r = android.media.MediaMetadataRetriever()
        r.setDataSource(f.absolutePath)
        val fr = r.getFrameAtTime(0L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        r.release()
        f.delete()
        if (fr == null) null else {
            val scaled = if (fr.width > 1280) android.graphics.Bitmap.createScaledBitmap(
                fr, 1280, (fr.height * 1280 / fr.width).coerceAtLeast(1), true
            ) else fr
            val os = java.io.ByteArrayOutputStream()
            scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, os)
            os.toByteArray()
        }
    } catch (e: Exception) {
        null
    }

    fun publishVideo(bytes: ByteArray) {
        busy = true
        error = null
        scope.launch {
            val poster = withContext(Dispatchers.IO) { posterJpeg(bytes) }
            val posterUrl = poster?.let { upload(it, "status_poster.jpg", "image/jpeg") } ?: ""
            val url = upload(bytes, "status_video.mp4", "video/mp4")
            busy = false
            if (url == null) error = I18n.s(R.string.couldnt_upload_status_video_try_shorter)
            else post("", posterUrl, url, 0xFF000000)
        }
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val bytes = withContext(Dispatchers.IO) {
                try { ctx.contentResolver.openInputStream(uri)?.readBytes() } catch (e: Exception) { null }
            }
            if (bytes != null) pendingImage = bytes else error = I18n.s(R.string.cant_read_photo)
        }
    }

    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        pendingVideo = uri
    }

    // الكاميرا بترجّع نجاح/فشل بس، والملف اللي بنمرره هو اللي بيتكتب فيه
    val recordVideo = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) { ok: Boolean ->
        val u = captureUri
        if (ok && u != null) pendingVideo = u else {
            captureFile?.let { try { it.delete() } catch (_: Exception) { } }
            captureFile = null
            captureUri = null
        }
    }

    fun startRecording() {
        try {
            val f = File.createTempFile("status_rec_", ".mp4", ctx.cacheDir)
            captureFile = f
            captureUri = androidx.core.content.FileProvider.getUriForFile(
                ctx, ctx.packageName + ".fileprovider", f
            )
            recordVideo.launch(captureUri!!)
        } catch (e: Exception) {
            error = I18n.s(R.string.cant_open_camera)
        }
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(I18n.s(R.string.statuses), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(onClick = onClose) { Text(I18n.s(R.string.close)) }
                }
                StatusEntryRow(
                    enabled = !busy,
                    onText = { addText = true },
                    onImage = { pickImage.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    onVideo = { pickVideo.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
                    onRecord = { startRecording() }
                )
                if (busy) Text(I18n.s(R.string.uploading_status), fontSize = 12.sp)
                error?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
                Spacer(Modifier.height(8.dp))
                Text(I18n.s(R.string.statuses_disappear_after_24_hours_only), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                val users = byUser.filter { it.value.isNotEmpty() }.keys.sortedBy { if (it == myUid) "" else (names[it] ?: "~") }
                if (users.isEmpty()) Text(I18n.s(R.string.no_statuses_right_now))
                LazyColumn {
                    items(users) { uid ->
                        val list = byUser[uid].orEmpty()
                        Row(
                            Modifier.fillMaxWidth().clickable { viewing = list }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(44.dp).clip(CircleShape).background(Color(list.last().bg).copy(alpha = 1f)), contentAlignment = Alignment.Center) {
                                Text("${list.size}", color = com.creatix.chatapp.ui.theme.OnDark)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(if (uid == myUid) I18n.s(R.string.status) else (names[uid] ?: I18n.s(R.string.friend)))
                                    if (list.any { it.videoUrl.isNotBlank() }) {
                                        Spacer(Modifier.width(6.dp))
                                        Text("▶", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                Text(
                                    android.text.format.DateFormat.format("hh:mm a", list.last().at).toString(),
                                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // محرر الصور نفسه بتاع الشات جوه الحالة: قص/رسم/نص/ملصق قبل النشر
    pendingImage?.let { bytes ->
        ImageEditorDialog(
            source = bytes,
            onDone = { edited -> pendingImage = null; publishImage(edited) },
            onSkip = { pendingImage = null; publishImage(bytes) },
            onCancel = { pendingImage = null }
        )
    }

    // محرر الفيديو: قص المدة + نص أو رسم بيتحرق على الفيديو كله
    pendingVideo?.let { v ->
        VideoStatusEditorDialog(
            uri = v,
            onDone = { out ->
                pendingVideo = null
                captureFile?.let { try { it.delete() } catch (_: Exception) { } }
                captureFile = null
                captureUri = null
                publishVideo(out)
            },
            onCancel = {
                pendingVideo = null
                captureFile?.let { try { it.delete() } catch (_: Exception) { } }
                captureFile = null
                captureUri = null
            }
        )
    }

    if (addText) {
        var t by remember { mutableStateOf("") }
        var c by remember { mutableStateOf(statusColors[0]) }
        AlertDialog(
            onDismissRequest = { addText = false },
            title = { Text(I18n.s(R.string.text_status)) },
            text = {
                Column {
                    OutlinedTextField(value = t, onValueChange = { t = it.take(300) }, placeholder = { Text(I18n.s(R.string.write_status)) })
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        statusColors.forEach { col ->
                            Box(Modifier.size(if (c == col) 34.dp else 28.dp).clip(CircleShape).background(Color(col)).clickable { c = col })
                        }
                    }
                }
            },
            confirmButton = { TextButton(enabled = t.isNotBlank(), onClick = { post(t.trim(), "", "", c); addText = false }) { Text(I18n.s(R.string.post)) } },
            dismissButton = { TextButton(onClick = { addText = false }) { Text(I18n.s(R.string.cancel)) } }
        )
    }

    viewing?.let { list ->
        var idx by remember(list.firstOrNull()?.uid) { mutableStateOf(0) }
        val cur = list.getOrNull(idx)
        if (cur == null) { viewing = null } else Dialog(onDismissRequest = { viewing = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            val hasVideo = cur.videoUrl.isNotBlank()
            fun next() { if (idx + 1 < list.size) idx++ else viewing = null }
            Box(
                Modifier.fillMaxSize()
                    .background(if (cur.imageUrl.isBlank() && !hasVideo) Color(cur.bg) else com.creatix.chatapp.ui.theme.ScrimBlack)
                    .clickable { next() },
                contentAlignment = Alignment.Center
            ) {
                when {
                    hasVideo -> StatusVideo(cur.videoUrl, onEnded = { next() })
                    cur.imageUrl.isNotBlank() -> AsyncImage(
                        model = cur.imageUrl, contentDescription = null,
                        contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()
                    )
                }
                if (cur.text.isNotBlank()) Text(cur.text, color = com.creatix.chatapp.ui.theme.OnDark, fontSize = 26.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(32.dp))
                Column(Modifier.align(Alignment.TopStart).padding(16.dp)) {
                    Text("${idx + 1}/${list.size}  ${if (cur.uid == myUid) I18n.s(R.string.status) else cur.name}", color = com.creatix.chatapp.ui.theme.OnDark)
                }
                if (cur.uid == myUid) TextButton(
                    onClick = {
                        db.collection("users").document(myUid).collection("statuses").document(cur.id).delete()
                        viewing = null
                    },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp)
                ) { Text(I18n.s(R.string.delete_status), color = com.creatix.chatapp.ui.theme.OnDark) }
            }
        }
    }
}

/**
 * أزرار إنشاء الحالة: نص، صورة (بيفتح محرر الصور)، فيديو (بيفتح محرر الفيديو)، وتصوير.
 * FlowRow عشان الأربعة يفضلوا ظاهرين بالكامل حتى على أضيق شاشة.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StatusEntryRow(
    enabled: Boolean,
    onText: () -> Unit,
    onImage: () -> Unit,
    onVideo: () -> Unit,
    onRecord: () -> Unit
) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Button(onClick = onText, enabled = enabled) { Text(I18n.s(R.string.text_status)) }
        Button(onClick = onImage, enabled = enabled) { Text(I18n.s(R.string.photo_status)) }
        Button(onClick = onVideo, enabled = enabled) { Text(I18n.s(R.string.video_status)) }
        OutlinedButton(onClick = onRecord, enabled = enabled) { Text(I18n.s(R.string.camera_2)) }
    }
}

/**
 * تشغيل فيديو الحالة: بيشتغل لوحده، وبيرجع [onEnded] لما يخلص عشان نروح للحالة اللي بعده.
 * بيمر على نفس صلاحية الملفات (تسجيل الدخول) زي أي فيديو في الشات.
 */
@Composable
private fun StatusVideo(url: String, onEnded: () -> Unit) {
    val ctx = LocalContext.current
    val player = remember(url) {
        ExoPlayer.Builder(ctx)
            .setMediaSourceFactory(com.creatix.chatapp.util.AuthToken.mediaSourceFactory(ctx))
            .build().apply {
                setMediaItem(MediaItem.fromUri(Uri.parse(url)))
                playWhenReady = true
                prepare()
            }
    }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) onEnded()
            }
        }
        player.addListener(l)
        onDispose { player.removeListener(l); player.release() }
    }
    AndroidView(
        factory = { c ->
            PlayerView(c).apply {
                this.player = player
                useController = false
                isClickable = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
            }
        },
        modifier = Modifier.fillMaxSize()
    )
}
