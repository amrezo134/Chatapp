package com.creatix.chatapp.ui.screens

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
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    fun pickImageBytes(uri: Uri) {
        scope.launch {
            busy = true
            message = null
            try {
                val bmp = withContext(Dispatchers.IO) { prepareSquareBitmap(context, uri) }
                if (bmp == null) message = "مش قادر أقرا الصورة دي" else {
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
    var trimStartMs by remember { mutableStateOf(0f) }
    var startFrame by remember { mutableStateOf<Bitmap?>(null) }
    var endFrame by remember { mutableStateOf<Bitmap?>(null) }
    val clipLenMs = minOf(10_000L, pickedDurationMs)

    fun pickVideoBytes(uri: Uri) {
        scope.launch {
            busy = true
            message = null
            try {
                val ms = withContext(Dispatchers.IO) { videoDuration(context, uri) }
                if (ms <= 0L) {
                    message = "مش قادر أقرا الفيديو ده"
                } else {
                    pickedVideo = uri
                    pickedDurationMs = ms
                    trimStartMs = 0f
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
        val st = trimStartMs.toLong()
        val en = st + clipLenMs
        startFrame = withContext(Dispatchers.IO) { frameAt(context, uri, st) }
        endFrame = withContext(Dispatchers.IO) { frameAt(context, uri, (en - 200).coerceAtLeast(st)) }
    }

    fun trimAndKeep() {
        val uri = pickedVideo ?: return
        scope.launch {
            busy = true
            message = null
            try {
                val st = trimStartMs.toLong()
                val bytes = com.creatix.chatapp.util.MediaCompressor.trimToSticker(context, uri, st, st + clipLenMs)
                if (bytes == null) message = "معرفتش أجهّز الجزء ده من الفيديو، جرب فيديو تاني"
                else if (bytes.size > 15 * 1024 * 1024) message = "الجزء ده لسه كبير بعد التصغير، جرب جزء تاني"
                else {
                    videoBytes = bytes
                    videoMs = clipLenMs
                    pickedVideo = null
                    startFrame = null
                    endFrame = null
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
                if (cut == null) message = "مقدرتش أقص الخلفية في الصورة دي، جرب صورة تانية"
                else shown = cut
            } finally {
                busy = false
            }
        }
    }

    var askPublish by remember { mutableStateOf(false) }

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
                    else StickerStore.addPrivate(context, vid!!, isVideo = true, hasSound = true)
                }
                onSaved(st)
            } catch (e: Exception) {
                message = "ما قدرتش أحفظ الملصق: ${e.message ?: "جرب تاني"}"
            } finally {
                busy = false
            }
        }
    }

    // عام: بيتنشر في المكتبة عن طريق الـ Worker (بيتحلل بـ Groq مرة واحدة)، وبيتحفظ عندك كمان
    fun publishPublic() {
        val bmp = shown ?: return
        scope.launch {
            busy = true
            message = null
            try {
                val lib = StickerLibrary.publish(withContext(Dispatchers.IO) { pngBytes(bmp) })
                val st = Sticker(id = lib.id, url = lib.url)
                StickerStore.add(context, st)
                onSaved(st)
            } catch (e: Exception) {
                message = e.message ?: "النشر فشل، جرب تاني"
            } finally {
                busy = false
            }
        }
    }

    fun save() {
        if (shown != null) askPublish = true else savePrivate()
    }

    if (askPublish) {
        AlertDialog(
            onDismissRequest = { askPublish = false },
            title = { Text("تنشر الملصق في المكتبة العامة؟") },
            text = {
                Text(
                    "العام: أي حد في التطبيق يقدر يلاقيه ويستخدمه، وبيتحلل بالذكاء الاصطناعي عشان البحث (حد أقصى ١٠ ملصقات في اليوم).\n\n" +
                        "ليا بس: بيتحفظ على تليفونك بس ومبيتبعتش لأي حد غير لما تبعته."
                )
            },
            confirmButton = {
                TextButton(onClick = { askPublish = false; publishPublic() }) { Text("انشره في المكتبة") }
            },
            dismissButton = {
                TextButton(onClick = { askPublish = false; savePrivate() }) { Text("احتفظ بيه ليا بس") }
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
                Text("ملصق جديد", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "من صورة (تقدر تقص الخلفية) أو من أي فيديو: بتختار منه ١٠ ثواني بصوت.",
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
                    ) { Text("صورة من المعرض") }
                    OutlinedButton(
                        enabled = !busy,
                        onClick = {
                            videoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                            )
                        }
                    ) { Text("فيديو قصير") }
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
                            contentDescription = "معاينة الملصق",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize().padding(8.dp)
                        )
                        vid != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("🎬 ملصق صوتي", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "%.1f ثانية · %.1f ميجا".format(videoMs / 1000.0, vid.size / 1024.0 / 1024.0),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "هيتشغّل في الشات ويطلع صوته لما حد يضغط عليه",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        else -> Text("لسه مفيش حاجة مختارة", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                if (pickedVideo != null) {
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(startFrame, endFrame).forEach { fr ->
                            Box(
                                Modifier.weight(1f).height(110.dp).clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                if (fr != null) Image(
                                    bitmap = fr.asImageBitmap(), contentDescription = null,
                                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    val maxStart = (pickedDurationMs - clipLenMs).coerceAtLeast(0L).toFloat()
                    if (maxStart > 0f) {
                        Slider(
                            value = trimStartMs.coerceIn(0f, maxStart),
                            onValueChange = { trimStartMs = it },
                            valueRange = 0f..maxStart,
                            enabled = !busy
                        )
                    }
                    Text(
                        "الجزء المختار: من ${fmtTime(trimStartMs.toLong())} لـ ${fmtTime(trimStartMs.toLong() + clipLenMs)} " +
                            "(${clipLenMs / 1000} ثواني من ${fmtTime(pickedDurationMs)})",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(6.dp))
                    Button(enabled = !busy, onClick = { trimAndKeep() }) { Text("استخدم الجزء ده") }
                }

                if (shown != null) {
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = !busy, onClick = { cutout() }) { Text("قص الخلفية") }
                        OutlinedButton(
                            enabled = !busy && original != null,
                            onClick = { shown = original }
                        ) { Text("استرجاع الأصل") }
                    }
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
                        Text("بمعالجة...", style = MaterialTheme.typography.bodySmall)
                    }
                }

                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !busy && pickedVideo == null && (shown != null || videoBytes != null),
                        onClick = { save() },
                        modifier = Modifier.weight(1f)
                    ) { Text("حفظ الملصق") }
                    TextButton(enabled = !busy, onClick = onClose) { Text("إلغاء") }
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
