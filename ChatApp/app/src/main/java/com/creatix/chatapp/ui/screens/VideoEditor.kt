package com.creatix.chatapp.ui.screens

import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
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
import com.creatix.chatapp.ui.components.EditorTopBar
import com.creatix.chatapp.ui.theme.AccentGreen
import com.creatix.chatapp.ui.theme.ErrorRedDark
import com.creatix.chatapp.ui.theme.OnDark
import com.creatix.chatapp.ui.theme.OnDarkMuted
import com.creatix.chatapp.ui.theme.ScrimBlack
import com.creatix.chatapp.util.MediaCompressor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/** بيانات الفيديو اللي المحرر محتاجها: المدة، ومقاس العرض زي ما بيتشاف على الشاشة، وكادر الترميز */
data class VideoInfo(
    val durationMs: Long,
    val displayW: Int,
    val displayH: Int,
    val frameW: Int,
    val frameH: Int
)

/** أطول مدة لحالة فيديو (٦٠ ثانية): حد تجربة استخدام، مش تقدير للحجم */
const val STATUS_VIDEO_MAX_MS = 60_000L

/** نفس حد الرفع الفعلي على السيرفر (٢٠ ميجا) — بنقيس الملف الناتج نفسه مش بنقدّر من المدة */
const val STATUS_MAX_BYTES = 20L * 1024 * 1024

/** بيقرا مدة الفيديو ومقاسه، وبيحوّل للمقاس اللي بيتشاف لو الملف متسجل بلف (فيديو طولي من الموبايل) */
fun readVideoInfo(context: android.content.Context, uri: Uri): VideoInfo? {
    val r = MediaMetadataRetriever()
    return try {
        r.setDataSource(context, uri)
        val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
        val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
        val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        if (dur <= 0L || w <= 0 || h <= 0) null else {
            val swap = rot % 180 != 0
            VideoInfo(dur, if (swap) h else w, if (swap) w else h, w, h)
        }
    } catch (e: Exception) {
        null
    } finally {
        try { r.release() } catch (_: Exception) { }
    }
}

/** نص المدة زي 0:07 */
internal fun videoTime(ms: Long) = "%d:%02d".format(ms / 60000, (ms / 1000) % 60)

/**
 * محرر فيديو الحالة: قص المدة بشريط، وتكتب نص أو ترسم خط، والرسم بيتحرق على الفيديو كله.
 * اللي بيتعرض في المعاينة هو نفسه اللي بيتحرق (نفس كود الرسم في الحالتين).
 */
@Composable
fun VideoStatusEditorDialog(
    uri: Uri,
    onDone: (ByteArray) -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<VideoInfo?>(null) }
    var failed by remember { mutableStateOf(false) }
    var startMs by remember { mutableStateOf(0L) }
    var endMs by remember { mutableStateOf(0L) }
    val strokes = remember { mutableStateListOf<EStroke>() }
    val texts = remember { mutableStateListOf<EText>() }
    val redoStack = remember { mutableStateListOf<() -> Unit>() }
    var mode by remember { mutableStateOf(EMode.DRAW) }
    var color by remember { mutableStateOf(EditToolState.color) }
    var thick by remember { mutableStateOf(EditToolState.thick) }
    var askText by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(uri) {
        val i = withContext(Dispatchers.IO) { readVideoInfo(context, uri) }
        if (i == null) failed = true else { info = i; startMs = 0L; endMs = i.durationMs }
    }

    fun undo() {
        when {
            strokes.isNotEmpty() -> { val s = strokes.removeAt(strokes.lastIndex); redoStack.add { strokes.add(s) } }
            texts.isNotEmpty() -> { val t = texts.removeAt(texts.lastIndex); redoStack.add { texts.add(t) } }
        }
    }

    fun redo() {
        if (redoStack.isNotEmpty()) redoStack.removeAt(redoStack.lastIndex).invoke()
    }

    fun save() {
        val i = info ?: return
        if (busy) return
        busy = true
        error = null
        scope.launch {
            val s = startMs
            val e = if (endMs > startMs) endMs else i.durationMs
            val hasArt = strokes.isNotEmpty() || texts.isNotEmpty()
            val art: (android.graphics.Canvas, Int, Int) -> Unit = { c, w, h ->
                drawOverlays(c, w, h, strokes.toList(), texts.toList())
            }
            val draw: ((android.graphics.Canvas, Int, Int) -> Unit)? = if (hasArt) art else null
            val out = MediaCompressor.trimVideoWithOverlay(
                context, uri, s, e, i.displayW, i.displayH, draw
            )
            busy = false
            if (out == null) {
                error = I18n.s(R.string.cant_prepare_video_try_shorter_video)
            } else if (out.size > STATUS_MAX_BYTES) {
                // الحجم الفعلي للملف الناتج، مش تقدير
                val mb = (out.size / (1024 * 1024)).coerceAtLeast(1)
                error = I18n.s(R.string.video_came_out_mb_limit_20_mb_trim_shorter, mb)
            } else {
                onDone(out)
            }
        }
    }

    if (failed) {
        Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize(), color = ScrimBlack) {
                Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
                    Text(I18n.s(R.string.cant_open_video), color = OnDark, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = onCancel) { Text(I18n.s(R.string.back)) }
                }
            }
        }
        return
    }

    val i = info
    Dialog(
        onDismissRequest = { if (!busy) onCancel() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(Modifier.fillMaxSize(), color = ScrimBlack) {
            if (i == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                return@Surface
            }
            VideoEditorChrome(
                preview = { m ->
                    VideoOverlayPreview(
                        uri = uri,
                        info = i,
                        strokes = strokes,
                        texts = texts,
                        mode = mode,
                        color = color,
                        thick = thick,
                        modifier = m,
                        onColor = { color = it },
                        onBeforeEdit = { redoStack.clear() }
                    )
                },
                trimBar = {
                    VideoTimeline(
                        uri = uri,
                        durationMs = i.durationMs,
                        startMs = startMs,
                        endMs = if (endMs > startMs) endMs else i.durationMs,
                        maxSpanMs = minOf(i.durationMs, STATUS_VIDEO_MAX_MS),
                        enabled = !busy,
                        onChange = { s, e -> startMs = s; endMs = e }
                    )
                },
                mode = mode,
                color = color,
                thick = thick,
                canUndo = strokes.isNotEmpty() || texts.isNotEmpty(),
                busy = busy,
                error = error,
                clipLabel = I18n.s(R.string.from_to, videoTime(startMs), videoTime(if (endMs > startMs) endMs else i.durationMs)) +
                    " (${videoTime((if (endMs > startMs) endMs else i.durationMs) - startMs)})",
                onCancel = { if (!busy) onCancel() },
                onUndo = { undo() },
                onRedo = { redo() },
                onSave = { save() },
                onDraw = { mode = EMode.DRAW },
                onText = { mode = EMode.TEXT; askText = true },
                onClear = {
                    redoStack.clear(); strokes.clear(); texts.clear()
                },
                onColor = { c -> color = c; EditToolState.color = c },
                onThick = { t -> thick = t; EditToolState.thick = t }
            )
        }
    }

    if (askText) {
        var t by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { askText = false },
            title = { Text(I18n.s(R.string.text_video)) },
            text = {
                OutlinedTextField(
                    value = t,
                    onValueChange = { t = it.take(120) },
                    placeholder = { Text(I18n.s(R.string.type_text_2)) }
                )
            },
            confirmButton = {
                TextButton(enabled = t.isNotBlank(), onClick = {
                    redoStack.clear()
                    texts.add(EText(t.trim(), color).also { it.size = 0.09f; it.y = 0.5f })
                    askText = false
                    mode = EMode.TEXT
                }) { Text(I18n.s(R.string.ok_2)) }
            },
            dismissButton = { TextButton(onClick = { askText = false }) { Text(I18n.s(R.string.cancel)) } }
        )
    }
}

/**
 * هيكل المحرر: معاينة (أو صورة ثابتة في الاختبارات) + شريط الأدوات + شريط القص + الحفظ.
 * منفصل عن المعاينة الحية عشان ينفع يترندر ويتشاف من غير مشغل فيديو.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VideoEditorChrome(
    preview: @Composable (Modifier) -> Unit,
    trimBar: @Composable () -> Unit,
    mode: EMode,
    color: Int,
    thick: Float,
    canUndo: Boolean,
    busy: Boolean,
    error: String?,
    clipLabel: String,
    onCancel: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSave: () -> Unit,
    onDraw: () -> Unit,
    onText: () -> Unit,
    onClear: () -> Unit,
    onColor: (Int) -> Unit,
    onThick: (Float) -> Unit
) {
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
        .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal))) {
        EditorTopBar(
            onCancel = onCancel,
            onUndo = { if (canUndo) onUndo() },
            onRedo = onRedo,
            onSave = onSave
        )
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            preview(Modifier.fillMaxSize())
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(clipLabel, color = OnDarkMuted, fontSize = 11.sp)
            Spacer(Modifier.weight(1f))
            Text(
                I18n.s(R.string.max_length, videoTime(STATUS_VIDEO_MAX_MS)),
                color = OnDarkMuted, fontSize = 10.sp, maxLines = 1
            )
        }
        trimBar()
        if (mode == EMode.DRAW) {
            // FlowRow: الأدوات بتلف على سطر تاني بدل ما تتقص من الجناب على أي عرض شاشة
            FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PALETTE.forEach { c ->
                    Box(
                        Modifier.size(26.dp).clip(CircleShape).background(Color(c))
                            .border(
                                if (c == color) 3.dp else 1.dp,
                                if (c == color) AccentGreen else OnDark.copy(alpha = 0.45f),
                                CircleShape
                            )
                            .clickable { onColor(c) }
                    )
                }
                listOf(0.006f to I18n.s(R.string.thin), 0.012f to I18n.s(R.string.medium), 0.024f to I18n.s(R.string.thick)).forEach { (w, label) ->
                    FilterChip(selected = thick == w, onClick = { onThick(w) }, label = { Text(label, fontSize = 11.sp) })
                }
            }
        }
        if (mode == EMode.TEXT) {
            com.creatix.chatapp.ui.components.TextColorRow(
                palette = PALETTE,
                selected = color,
                onPick = { c -> onColor(c) }
            )
        }
        error?.let {
            Text(it, color = ErrorRedDark, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp))
        }
        if (busy) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(I18n.s(R.string.preparing_video), color = OnDark, fontSize = 12.sp)
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.Top
        ) {
            EditorToolTile(com.creatix.chatapp.R.drawable.ic_app_brush, I18n.s(R.string.draw), mode == EMode.DRAW, onDraw)
            EditorToolTile(com.creatix.chatapp.R.drawable.ic_app_text, I18n.s(R.string.text), mode == EMode.TEXT, onText)
            EditorToolTile(com.creatix.chatapp.R.drawable.ic_app_trash, I18n.s(R.string.erase), false, onClear)
        }
    }
}

/** معاينة الفيديو مع الرسم فوقه — نفس كود الرسم اللي بيحرق على الملف */
@Composable
private fun VideoOverlayPreview(
    uri: Uri,
    info: VideoInfo,
    strokes: SnapshotStateList<EStroke>,
    texts: SnapshotStateList<EText>,
    mode: EMode,
    color: Int,
    thick: Float,
    modifier: Modifier,
    onColor: (Int) -> Unit,
    onBeforeEdit: () -> Unit
) {
    val context = LocalContext.current
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var selected by remember { mutableStateOf<EText?>(null) }
    val aspect = if (info.displayH > 0) info.displayW.toFloat() / info.displayH else 1f

    val player = remember(uri) {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(com.creatix.chatapp.util.AuthToken.mediaSourceFactory(context))
            .build().apply {
                setMediaItem(MediaItem.fromUri(uri))
                repeatMode = Player.REPEAT_MODE_ONE
                volume = 0f
                playWhenReady = true
                prepare()
            }
    }
    DisposableEffect(player) { onDispose { player.release() } }

    Box(modifier, contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .aspectRatio(aspect)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.Black)
                .onSizeChanged { boxSize = it }
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        this.player = player
                        useController = false
                        isClickable = false
                        isFocusable = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setShutterBackgroundColor(android.graphics.Color.BLACK)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
            Canvas(
                Modifier.fillMaxSize().pointerInput(mode, color, thick, boxSize) {
                    if (boxSize.width <= 0 || boxSize.height <= 0) return@pointerInput
                    val w = boxSize.width.toFloat()
                    val h = boxSize.height.toFloat()
                    fun norm(p: Offset) = Offset((p.x / w).coerceIn(0f, 1f), (p.y / h).coerceIn(0f, 1f))
                    when (mode) {
                        EMode.DRAW -> detectDragGestures(
                            onDragStart = { p ->
                                onBeforeEdit()
                                strokes.add(EStroke(color, thick).also { it.pts.add(norm(p)) })
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                strokes.lastOrNull()?.pts?.add(norm(change.position))
                            }
                        )
                        EMode.TEXT -> {
                            var target: EText? = null
                            detectDragGestures(
                                onDragStart = { p ->
                                    val n = norm(p)
                                    target = texts.minByOrNull { hitScore(it, n.x, n.y, h / w) }
                                    selected = target
                                },
                                onDrag = { change, drag ->
                                    change.consume()
                                    val t = target ?: return@detectDragGestures
                                    t.x = (t.x + drag.x / w).coerceIn(0f, 1f)
                                    t.y = (t.y + drag.y / h).coerceIn(0f, 1f)
                                }
                            )
                        }
                        else -> Unit
                    }
                }
            ) {
                drawIntoCanvas { c ->
                    drawOverlays(c.nativeCanvas, size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1), strokes, texts)
                }
            }
        }
    }
}
