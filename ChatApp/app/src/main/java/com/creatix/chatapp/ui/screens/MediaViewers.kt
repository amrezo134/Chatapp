package com.creatix.chatapp.ui.screens

import com.creatix.chatapp.ui.components.TipIconButton
import com.creatix.chatapp.R
import androidx.compose.ui.res.painterResource
import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.creatix.chatapp.util.fileNameFromUrl
import com.creatix.chatapp.util.rememberFileDownloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.creatix.chatapp.ui.theme.onSentBubble
import com.creatix.chatapp.i18n.I18n

/**
 * شريط علوي واحد لكل الفيوورز: قفل على الشمال، اسم الملف في النص، والشغلات على اليمين.
 * كل زرار في دايرة هادية شفافة عشان يبان فوق أي صورة أو فيديو.
 */
@Composable
private fun ViewerTopBar(
    title: String,
    onClose: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(com.creatix.chatapp.ui.theme.ScrimBlack.copy(alpha = 0.55f))
            .statusBarsPadding()
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ViewerCircleButton(R.drawable.ic_app_close, I18n.s(R.string.close), onClose)
        Spacer(Modifier.width(12.dp))
        Text(
            text = title,
            color = com.creatix.chatapp.ui.theme.OnDark.copy(alpha = 0.85f),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        actions()
    }
}

@Composable
private fun ViewerCircleButton(icon: Int, label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(com.creatix.chatapp.ui.theme.OnDark.copy(alpha = 0.10f)),
        contentAlignment = Alignment.Center
    ) {
        TipIconButton(
            icon = icon,
            label = label,
            onClick = onClick,
            tint = com.creatix.chatapp.ui.theme.OnDark,
            size = 44.dp,
            iconSize = 22.dp
        )
    }
}

/**
 * فيوور صور بملء الشاشة: تكبير بالإصبعين، دبل تاب يكبّر ويرجّع، وتحميل من فوق.
 */
@Composable
fun ImageViewerDialog(url: String, onDismiss: () -> Unit, noCache: Boolean = false) {
    var scale by remember { mutableStateOf(1f) }
    var offsetX by remember { mutableStateOf(0f) }
    var offsetY by remember { mutableStateOf(0f) }
    val download = rememberFileDownloader()
    val fileName = remember(url) { fileNameFromUrl(url, "image.jpg") }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(com.creatix.chatapp.ui.theme.ScrimBlack)
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 5f)
                        if (scale <= 1.02f) {
                            offsetX = 0f
                            offsetY = 0f
                        } else {
                            offsetX += pan.x
                            offsetY += pan.y
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (scale > 1.02f) {
                                scale = 1f
                                offsetX = 0f
                                offsetY = 0f
                            } else {
                                scale = 2.5f
                            }
                        }
                    )
                }
        ) {
            FittedImage(
                // صور «مرة واحدة» ما بتتحفظش لا في الذاكرة ولا على القرص
                model = if (noCache) ImageRequest.Builder(LocalContext.current)
                    .data(url)
                    .diskCachePolicy(CachePolicy.DISABLED)
                    .memoryCachePolicy(CachePolicy.DISABLED)
                    .build() else url,
                contentDescription = null,
                modifier = Modifier.graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offsetX,
                    translationY = offsetY
                )
            )
            ViewerTopBar(title = fileName, onClose = onDismiss) {
                ViewerCircleButton(R.drawable.ic_app_download, I18n.s(R.string.download_photo)) {
                    download(url, fileName)
                }
            }
        }
    }
}


/**
 * صورة بتاخد أكبر مساحة ممكنة من الشاشة بنفس نسبتها، في الطول والعرض.
 * المقاس بيتحسب من مساحة العرض الحقيقية (BoxWithConstraints) وبيتعاد حسابه لوحده
 * لما الشاشة تتقلب أو مساحة الفيوور تتغير، عشان الصورة متبقاش شرطة رفيعة.
 */
@Composable
fun FittedImage(
    model: Any?,
    contentDescription: String? = null,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val boxW = maxWidth
        val boxH = maxHeight
        var aspect by remember(model) { mutableStateOf(0f) }
        val fitted = if (aspect > 0f && boxW > 0.dp && boxH > 0.dp) {
            val boxAspect = boxW / boxH
            if (boxAspect > aspect) {
                Modifier.height(boxH).width(boxH * aspect)
            } else {
                Modifier.width(boxW).height(boxW / aspect)
            }
        } else {
            Modifier.fillMaxSize()
        }
        AsyncImage(
            model = model,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            onSuccess = { st ->
                val sz = st.painter.intrinsicSize
                if (sz.width > 1f && sz.height > 1f) aspect = sz.width / sz.height
            },
            modifier = Modifier.align(Alignment.Center).then(fitted)
        )
    }
}

/**
 * مشغل فيديو بملء الشاشة باستخدام ExoPlayer (Media3).
 */
@Composable
fun VideoPlayerDialog(url: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val download = rememberFileDownloader()
    val fileName = remember(url) { fileNameFromUrl(url, "video.mp4") }
    val exoPlayer = remember {
        ExoPlayer.Builder(context).setMediaSourceFactory(com.creatix.chatapp.util.AuthToken.mediaSourceFactory(context)).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.parse(url)))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(Unit) {
        onDispose { exoPlayer.release() }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(modifier = Modifier.fillMaxSize().background(com.creatix.chatapp.ui.theme.ScrimBlack)) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = true
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
            Column(modifier = Modifier.fillMaxSize()) {
                ViewerTopBar(title = fileName, onClose = onDismiss) {
                    ViewerCircleButton(R.drawable.ic_app_download, I18n.s(R.string.download_video)) {
                        download(url, fileName)
                    }
                }
                Spacer(Modifier.weight(1f))
            }
        }
    }
}

/**
 * المستندات (PDF / Word / Excel / PowerPoint...) مش بتتعرض جوه التطبيق:
 * الملف بيتحفظ في التنزيلات وبتفتحه من هناك، عشان مفيش رفع للملف لأي خدمة عرض خارجية.
 */
@Composable
fun DocumentViewerDialog(url: String, fileName: String, onDismiss: () -> Unit) {
    val download = rememberFileDownloader()
    val name = fileName.ifBlank { I18n.s(R.string.document) }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(20.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_app_folder),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(26.dp)
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = name,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = I18n.s(R.string.file_saved_in_downloads_folder_open_there),
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) {
                    Text(I18n.s(R.string.cancel), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Button(
                    onClick = { download(url, fileName.ifBlank { "document" }); onDismiss() },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = com.creatix.chatapp.ui.theme.AccentGreen,
                        contentColor = com.creatix.chatapp.ui.theme.OnAccent
                    )
                ) {
                    Text(I18n.s(R.string.download), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/**
 * مشغل صوت مضمّن جوه فقاعة الرسالة (تشغيل/إيقاف + شريط تقدّم + الوقت).
 */
/**
 * نسخة محلية من الرسالة الصوتية عشان تشتغل تاني من غير نت.
 * الملف بيتحفظ في cacheDir/audio_cache باسم مشتق من الرابط.
 */
private fun cacheAudioFile(url: String, file: java.io.File) {
    try {
        if (file.exists() && file.length() > 0) return
        val b = okhttp3.Request.Builder().url(url)
        com.creatix.chatapp.util.AuthToken.headersFor(url).forEach { (k, v) -> b.header(k, v) }
        okhttp3.OkHttpClient().newCall(b.build()).execute().use { r ->
            if (!r.isSuccessful) return
            file.parentFile?.mkdirs()
            val body = r.body ?: return
            body.byteStream().use { input -> file.outputStream().use { input.copyTo(it) } }
        }
    } catch (_: Exception) { }
}

@Composable
fun AudioPlayerBubble(url: String, isMine: Boolean, fileName: String = "") {
    val context = LocalContext.current
    val download = rememberFileDownloader()
    val scope = rememberCoroutineScope()
    // نسخة محلية للصوت: أول تشغيل بينزّلها في الخلفية، وبعدها بتشتغل أوفلاين
    val audioFile = remember(url) {
        java.io.File(context.cacheDir, "audio_cache/" + Integer.toHexString(url.hashCode()) + ".audio")
    }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var isPrepared by remember { mutableStateOf(false) }
    var currentPos by remember { mutableStateOf(0) }
    var duration by remember { mutableStateOf(0) }

    DisposableEffect(url) {
        onDispose {
            mediaPlayer?.release()
            mediaPlayer = null
        }
    }

    LaunchedEffect(isPlaying) {
        while (isPlaying) {
            currentPos = mediaPlayer?.currentPosition ?: 0
            delay(200)
        }
    }

    fun formatMs(ms: Int): String {
        val totalSec = ms / 1000
        val m = totalSec / 60
        val s = totalSec % 60
        return String.format("%d:%02d", m, s)
    }

    val tint = if (isMine) MaterialTheme.colorScheme.onSentBubble else MaterialTheme.colorScheme.onSurface

    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.widthIn(min = 160.dp)) {
        IconButton(
            onClick = {
                val mp = mediaPlayer
                if (mp == null) {
                    val newMp = MediaPlayer().apply {
                        if (audioFile.exists() && audioFile.length() > 0) {
                            setDataSource(audioFile.absolutePath)
                        } else {
                            setDataSource(context, Uri.parse(url), com.creatix.chatapp.util.AuthToken.headersFor(url))
                            scope.launch(Dispatchers.IO) { cacheAudioFile(url, audioFile) }
                        }
                        setOnPreparedListener {
                            isPrepared = true
                            duration = it.duration
                            it.start()
                            isPlaying = true
                        }
                        setOnCompletionListener {
                            isPlaying = false
                            currentPos = 0
                            it.seekTo(0)
                        }
                        prepareAsync()
                    }
                    mediaPlayer = newMp
                } else if (isPrepared) {
                    if (mp.isPlaying) {
                        mp.pause()
                        isPlaying = false
                    } else {
                        mp.start()
                        isPlaying = true
                    }
                }
            },
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(tint.copy(alpha = 0.15f))
        ) {
            Icon(
                painter = painterResource(
                    if (isPlaying) R.drawable.ic_app_pause else R.drawable.ic_app_play
                ),
                contentDescription = if (isPlaying) I18n.s(R.string.pause) else I18n.s(R.string.play),
                tint = tint,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            val prog = if (duration > 0) currentPos.toFloat() / duration.toFloat() else 0f
            val bars = remember(url) {
                val r = java.util.Random(url.hashCode().toLong())
                List(32) { 0.25f + r.nextFloat() * 0.75f }
            }
            androidx.compose.foundation.Canvas(
                modifier = Modifier
                    .fillMaxWidth().height(26.dp)
                    .pointerInput(isPrepared, duration) {
                        detectTapGestures { off ->
                            val mp = mediaPlayer
                            if (mp != null && isPrepared && duration > 0) {
                                val t = (off.x / size.width * duration).toInt()
                                mp.seekTo(t); currentPos = t
                            }
                        }
                    }
            ) {
                val w = size.width / bars.size
                bars.forEachIndexed { i, h ->
                    val played = (i + 0.5f) / bars.size <= prog
                    val bh = size.height * h
                    drawRoundRect(
                        color = if (played) tint else tint.copy(alpha = 0.3f),
                        topLeft = androidx.compose.ui.geometry.Offset(i * w + w * 0.2f, (size.height - bh) / 2f),
                        size = androidx.compose.ui.geometry.Size(w * 0.6f, bh),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.3f)
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = if (isPrepared) "${formatMs(currentPos)} / ${formatMs(duration)}" else I18n.s(R.string.voice_note_2),
                fontSize = 11.sp,
                color = tint.copy(alpha = 0.85f)
            )
        }
        var speed by remember(url) { mutableStateOf(1f) }
        TextButton(
            onClick = {
                speed = when (speed) { 1f -> 1.5f; 1.5f -> 2f; else -> 1f }
                val mp = mediaPlayer
                if (mp != null && isPrepared && android.os.Build.VERSION.SDK_INT >= 23) {
                    try {
                        val wasPlaying = mp.isPlaying
                        mp.playbackParams = mp.playbackParams.setSpeed(speed)
                        if (!wasPlaying) mp.pause()
                    } catch (_: Exception) {}
                }
            },
            contentPadding = PaddingValues(horizontal = 4.dp),
            modifier = Modifier.height(32.dp)
        ) { Text(if (speed == 1f) "1x" else if (speed == 1.5f) "1.5x" else "2x", fontSize = 11.sp, color = tint) }
        TipIconButton(
            icon = R.drawable.ic_app_download,
            label = I18n.s(R.string.download_clip),
            onClick = { download(url, fileName.ifBlank { fileNameFromUrl(url, "audio.m4a") }) },
            tint = tint,
            size = 32.dp,
            iconSize = 18.dp
        )
    }
}
