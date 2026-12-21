package com.creatix.chatapp.ui.screens

import com.creatix.chatapp.util.friendlyError

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.creatix.chatapp.data.Sticker
import com.creatix.chatapp.data.StickerLibrary
import com.creatix.chatapp.data.StickerStore
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import com.creatix.chatapp.ui.theme.chatSwitchColors
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/**
 * صانع الملصقات: من صورة (مع قص الخلفية) أو من فيديو قصير بصوت.
 *
 * قص الخلفية بيستخدم ML Kit Subject Segmentation — بيشتغل على الجهاز، مجاني، من غير كارت.
 * أول استخدام بينزّل الموديل عن طريق Google Play services (شوية ميجا)، وبعد كده بيشتغل أوفلاين.
 *
 */
@Composable
fun StickerMakerScreen(
    onClose: () -> Unit,
    onSaved: (Sticker) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var original by remember { mutableStateOf<Bitmap?>(null) }
    var shown by remember { mutableStateOf<Bitmap?>(null) }
    var videoBytes by remember { mutableStateOf<ByteArray?>(null) }
    var videoMs by remember { mutableStateOf(0L) }
    var muteVideo by remember { mutableStateOf(false) }
    var videoHasSound by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    fun pickImageBytes(uri: Uri) {
        scope.launch {
            busy = true
            message = null
            try {
                val bmp = withContext(Dispatchers.IO) { prepareSquareBitmap(context, uri) }
                if (bmp == null) message = I18n.s(R.string.cant_read_photo_2) else {
                    original = bmp
                    shown = bmp
                }
            } finally {
                busy = false
            }
        }
    }

    // الفيديو المختار (أي حجم/مدة). المستخدم بيحدد ١٠ ثواني منه بالتايم لاين، وبعدها بنقصهم ونصغّرهم.
    var pickedVideo by remember { mutableStateOf<Uri?>(null) }
    var pickedDurationMs by remember { mutableStateOf(0L) }
    var trimStartMs by remember { mutableStateOf(0L) }
    var trimEndMs by remember { mutableStateOf(0L) }
    var startFrame by remember { mutableStateOf<Bitmap?>(null) }
    var cropAspect by remember { mutableStateOf(0) } // 0 أصلي، 1 مربع، 2 عمودي 9:16، 3 أفقي 16:9
    var cropPan by remember { mutableStateOf(0.5f) }
    var editingPicture by remember { mutableStateOf(false) }
    val clipLenMs = (trimEndMs - trimStartMs).coerceAtLeast(0L)

    fun pickVideoBytes(uri: Uri) {
        scope.launch {
            busy = true
            message = null
            try {
                val ms = withContext(Dispatchers.IO) { videoDuration(context, uri) }
                if (ms <= 0L) {
                    message = I18n.s(R.string.cant_read_video)
                } else {
                    pickedVideo = uri
                    pickedDurationMs = ms
                    trimStartMs = 0L
                    trimEndMs = minOf(10_000L, ms)
                    cropAspect = 0
                    cropPan = 0.5f
                    videoBytes = null
                    original = null
                    shown = null
                }
            } finally {
                busy = false
            }
        }
    }

    // صور معاينة أول وآخر لقطة في الجزء المختار
    LaunchedEffect(pickedVideo, trimStartMs) {
        val uri = pickedVideo ?: return@LaunchedEffect
        kotlinx.coroutines.delay(150)
        startFrame = withContext(Dispatchers.IO) { frameAt(context, uri, trimStartMs) }
    }

    fun trimAndKeep() {
        val uri = pickedVideo ?: return
        scope.launch {
            busy = true
            message = null
            try {
                val sf = startFrame
                val crop = cropRectFor(cropAspect, cropPan, sf?.width ?: 1, sf?.height ?: 1)
                val bytes = com.creatix.chatapp.util.MediaCompressor.trimToSticker(context, uri, trimStartMs, trimEndMs, crop, muteVideo)
                if (bytes == null) message = I18n.s(R.string.couldnt_prepare_part_video_try_another)
                else if (bytes.size > 15 * 1024 * 1024) message = I18n.s(R.string.part_still_too_big_after_compressing_try)
                else {
                    videoBytes = bytes
                    videoHasSound = !muteVideo
                    videoMs = clipLenMs
                    pickedVideo = null
                    startFrame = null
                }
            } finally {
                busy = false
            }
        }
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) pickImageBytes(uri)
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) pickVideoBytes(uri)
    }

    fun cutout() {
        val bmp = shown ?: return
        scope.launch {
            busy = true
            message = null
            try {
                val cut = removeBackground(bmp)
                if (cut == null) message = I18n.s(R.string.couldnt_cut_background_in_photo_try)
                else shown = cut
            } finally {
                busy = false
            }
        }
    }

    var askPublish by remember { mutableStateOf(false) }

    if (editingPicture && shown != null) {
        val png = remember(shown) {
            val o = ByteArrayOutputStream(); shown!!.compress(Bitmap.CompressFormat.PNG, 100, o); o.toByteArray()
        }
        ImageEditorDialog(
            source = png, asPng = true,
            onDone = { b ->
                editingPicture = false
                BitmapFactory.decodeByteArray(b, 0, b.size)?.let { shown = it }
            },
            onSkip = { editingPicture = false },
            onCancel = { editingPicture = false }
        )
    }

    fun pngBytes(bmp: Bitmap): ByteArray {
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        return out.toByteArray()
    }

    // خاص: بيتحفظ على التليفون بس، ومفيش أي رفع (بيترفع أول مرة بس تبعته في شات)
    fun savePrivate() {
        val bmp = shown
        val vid = videoBytes
        if (bmp == null && vid == null) return
        scope.launch {
            busy = true
            message = null
            try {
                val st = withContext(Dispatchers.IO) {
                    if (bmp != null) StickerStore.addPrivate(context, pngBytes(bmp), isVideo = false, hasSound = false)
                    else StickerStore.addPrivate(context, vid!!, isVideo = true, hasSound = videoHasSound)
                }
                onSaved(st)
            } catch (e: Exception) {
                message = I18n.s(R.string.couldnt_save_sticker, friendlyError(e, I18n.s(R.string.try_again_2)))
            } finally {
                busy = false
            }
        }
    }

    // عام: بيتنشر في المكتبة عن طريق الـ Worker (بيتحلل بـ Groq مرة واحدة)، وبيتحفظ عندك كمان
    fun publishPublic() {
        val bmp = shown
        val vid = videoBytes
        if (bmp == null && vid == null) return
        scope.launch {
            busy = true
            message = null
            try {
                val lib = if (bmp != null) StickerLibrary.publish(withContext(Dispatchers.IO) { pngBytes(bmp) })
                else {
                    if (vid!!.size > 6 * 1024 * 1024) throw Exception(I18n.s(R.string.video_sticker_over_6_mb_make_part_shorter))
                    val poster = withContext(Dispatchers.IO) { posterPng(context, vid) } ?: throw Exception(I18n.s(R.string.couldnt_grab_frame_video))
                    StickerLibrary.publishVideo(poster, vid)
                }
                val st = Sticker(id = lib.id, url = lib.url, isVideo = bmp == null, hasSound = bmp == null && videoHasSound)
                StickerStore.add(context, st)
                onSaved(st)
            } catch (e: Exception) {
                message = friendlyError(e, I18n.s(R.string.publishing_failed_try_again))
            } finally {
                busy = false
            }
        }
    }

    fun save() {
        if (shown != null || videoBytes != null) askPublish = true else savePrivate()
    }

    if (askPublish) {
        AlertDialog(
            onDismissRequest = { askPublish = false },
            title = { Text(I18n.s(R.string.publish_sticker_public_library)) },
            text = {
                Text(
                    I18n.s(R.string.public_anyone_in_app_can_find_use_its) +
                        I18n.s(R.string.just_its_saved_phone_only_isnt_sent_anyone)
                )
            },
            confirmButton = {
                TextButton(onClick = { askPublish = false; publishPublic() }) { Text(I18n.s(R.string.publish_library)) }
            },
            dismissButton = {
                TextButton(onClick = { askPublish = false; savePrivate() }) { Text(I18n.s(R.string.keep_only)) }
            }
        )
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .padding(12.dp),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(I18n.s(R.string.new_sticker), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(
                    I18n.s(R.string.photo_can_cut_background_any_video_pick_10),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(14.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = !busy,
                        onClick = {
                            imagePicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                    ) { Text(I18n.s(R.string.photo_gallery)) }
                    OutlinedButton(
                        enabled = !busy,
                        onClick = {
                            videoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                            )
                        }
                    ) { Text(I18n.s(R.string.short_video)) }
                }

                Spacer(Modifier.height(16.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    val bmp = shown
                    val vid = videoBytes
                    when {
                        bmp != null -> Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = I18n.s(R.string.sticker_preview),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize().padding(8.dp)
                        )
                        vid != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(if (videoHasSound) I18n.s(R.string.sticker_sound) else I18n.s(R.string.video_sticker_no_sound), style = MaterialTheme.typography.titleMedium)
                            Text(
                                I18n.s(R.string.sticker_size_line).format(videoMs / 1000.0, vid.size / 1024.0 / 1024.0),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                if (videoHasSound) I18n.s(R.string.plays_in_chat_makes_sound_soon_shows) else I18n.s(R.string.plays_in_chat_no_sound),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        else -> Text(I18n.s(R.string.nothing_picked_yet), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                if (pickedVideo != null) {
                    Spacer(Modifier.height(10.dp))
                    // معاينة أول لقطة مع مستطيل القص
                    val sf = startFrame
                    Box(
                        Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(10.dp)).background(com.creatix.chatapp.ui.theme.ScrimBlack),
                        contentAlignment = Alignment.Center
                    ) {
                        if (sf != null) {
                            Image(bitmap = sf.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                            val cr = cropRectFor(cropAspect, cropPan, sf.width, sf.height)
                            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                                val sc = minOf(size.width / sf.width, size.height / sf.height)
                                val dw = sf.width * sc; val dh = sf.height * sc
                                val ox = (size.width - dw) / 2f; val oy = (size.height - dh) / 2f
                                val l = ox + cr[0] * dw; val t = oy + cr[1] * dh; val r = ox + cr[2] * dw; val b = oy + cr[3] * dh
                                val dim = com.creatix.chatapp.ui.theme.ScrimBlack.copy(alpha = 0.55f)
                                drawRect(dim, androidx.compose.ui.geometry.Offset(ox, oy), androidx.compose.ui.geometry.Size(dw, t - oy))
                                drawRect(dim, androidx.compose.ui.geometry.Offset(ox, b), androidx.compose.ui.geometry.Size(dw, oy + dh - b))
                                drawRect(dim, androidx.compose.ui.geometry.Offset(ox, t), androidx.compose.ui.geometry.Size(l - ox, b - t))
                                drawRect(dim, androidx.compose.ui.geometry.Offset(r, t), androidx.compose.ui.geometry.Size(ox + dw - r, b - t))
                                drawRect(com.creatix.chatapp.ui.theme.OnDark, androidx.compose.ui.geometry.Offset(l, t), androidx.compose.ui.geometry.Size(r - l, b - t),
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(3f))
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(I18n.s(R.string.original_shape), I18n.s(R.string.square), I18n.s(R.string.portrait_9_16), I18n.s(R.string.landscape_16_9)).forEachIndexed { i, label ->
                            FilterChip(selected = cropAspect == i, onClick = { cropAspect = i }, label = { Text(label) })
                        }
                    }
                    if (cropAspect != 0) {
                        Text(I18n.s(R.string.move_crop_area), style = MaterialTheme.typography.bodySmall)
                        Slider(value = cropPan, onValueChange = { cropPan = it }, valueRange = 0f..1f, enabled = !busy)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(I18n.s(R.string.mute_sticker), Modifier.weight(1f))
                        Switch(colors = chatSwitchColors(), checked = muteVideo, onCheckedChange = { muteVideo = it }, enabled = !busy)
                    }
                    VideoTimeline(
                        uri = pickedVideo!!, durationMs = pickedDurationMs,
                        startMs = trimStartMs, endMs = trimEndMs, maxSpanMs = 10_000L, enabled = !busy,
                        onChange = { s0, e0 -> trimStartMs = s0; trimEndMs = e0 }
                    )
                    Text(
                        I18n.s(R.string.selected_part, fmtTime(trimStartMs), fmtTime(trimEndMs)) +
                            " " + I18n.s(R.string.seconds_of_max_10_seconds, "%.1f".format(clipLenMs / 1000.0), fmtTime(pickedDurationMs)),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(6.dp))
                    Button(enabled = !busy, onClick = { trimAndKeep() }) { Text(I18n.s(R.string.use_part)) }
                }

                if (shown != null) {
                    Spacer(Modifier.height(10.dp))
                    StickerToolsRow(
                        enabled = !busy,
                        canRestore = original != null,
                        onCutout = { cutout() },
                        onEdit = { editingPicture = true },
                        onRestore = { shown = original }
                    )
                }

                message?.let {
                    Spacer(Modifier.height(10.dp))
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }

                if (busy) {
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(I18n.s(R.string.processing), style = MaterialTheme.typography.bodySmall)
                    }
                }

                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !busy && pickedVideo == null && (shown != null || videoBytes != null),
                        onClick = { save() },
                        modifier = Modifier.weight(1f)
                    ) { Text(I18n.s(R.string.save_sticker_2)) }
                    TextButton(enabled = !busy, onClick = onClose) { Text(I18n.s(R.string.cancel)) }
                }
            }
        }
    }
}

/** بيقرا الصورة، بيقصها مربع من النص، وبيصغّرها لـ 512 بكسل. */
private fun prepareSquareBitmap(context: android.content.Context, uri: Uri): Bitmap? {
    return try {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val side = minOf(bmp.width, bmp.height)
        if (side <= 0) return null
        val square = Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side)
        if (side > 512) Bitmap.createScaledBitmap(square, 512, 512, true) else square
    } catch (e: Exception) {
        null
    }
}

private fun videoDuration(context: android.content.Context, uri: Uri): Long {
    val r = MediaMetadataRetriever()
    return try {
        r.setDataSource(context, uri)
        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
    } catch (e: Exception) { 0L } finally { try { r.release() } catch (_: Exception) { } }
}

private fun posterPng(context: android.content.Context, bytes: ByteArray): ByteArray? {
    val f = java.io.File.createTempFile("poster_", ".mp4", context.cacheDir)
    return try {
        f.writeBytes(bytes)
        val r = android.media.MediaMetadataRetriever()
        try {
            r.setDataSource(f.absolutePath)
            val bmp = r.getFrameAtTime(300_000L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: r.getFrameAtTime(0L) ?: return null
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.PNG, 90, out)
            out.toByteArray()
        } finally { try { r.release() } catch (_: Exception) {} }
    } catch (e: Exception) { null } finally { f.delete() }
}

private fun frameAt(context: android.content.Context, uri: Uri, ms: Long): Bitmap? {
    val r = MediaMetadataRetriever()
    return try {
        r.setDataSource(context, uri)
        val f = r.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
        val w = 320
        if (f.width > w) Bitmap.createScaledBitmap(f, w, (f.height * w / f.width).coerceAtLeast(1), true) else f
    } catch (e: Exception) { null } finally { try { r.release() } catch (_: Exception) { } }
}

private fun fmtTime(ms: Long): String = "%d:%02d".format(ms / 60000, (ms / 1000) % 60)

/**
 * قص الخلفية: بناخد قناع الثقة من ML Kit ونشيل البكسلات اللي برّه الشخص (ألفا = 0).
 * بيرجع null لو الموديل مش متاح أو الصورة صعبة — الشاشة بتقول للمستخدم يجرب صورة تانية.
 */
private suspend fun removeBackground(bitmap: Bitmap): Bitmap? = withContext(Dispatchers.Default) {
    var segmenter: com.google.mlkit.vision.segmentation.subject.SubjectSegmenter? = null
    try {
        val options = SubjectSegmenterOptions.Builder()
            .enableForegroundBitmap()
            .build()
        segmenter = SubjectSegmentation.getClient(options)
        val result = segmenter.process(InputImage.fromBitmap(bitmap, 0)).await()
        val fg = result.foregroundBitmap ?: return@withContext null
        val cut = if (fg === bitmap) bitmap.copy(Bitmap.Config.ARGB_8888, true) else fg
        if (cut == null) return@withContext null
        val side = minOf(cut.width, cut.height)
        if (side <= 0) return@withContext null
        val square = if (cut.width == side && cut.height == side) cut else
            Bitmap.createBitmap(cut, (cut.width - side) / 2, (cut.height - side) / 2, side, side)
        if (side > 512) Bitmap.createScaledBitmap(square, 512, 512, true) else square
    } catch (e: Exception) {
        null
    } finally {
        try { segmenter?.close() } catch (_: Exception) { }
    }
}
