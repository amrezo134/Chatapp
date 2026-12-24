package com.creatix.chatapp.ui.screens

import androidx.compose.ui.res.painterResource
import com.creatix.chatapp.R
import com.creatix.chatapp.ui.theme.AccentGreen
import com.creatix.chatapp.ui.theme.AccentGreenDark
import com.creatix.chatapp.ui.components.TipIconButton
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.creatix.chatapp.util.MediaCompressor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import com.creatix.chatapp.i18n.I18n

/** مرفق منتظر التعديل قبل الإرسال (صورة أو فيديو). */
class PendingEdit(val bytes: ByteArray, val name: String, val mime: String, val type: String)

/**
 * بيعرض شاشة التعديل للمرفق الأول في الطابور: صورة (قص، تدوير، رسم، كتابة) أو فيديو (قص المدة).
 * بعد التعديل بيبعت عن طريق [onSend] (نفس مسار الإرسال القديم).
 */
object EditOnce { var on by mutableStateOf(false) }

@Composable
fun MediaEditHost(
    queue: SnapshotStateList<PendingEdit>,
    allowOnce: Boolean = false,
    onCaption: ((String) -> Unit)? = null,
    onSend: (ByteArray, String, String, String) -> Unit
) {
    val cur = queue.firstOrNull() ?: return
    val base = cur.name.substringBeforeLast('.', cur.name)
    key(cur) {
        if (cur.type == "image") {
            ImageEditorDialog(
                source = cur.bytes, allowOnce = allowOnce,
                onCaption = { c -> if (c.isNotBlank()) onCaption?.invoke(c) },
                onDone = { b -> queue.remove(cur); onSend(b, "$base.jpg", "image/jpeg", "image") },
                onSkip = { queue.remove(cur); onSend(cur.bytes, cur.name, cur.mime, "image") },
                onCancel = { queue.remove(cur) }
            )
        } else {
            VideoTrimDialog(
                source = cur.bytes,
                onDone = { b -> queue.remove(cur); onSend(b, "$base.mp4", "video/mp4", "video") },
                onSkip = { queue.remove(cur); onSend(cur.bytes, cur.name, cur.mime, "video") },
                onCancel = { queue.remove(cur) }
            )
        }
    }
}

// ------------------------------------------------------------------ الصورة


/** العنصر المختار (نص أو ملصق) عشان مقبض الدوران يبان عليه */
private var selectedOverlay: Any? = null

/** هل اللمسة على مقبض الدوران بتاع العنصر المختار؟ */
private fun nearHandle(item: Any?, p: Offset, aspect: Float): Boolean {
    val pos = handlePos(item, aspect) ?: return false
    val dx = p.x - pos.first
    val dy = (p.y - pos.second) * aspect
    return Math.hypot(dx.toDouble(), dy.toDouble()) < 0.06
}

/** مكان المقبض: فوق العنصر، وبيعمل معاه نفس الدوران */
private fun handlePos(item: Any?, aspect: Float): Pair<Float, Float>? {
    val cx: Float; val cy: Float; val halfH: Float; val rot: Float
    when (item) {
        is EText -> { cx = item.x; cy = item.y; halfH = item.size * 0.9f; rot = item.rot }
        is ESticker -> { cx = item.x; cy = item.y; halfH = item.scale * 0.6f; rot = item.rot }
        else -> return null
    }
    val a = Math.toRadians(rot.toDouble())
    val off = halfH + 0.07f
    return Pair(cx + (Math.sin(a) * off).toFloat(), cy - (Math.cos(a) * off).toFloat())
}

/** الزاوية بين مركز العنصر واللمسة */
private fun angleTo(item: Any, p: Offset, aspect: Float): Float {
    val cx: Float; val cy: Float
    when (item) {
        is EText -> { cx = item.x; cy = item.y }
        is ESticker -> { cx = item.x; cy = item.y }
        else -> return 0f
    }
    return Math.atan2(((p.y - cy) * aspect).toDouble(), (p.x - cx).toDouble()).toFloat()
}

/** مسافة اللمسة عن النص في إحداثياته بعد فك الدوران (0 = جواه) */
internal fun hitScore(t: EText, nx: Float, ny: Float, aspect: Float): Float {
    val dx = nx - t.x
    val dy = (ny - t.y) * aspect
    val a = Math.toRadians(-t.rot.toDouble())
    val rx = (dx * Math.cos(a) - dy * Math.sin(a)).toFloat()
    val ry = (dx * Math.sin(a) + dy * Math.cos(a)).toFloat()
    val halfW = (t.text.length.coerceAtLeast(1) * t.size * 0.5f).coerceAtLeast(0.04f)
    val halfH = (t.size * 0.7f).coerceAtLeast(0.03f)
    val ox = (Math.abs(rx) - halfW).coerceAtLeast(0f)
    val oy = (Math.abs(ry) - halfH).coerceAtLeast(0f)
    return ox * ox + oy * oy
}

private fun hitScoreSticker(st: ESticker, nx: Float, ny: Float, aspect: Float): Float {
    val dx = nx - st.x
    val dy = (ny - st.y) * aspect
    val a = Math.toRadians(-st.rot.toDouble())
    val rx = (dx * Math.cos(a) - dy * Math.sin(a)).toFloat()
    val ry = (dx * Math.sin(a) + dy * Math.cos(a)).toFloat()
    val halfW = (st.scale * 0.5f).coerceAtLeast(0.03f)
    val halfH = (st.scale * 0.5f * (st.bmp.height.toFloat() / st.bmp.width.coerceAtLeast(1))).coerceAtLeast(0.03f)
    val ox = (Math.abs(rx) - halfW).coerceAtLeast(0f)
    val oy = (Math.abs(ry) - halfH).coerceAtLeast(0f)
    return ox * ox + oy * oy
}

internal class EStroke(val color: Int, val width: Float) { val pts = mutableStateListOf<Offset>() }

internal class EText(val text: String, color0: Int) {
    // لون النص بيتغير من شريط الألوان حتى بعد ما النص يتكتب
    var color by mutableStateOf(color0)
    var x by mutableStateOf(0.5f)
    var y by mutableStateOf(0.5f)
    // حجم النص كنسبة من عرض الصورة، عشان يفضل بنفس الشكل في المعاينة وفي الصورة النهائية
    var size by mutableStateOf(0.07f)
    var rot by mutableStateOf(0f)
}

/** ملصق أو إيموجي محفوظ كصورة جوه الصورة نفسها (بيتحرق عليها وقت الحفظ) */
internal class ESticker(val bmp: Bitmap) {
    var x by mutableStateOf(0.5f)
    var y by mutableStateOf(0.5f)
    var scale by mutableStateOf(0.3f) // نسبة من عرض الصورة
    var rot by mutableStateOf(0f)
}

// آخر ٥ إيموجي استخدمهم في المحرر (الأحدث الأول) — بيتقروا من EditorEmojiStore
// وبيتحدّثوا كل مرة يختار إيموجي، وجنبهم زرار زائد بيفتح كل الإيموجي

/** سهم مرسوم على الصورة: من نقطة لنقطة، وبيتحرق على الصورة وقت الحفظ */
internal class EArrow(val color: Int, val width: Float) {
    var x1 by mutableStateOf(0.5f)
    var y1 by mutableStateOf(0.5f)
    var x2 by mutableStateOf(0.5f)
    var y2 by mutableStateOf(0.5f)
}

internal enum class EMode { NONE, CROP, DRAW, ARROW, TEXT }

/** مصفوفة السطوع والتباين، مستخدمة في المعاينة وفي الحفظ عشان اللي شايفه هو اللي بيتحفظ */
private fun adjustMatrix(bright: Float, contrast: Float): android.graphics.ColorMatrix {
    val m = android.graphics.ColorMatrix()
    val t = (1f - contrast) * 127.5f + bright * 255f
    m.set(
        floatArrayOf(
            contrast, 0f, 0f, 0f, t,
            0f, contrast, 0f, 0f, t,
            0f, 0f, contrast, 0f, t,
            0f, 0f, 0f, 1f, 0f
        )
    )
    return m
}

/** إعدادات القلم اللي بتفضل محفوظة طول الجلسة (سُمك الخط واللون) */
internal object EditToolState {
    var thick by mutableStateOf(0.012f)
    var color by mutableStateOf(0xFFE53935.toInt())
}

internal val PALETTE = listOf(
    0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFFE53935.toInt(), 0xFFFFB300.toInt(),
    0xFF43A047.toInt(), 0xFF1E88E5.toInt(), 0xFF8E24AA.toInt()
)

internal fun drawOverlays(
    c: android.graphics.Canvas, w: Int, h: Int,
    strokes: List<EStroke>, texts: List<EText>, stickers: List<ESticker> = emptyList(),
    arrows: List<EArrow> = emptyList()
) {
    val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    for (s in strokes) {
        if (s.pts.isEmpty()) continue
        p.style = android.graphics.Paint.Style.STROKE
        p.strokeCap = android.graphics.Paint.Cap.ROUND
        p.strokeJoin = android.graphics.Paint.Join.ROUND
        p.color = s.color
        p.strokeWidth = s.width * w
        if (s.pts.size == 1) {
            p.style = android.graphics.Paint.Style.FILL
            c.drawCircle(s.pts[0].x * w, s.pts[0].y * h, s.width * w / 2f, p)
        } else {
            val path = android.graphics.Path()
            path.moveTo(s.pts[0].x * w, s.pts[0].y * h)
            for (i in 1 until s.pts.size) path.lineTo(s.pts[i].x * w, s.pts[i].y * h)
            c.drawPath(path, p)
        }
    }
    for (a in arrows) {
        val x1 = a.x1 * w; val y1 = a.y1 * h; val x2 = a.x2 * w; val y2 = a.y2 * h
        val dx = x2 - x1; val dy = y2 - y1
        val len = Math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
        if (len < 2f) continue
        p.style = android.graphics.Paint.Style.STROKE
        p.strokeCap = android.graphics.Paint.Cap.ROUND
        p.strokeJoin = android.graphics.Paint.Join.ROUND
        p.color = a.color
        p.strokeWidth = a.width * w
        c.drawLine(x1, y1, x2, y2, p)
        val head = (a.width * w * 3.4f).coerceAtLeast(w * 0.022f)
        val ang = Math.atan2(dy.toDouble(), dx.toDouble())
        for (s in floatArrayOf(-0.45f, 0.45f)) {
            val hx = x2 - head * Math.cos(ang + s).toFloat()
            val hy = y2 - head * Math.sin(ang + s).toFloat()
            c.drawLine(x2, y2, hx, hy, p)
        }
    }
    val tp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    tp.textAlign = android.graphics.Paint.Align.CENTER
    tp.isFakeBoldText = true
    for (t in texts) {
        tp.textSize = w * t.size
        tp.style = android.graphics.Paint.Style.FILL
        tp.color = t.color
        tp.setShadowLayer(w * 0.008f, 0f, 0f, if (t.color == 0xFF000000.toInt()) 0xFFFFFFFF.toInt() else 0xFF000000.toInt())
        c.save()
        c.rotate(t.rot, t.x * w, t.y * h)
        c.drawText(t.text, t.x * w, t.y * h, tp)
        c.restore()
    }
    val sp = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
    for (st in stickers) {
        val sw = st.scale * w
        val sh = if (st.bmp.width > 0) sw * st.bmp.height / st.bmp.width else sw
        val left = st.x * w - sw / 2f
        val top = st.y * h - sh / 2f
        c.save()
        c.rotate(st.rot, st.x * w, st.y * h)
        c.drawBitmap(st.bmp, null, android.graphics.RectF(left, top, left + sw, top + sh), sp)
        c.restore()
    }
}

/** بيحمّل صورة الملصق (ملف على التليفون أو لينك) كـBitmap عشان يتحرق على الصورة */
private fun loadStickerBitmap(st: com.creatix.chatapp.data.Sticker): Bitmap? = try {
    val bytes = when {
        st.localPath.isNotBlank() && File(st.localPath).exists() -> File(st.localPath).readBytes()
        st.url.startsWith("http") -> {
            val client = okhttp3.OkHttpClient()
            val req = okhttp3.Request.Builder().url(st.url).build()
            client.newCall(req).execute().use { it.body?.bytes() }
        }
        st.url.startsWith("file://") -> File(java.net.URI(st.url)).readBytes()
        st.url.startsWith("/") -> File(st.url).readBytes()
        else -> null
    }
    bytes?.let { decodeForEdit(it) }
} catch (e: Exception) {
    null
}

private fun decodeForEdit(bytes: ByteArray): Bitmap? {
    return try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / sample > 2048) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        val deg = try {
            when (android.media.ExifInterface(bytes.inputStream()).getAttributeInt(
                android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL
            )) {
                android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } catch (e: Exception) { 0f }
        if (deg == 0f) bmp else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg) }, true)
    } catch (e: Throwable) { null }
}

@Composable
internal fun ImageEditorDialog(
    source: ByteArray,
    asPng: Boolean = false,
    allowOnce: Boolean = false,
    onCaption: (String) -> Unit = {},
    onDone: (ByteArray) -> Unit,
    onSkip: () -> Unit,
    onCancel: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var bmp by remember { mutableStateOf<Bitmap?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(source) {
        val b = withContext(Dispatchers.Default) { decodeForEdit(source) }
        if (b == null) failed = true else bmp = b
    }
    if (failed) { LaunchedEffect(Unit) { onSkip() }; return }

    LaunchedEffect(Unit) { EditOnce.on = false }
    val strokes = remember { mutableStateListOf<EStroke>() }
    val texts = remember { mutableStateListOf<EText>() }
    val stickers = remember { mutableStateListOf<ESticker>() }
    val arrows = remember { mutableStateListOf<EArrow>() }
    // كل تراجع بيحفظ خطوة ترجيع، وزر الإعادة بيرجّع آخر خطوة اتشالت
    val redoStack = remember { mutableStateListOf<() -> Unit>() }
    // ملصق/إيموجي كصورة: بنختار صورة من التليفون وبنحطها فوق الصورة كطبقة تتحرق عليها وقت الحفظ
    val stickerPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val bytes = withContext(Dispatchers.IO) {
                try { ctx.contentResolver.openInputStream(uri)?.readBytes() } catch (e: Exception) { null }
            }
            val sb = bytes?.let { decodeForEdit(it) }
            if (sb != null) stickers.add(ESticker(sb))
        }
    }
    var mode by remember { mutableStateOf(EMode.DRAW) }
    var showAdjust by remember { mutableStateOf(false) }
    var bright by remember { mutableStateOf(0f) }
    var contrast by remember { mutableStateOf(1f) }
    var color by remember { mutableStateOf(EditToolState.color) }
    var thick by remember { mutableStateOf(EditToolState.thick) }
    var crop by remember { mutableStateOf(floatArrayOf(0f, 0f, 1f, 1f)) } // l,t,r,b (0..1)
    var askText by remember { mutableStateOf(false) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var saving by remember { mutableStateOf(false) }

    fun bake() {
        val b = bmp ?: return
        if (strokes.isEmpty() && texts.isEmpty() && stickers.isEmpty() && arrows.isEmpty()) return
        val copy = b.copy(Bitmap.Config.ARGB_8888, true)
        drawOverlays(android.graphics.Canvas(copy), copy.width, copy.height, strokes, texts, stickers, arrows)
        bmp = copy
        strokes.clear(); texts.clear(); stickers.clear(); arrows.clear()
    }

    var caption by remember { mutableStateOf("") }
    // آخر ٥ إيموجي استخدمهم في المحرر + نافذة كل الإيموجي
    var recentEmojis by remember { mutableStateOf(com.creatix.chatapp.data.EditorEmojiStore.recent(ctx)) }
    var showAllEmojis by remember { mutableStateOf(false) }
    var showStickerPicker by remember { mutableStateOf(false) }
    var lastRot by remember { mutableStateOf(0f) }
    // خطوط الإرشاد وقت الالتصاق (نسبة من الصورة: 0..1)
    var snapLineY by remember { mutableStateOf(-1f) }
    var snapLineX by remember { mutableStateOf(-1f) }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    var snappedNow by remember { mutableStateOf(false) }

    // مغناطيس اللف: الزاوية بتثبت على خط الإرشاد (رأسي/أفقي/مائل) نص ثانية وبعدها بتتحرر
    // عشان مفيش تقل ولا عضّ في اللف، والخط بيبان بس وقت ما الشئ يوصل ليه
    // سلة الزبالة: بتظهر فوق شمال وقت السحب، وبتتفتح لما الشئ يقرب منها، وبتحذف لما تسيب فوقها
    // ارتفاع شريط التعليق والأدوات: بيتقاس فعليًا عشان الصورة متتداخلش معاه على أي شاشة
    var bottomBarHeightPx by remember { mutableIntStateOf(0) }
    val edDensity2 = androidx.compose.ui.platform.LocalDensity.current
    var basketArmed by remember { mutableStateOf(false) }
    var draggingItem by remember { mutableStateOf(false) }
    var lastGestureAt by remember { mutableStateOf(0L) }
    val edDensity = androidx.compose.ui.platform.LocalDensity.current
    val basketPx = with(edDensity) { 52.dp.toPx() }
    val basketGapPx = with(edDensity) { 12.dp.toPx() }
    val basketCenter = Offset(basketPx / 2f + basketGapPx, basketPx / 2f + basketGapPx)
    fun nearBasket(sx: Float, sy: Float): Boolean =
        kotlin.math.hypot(sx - basketCenter.x, sy - basketCenter.y) < basketPx * 1.35f

    // لما اللمسة تخلص: لو الشئ فوق السلة بيتحذف، ولو بعيد بيفضل زي ما هو
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(90)
            if (draggingItem && System.currentTimeMillis() - lastGestureAt > 150) {
                draggingItem = false
                if (basketArmed) {
                    when (val sel = selectedOverlay) {
                        is EText -> { val it0 = sel; if (texts.remove(it0)) redoStack.add { texts.add(it0) } }
                        is ESticker -> { val it0 = sel; if (stickers.remove(it0)) redoStack.add { stickers.add(it0) } }
                        else -> {}
                    }
                    selectedOverlay = null
                }
                basketArmed = false
            }
        }
    }

    var magnetAngle by remember { mutableStateOf(0f) }
    var magnetUntil by remember { mutableStateOf(0L) }
    var magnetArmed by remember { mutableStateOf(true) }
    var guideDeg by remember { mutableStateOf<Float?>(null) }

    /** بيرجّع الزاوية النهائية بعد المغناطيس */
    fun magnetAngleFor(raw: Float): Float {
        val targets = floatArrayOf(0f, 45f, 90f, 135f, 180f, 225f, 270f, 315f, 360f, -45f, -90f, -135f, -180f)
        var best: Float? = null
        for (t in targets) if (Math.abs(raw - t) <= 2f) { best = ((t % 360f) + 360f) % 360f; break }
        val now = System.currentTimeMillis()
        if (now < magnetUntil) { guideDeg = magnetAngle; return magnetAngle }
        if (best != null && magnetArmed) {
            magnetAngle = best
            magnetUntil = now + 500L
            magnetArmed = false
            guideDeg = best
            return best
        }
        if (best == null) { magnetArmed = true; guideDeg = null }
        return raw
    }

    /** توافق مع الاستخدام القديم */
    fun snapAngle(deg: Float): Pair<Float, Boolean> {
        val out = magnetAngleFor(deg)
        return out to (out != deg)
    }

    fun undoLast() {
        when {
            arrows.isNotEmpty() -> { val a = arrows.removeAt(arrows.lastIndex); redoStack.add { arrows.add(a) } }
            strokes.isNotEmpty() -> { val s = strokes.removeAt(strokes.lastIndex); redoStack.add { strokes.add(s) } }
            texts.isNotEmpty() -> { val t = texts.removeAt(texts.lastIndex); redoStack.add { texts.add(t) } }
            stickers.isNotEmpty() -> { val st = stickers.removeAt(stickers.lastIndex); redoStack.add { stickers.add(st) } }
        }
    }

    fun redoLast() {
        if (redoStack.isNotEmpty()) redoStack.removeAt(redoStack.lastIndex).invoke()
    }

    /** بيطبّق السطوع والتباين على الصورة نفسها مش على الشاشة بس */
    fun applyAdjust() {
        val src = bmp ?: return
        if (bright == 0f && contrast == 1f) { showAdjust = false; return }
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val ap = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        ap.colorFilter = android.graphics.ColorMatrixColorFilter(adjustMatrix(bright, contrast))
        android.graphics.Canvas(out).drawBitmap(src, 0f, 0f, ap)
        bmp = out
        bright = 0f; contrast = 1f
        showAdjust = false
    }

    fun applyCrop() {
        bake()
        val cb = bmp ?: return
        val x = (crop[0] * cb.width).toInt().coerceIn(0, cb.width - 1)
        val y = (crop[1] * cb.height).toInt().coerceIn(0, cb.height - 1)
        val w = ((crop[2] - crop[0]) * cb.width).toInt().coerceIn(1, cb.width - x)
        val h = ((crop[3] - crop[1]) * cb.height).toInt().coerceIn(1, cb.height - y)
        bmp = Bitmap.createBitmap(cb, x, y, w, h)
        crop = floatArrayOf(0f, 0f, 1f, 1f)
        mode = EMode.NONE
    }

    fun rotate90() {
        val rb = bmp ?: return
        bmp = Bitmap.createBitmap(rb, 0, 0, rb.width, rb.height, Matrix().apply { postRotate(90f) }, true)
        crop = floatArrayOf(0f, 0f, 1f, 1f)
    }

    fun doSend() {
        if (saving) return
        saving = true
        scope.launch {
            val out = withContext(Dispatchers.Default) {
                bake()
                val os = ByteArrayOutputStream()
                if (asPng) bmp!!.compress(Bitmap.CompressFormat.PNG, 100, os)
                else bmp!!.compress(Bitmap.CompressFormat.JPEG, 90, os)
                os.toByteArray()
            }
            onCaption(caption.trim())
            onDone(out)
        }
    }

    // بنجبر نافذة المحرر تبقى ملء الشاشة وبخلفية سودا مصمتة، عشان مفيش شاشة تانية (شات أو مكالمة)
    // تبان من ورا المحرر ولا أدوات تطفو فوق حاجة تانية
    val editorView = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.LaunchedEffect(Unit) {
        try {
            val window = (editorView.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
            window?.setLayout(
                android.view.WindowManager.LayoutParams.MATCH_PARENT,
                android.view.WindowManager.LayoutParams.MATCH_PARENT
            )
            window?.setDimAmount(1f)
            window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK))
        } catch (e: Exception) {
            android.util.Log.w("MediaEditor", "fullscreen window failed: ${e.message}")
        }
    }

    // محرر واحد ملء الشاشة: شريط علوي واحد + شريط سفلي واحد، ومفيش أي حاجة بره سطح المحرر
    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = com.creatix.chatapp.ui.theme.ScrimBlack) {
            val b = bmp
            if (b == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                return@Surface
            }
            // كل هوامش النظام بتتحسب مرة واحدة هنا (شريط الحالة، شريط التنقل، الكاميرا، الكيبورد)
            // عشان المحرر يبقى صح على أي مقاس شاشة: موبايل أو تابلت، طولي أو عرضي
            Box(Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .imePadding()) {
            Column(Modifier.fillMaxSize()) {
                // الشريط العلوي زي الموكاب: إلغاء (يمين) / تراجع / إعادة / حفظ (شمال)
                com.creatix.chatapp.ui.components.EditorTopBar(
                    onCancel = onCancel,
                    onUndo = { undoLast() },
                    onRedo = { redoLast() },
                    onSave = { doSend() },
                    allowOnce = allowOnce,
                    once = EditOnce.on,
                    onToggleOnce = { EditOnce.on = !EditOnce.on }
                )

                // شريط الألوان/الحجم بتاع القلم بس (زي الموكاب)
                if (mode == EMode.DRAW) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PALETTE.forEach { c ->
                            Box(
                                Modifier.size(28.dp).clip(CircleShape).background(Color(c))
                                    .border(if (c == color) 3.dp else 1.dp, if (c == color) com.creatix.chatapp.ui.theme.AccentGreen else com.creatix.chatapp.ui.theme.OnDark.copy(alpha = 0.45f), CircleShape)
                                    .clickable { color = c; EditToolState.color = c }
                            )
                        }
                        if (mode == EMode.DRAW) {
                            listOf(0.006f to I18n.s(R.string.thin), 0.012f to I18n.s(R.string.medium), 0.024f to I18n.s(R.string.thick)).forEach { (w, label) ->
                                FilterChip(selected = thick == w, onClick = { thick = w; EditToolState.thick = w }, label = { Text(label) })
                            }
                        } else {
                            FilterChip(selected = false, onClick = { askText = true }, label = { Text(I18n.s(R.string.add_text)) })
                        }
                    }
                }

                // سُمك القلم بمقاس حر (زي الواتساب): بيتحفظ طول الجلسة
                if (mode == EMode.DRAW) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(I18n.s(R.string.pen_thickness), color = com.creatix.chatapp.ui.theme.OnDark, fontSize = 12.sp)
                        Slider(
                            value = thick,
                            onValueChange = { thick = it; EditToolState.thick = it },
                            valueRange = 0.003f..0.05f,
                            modifier = Modifier.weight(1f).padding(start = 8.dp)
                        )
                    }
                }

                // ألوان النص: بتغيّر لون النص الجديد، ولو فيه نص مختار بتغيّر لونه هو
                if (mode == EMode.TEXT) {
                    com.creatix.chatapp.ui.components.TextColorRow(
                        palette = PALETTE,
                        selected = color,
                        onPick = { c ->
                            color = c
                            EditToolState.color = c
                            (selectedOverlay as? EText)?.color = c
                        }
                    )
                }

                // الإيموجي كصورة: بيتضاف كنص كبير وبيتحرق على الصورة
                if (mode == EMode.TEXT) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        recentEmojis.forEach { e ->
                            Text(e, fontSize = 26.sp, modifier = Modifier.clickable {
                                redoStack.clear()
                                texts.add(EText(e, color).also { it.size = 0.18f })
                                mode = EMode.TEXT
                                recentEmojis = com.creatix.chatapp.data.EditorEmojiStore.push(ctx, e)
                            })
                        }
                        Box(
                            Modifier.size(30.dp).clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .clickable { showAllEmojis = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_app_plus),
                                contentDescription = I18n.s(R.string.all_emoji),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                // منطقة الصورة
                Box(
                    Modifier.weight(1f).fillMaxWidth()
                        .padding(bottom = with(edDensity2) { bottomBarHeightPx.toDp() })
                        .onSizeChanged { boxSize = it },
                    contentAlignment = Alignment.Center
                ) {
                    val bw = b.width.toFloat(); val bh = b.height.toFloat()
                    val scale = if (boxSize.width > 0) minOf(boxSize.width / bw, boxSize.height / bh) else 1f
                    val dw = bw * scale; val dh = bh * scale
                    val ox = (boxSize.width - dw) / 2f; val oy = (boxSize.height - dh) / 2f

                    fun norm(p: Offset) = Offset(((p.x - ox) / dw).coerceIn(0f, 1f), ((p.y - oy) / dh).coerceIn(0f, 1f))

                    // سلة الزبالة: بتظهر وقت السحب، وبتكبر وتتلون لما الشئ يقرب منها
                    if (mode == EMode.TEXT && (draggingItem || basketArmed)) {
                        Box(
                            Modifier
                                .align(Alignment.TopStart)
                                .padding(start = 12.dp, top = 12.dp)
                                .size(if (basketArmed) 62.dp else 52.dp)
                                .clip(CircleShape)
                                .background(
                                    if (basketArmed) com.creatix.chatapp.ui.theme.AccentGreen
                                    else com.creatix.chatapp.ui.theme.ScrimBlack.copy(alpha = 0.55f)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_app_trash),
                                contentDescription = I18n.s(R.string.delete),
                                tint = androidx.compose.ui.graphics.Color.White,
                                modifier = Modifier.size(if (basketArmed) 28.dp else 24.dp)
                            )
                        }
                    }

                    Canvas(
                        Modifier.fillMaxSize()
                            .pointerInput(mode, color, thick, bmp) {
                                when (mode) {
                                    EMode.DRAW -> detectDragGestures(
                                        onDragStart = { p -> strokes.add(EStroke(color, thick).also { it.pts.add(norm(p)) }) },
                                        onDrag = { change, _ -> change.consume(); strokes.lastOrNull()?.pts?.add(norm(change.position)) }
                                    )
                                    EMode.TEXT -> {
                                        // سحب = تحريك، قرصة = تكبير/تصغير، لف = دوران، ومقبض فوق العنصر للدوران.
                                        // بنختار العنصر مرة واحدة أول اللمسة (بمسافة بتحسب دوران العنصر)، وبيفضل ماسك لآخر اللمسة.
                                        var target: Any? = null
                                        var lastMs = 0L
                                        var rotating = false
                                        var lastAngle = 0f
                                        // اتشال في السلة خلاص؟ بنسيب باقي اللمسة
                                        var dropped = false
                                        detectTransformGestures { centroid, pan, zoom, rotation ->
                                            if (dropped) return@detectTransformGestures
                                            val now = System.currentTimeMillis()
                                            val n = norm(centroid)
                                            val newGesture = target == null || now - lastMs > 220
                                            lastMs = now
                                            if (newGesture) {
                                                rotating = false
                                                dropped = false
                                                val sel = selectedOverlay
                                                if (sel != null && nearHandle(sel, n, aspect = dh / dw)) {
                                                    rotating = true
                                                    target = sel
                                                    lastAngle = angleTo(sel, n, dh / dw)
                                                } else {
                                                    val t = texts.minByOrNull { hitScore(it, n.x, n.y, dh / dw) }
                                                    val st = stickers.minByOrNull { hitScoreSticker(it, n.x, n.y, dh / dw) }
                                                    val td = t?.let { hitScore(it, n.x, n.y, dh / dw) } ?: Float.MAX_VALUE
                                                    val sd = st?.let { hitScoreSticker(it, n.x, n.y, dh / dw) } ?: Float.MAX_VALUE
                                                    target = if (sd < td) st else t
                                                    selectedOverlay = target
                                                }
                                            }
                                            when (val tg = target) {
                                                is EText -> {
                                                    if (rotating) {
                                                        val a = angleTo(tg, n, dh / dw)
                                                        var d = a - lastAngle
                                                        while (d > Math.PI.toFloat()) d -= (2 * Math.PI).toFloat()
                                                        while (d < -Math.PI.toFloat()) d += (2 * Math.PI).toFloat()
                                                        lastAngle = a
                                                        val (snapped, _) = snapAngle(tg.rot + Math.toDegrees(d.toDouble()).toFloat())
                                                        tg.rot = snapped
                                                    } else {
                                                        // مسموح للعنصر يطلع بره الصورة (زي واتساب) عشان يقدر يوصل لسلة الحذف
                                                        tg.x = (tg.x + pan.x / dw).coerceIn(-0.9f, 1.9f)
                                                        tg.y = (tg.y + pan.y / dh).coerceIn(-0.9f, 1.9f)
                                                        draggingItem = true
                                                        lastGestureAt = System.currentTimeMillis()
                                                        basketArmed = nearBasket(ox + tg.x * dw, oy + tg.y * dh)
                                                        // وصل السلة؟ بيتشال على طول (والتراجع بيرجّعه)
                                                        if (basketArmed) {
                                                            if (texts.remove(tg)) redoStack.add { texts.add(tg) }
                                                            selectedOverlay = null
                                                            draggingItem = false
                                                            basketArmed = false
                                                            dropped = true
                                                            return@detectTransformGestures
                                                        }
                                                        if (zoom != 1f) tg.size = (tg.size * zoom).coerceIn(0.02f, 20f) // مفيش ليمت للتكبير
                                                        if (rotation != 0f) {
                                                            tg.rot = magnetAngleFor((tg.rot + rotation) % 360f)
                                                        }
                                                        if (Math.abs(tg.x - 0.5f) < 0.015f) tg.x = 0.5f
                                                        if (Math.abs(tg.y - 0.5f) < 0.015f) tg.y = 0.5f
                                                    }
                                                }
                                                is ESticker -> {
                                                    if (rotating) {
                                                        val a = angleTo(tg, n, dh / dw)
                                                        var d = a - lastAngle
                                                        while (d > Math.PI.toFloat()) d -= (2 * Math.PI).toFloat()
                                                        while (d < -Math.PI.toFloat()) d += (2 * Math.PI).toFloat()
                                                        lastAngle = a
                                                        val (snapped, _) = snapAngle(tg.rot + Math.toDegrees(d.toDouble()).toFloat())
                                                        tg.rot = snapped
                                                    } else {
                                                        // مسموح للعنصر يطلع بره الصورة (زي واتساب) عشان يقدر يوصل لسلة الحذف
                                                        tg.x = (tg.x + pan.x / dw).coerceIn(-0.9f, 1.9f)
                                                        tg.y = (tg.y + pan.y / dh).coerceIn(-0.9f, 1.9f)
                                                        draggingItem = true
                                                        lastGestureAt = System.currentTimeMillis()
                                                        basketArmed = nearBasket(ox + tg.x * dw, oy + tg.y * dh)
                                                        // وصل السلة؟ بيتشال على طول (والتراجع بيرجّعه)
                                                        if (basketArmed) {
                                                            if (stickers.remove(tg)) redoStack.add { stickers.add(tg) }
                                                            selectedOverlay = null
                                                            draggingItem = false
                                                            basketArmed = false
                                                            dropped = true
                                                            return@detectTransformGestures
                                                        }
                                                        if (zoom != 1f) tg.scale = (tg.scale * zoom).coerceIn(0.05f, 20f) // مفيش ليمت للتكبير
                                                        if (rotation != 0f) {
                                                            tg.rot = magnetAngleFor((tg.rot + rotation) % 360f)
                                                        }
                                                        if (Math.abs(tg.x - 0.5f) < 0.015f) tg.x = 0.5f
                                                        if (Math.abs(tg.y - 0.5f) < 0.015f) tg.y = 0.5f
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    EMode.CROP -> {
                                        var handle = -1 // 0 tl,1 tr,2 bl,3 br,4 move
                                        detectDragGestures(
                                            onDragStart = { p ->
                                                val n = norm(p)
                                                val r = crop
                                                val tol = 56f / minOf(dw, dh)
                                                fun near(x: Float, y: Float) = Math.abs(n.x - x) < tol && Math.abs(n.y - y) < tol
                                                handle = when {
                                                    near(r[0], r[1]) -> 0
                                                    near(r[2], r[1]) -> 1
                                                    near(r[0], r[3]) -> 2
                                                    near(r[2], r[3]) -> 3
                                                    n.x in r[0]..r[2] && n.y in r[1]..r[3] -> 4
                                                    else -> -1
                                                }
                                            },
                                            onDrag = { change, drag ->
                                                change.consume()
                                                val r = crop.copyOf()
                                                val dx = drag.x / dw; val dy = drag.y / dh
                                                val min = 0.08f
                                                when (handle) {
                                                    0 -> { r[0] = (r[0] + dx).coerceIn(0f, r[2] - min); r[1] = (r[1] + dy).coerceIn(0f, r[3] - min) }
                                                    1 -> { r[2] = (r[2] + dx).coerceIn(r[0] + min, 1f); r[1] = (r[1] + dy).coerceIn(0f, r[3] - min) }
                                                    2 -> { r[0] = (r[0] + dx).coerceIn(0f, r[2] - min); r[3] = (r[3] + dy).coerceIn(r[1] + min, 1f) }
                                                    3 -> { r[2] = (r[2] + dx).coerceIn(r[0] + min, 1f); r[3] = (r[3] + dy).coerceIn(r[1] + min, 1f) }
                                                    4 -> {
                                                        val w = r[2] - r[0]; val h = r[3] - r[1]
                                                        val nl = (r[0] + dx).coerceIn(0f, 1f - w); val nt = (r[1] + dy).coerceIn(0f, 1f - h)
                                                        r[0] = nl; r[2] = nl + w; r[1] = nt; r[3] = nt + h
                                                    }
                                                }
                                                crop = r
                                            }
                                        )
                                    }
                                    EMode.ARROW -> detectDragGestures(
                                        onDragStart = { p ->
                                            val n = norm(p)
                                            redoStack.clear()
                                            arrows.add(EArrow(color, thick).also { it.x1 = n.x; it.y1 = n.y; it.x2 = n.x; it.y2 = n.y })
                                        },
                                        onDrag = { change, _ ->
                                            change.consume()
                                            val n = norm(change.position)
                                            arrows.lastOrNull()?.let { it.x2 = n.x; it.y2 = n.y }
                                        }
                                    )
                                    else -> {}
                                }
                            }
                    ) {
                        drawIntoCanvas { c ->
                            val nc = c.nativeCanvas
                            nc.save()
                            nc.translate(ox, oy)
                            nc.scale(scale, scale)
                            val adjPaint = if (showAdjust)
                                android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG).apply {
                                    colorFilter = android.graphics.ColorMatrixColorFilter(adjustMatrix(bright, contrast))
                                } else null
                            nc.drawBitmap(b, 0f, 0f, adjPaint)
                            drawOverlays(nc, b.width, b.height, strokes, texts, stickers, arrows)
                            nc.restore()
                        }
                        // مقبض الدوران فوق العنصر المختار في وضع النص/الملصقات
                        if (mode == EMode.TEXT) {
                            val sel = selectedOverlay
                            if (sel != null) {
                                val hp = handlePos(sel, dh / dw)
                                val cx = when (sel) { is EText -> sel.x; is ESticker -> sel.x; else -> 0.5f }
                                val cy = when (sel) { is EText -> sel.y; is ESticker -> sel.y; else -> 0.5f }
                                if (hp != null) {
                                    drawLine(
                                        com.creatix.chatapp.ui.theme.AccentGreen,
                                        Offset(ox + cx * dw, oy + cy * dh),
                                        Offset(ox + hp.first * dw, oy + hp.second * dh),
                                        strokeWidth = 1.6f
                                    )
                                    drawCircle(
                                        color = com.creatix.chatapp.ui.theme.AccentGreen,
                                        radius = 9f,
                                        center = Offset(ox + hp.first * dw, oy + hp.second * dh)
                                    )
                                }
                                // خط الإرشاد بيبان بس لما الشئ يوصل بالدوران لاتجاه (رأسي/أفقي/مائل)، وعلى الناحيتين
                                guideDeg?.let { gd ->
                                    val rad = Math.toRadians(gd.toDouble())
                                    val dx = Math.cos(rad).toFloat(); val dy = Math.sin(rad).toFloat()
                                    val ccx = ox + cx * dw; val ccy = oy + cy * dh
                                    val len = size.width + size.height
                                    drawLine(
                                        com.creatix.chatapp.ui.theme.AccentGreen.copy(alpha = 0.9f),
                                        Offset(ccx - dx * len, ccy - dy * len),
                                        Offset(ccx + dx * len, ccy + dy * len),
                                        strokeWidth = 1.6f
                                    )
                                }
                            }
                        }

                        // خطوط الإرشاد وقت الالتصاق: خط وهمي عبر الشاشة، ومش بيتحفظ في الصورة
                        if (snapLineY >= 0f) {
                            val yy = oy + snapLineY * dh
                            drawLine(
                                com.creatix.chatapp.ui.theme.AccentGreen,
                                Offset(0f, yy),
                                Offset(size.width, yy),
                                strokeWidth = 1.5f
                            )
                        }
                        if (snapLineX >= 0f) {
                            val xx = ox + snapLineX * dw
                            drawLine(
                                com.creatix.chatapp.ui.theme.AccentGreen,
                                Offset(xx, 0f),
                                Offset(xx, size.height),
                                strokeWidth = 1.5f
                            )
                        }

                        if (mode == EMode.CROP) {
                            val l = ox + crop[0] * dw; val t = oy + crop[1] * dh
                            val r = ox + crop[2] * dw; val bt = oy + crop[3] * dh
                            val dim = com.creatix.chatapp.ui.theme.ScrimBlack.copy(alpha = 0.55f)
                            drawRect(dim, Offset(ox, oy), androidx.compose.ui.geometry.Size(dw, t - oy))
                            drawRect(dim, Offset(ox, bt), androidx.compose.ui.geometry.Size(dw, oy + dh - bt))
                            drawRect(dim, Offset(ox, t), androidx.compose.ui.geometry.Size(l - ox, bt - t))
                            drawRect(dim, Offset(r, t), androidx.compose.ui.geometry.Size(ox + dw - r, bt - t))
                            drawRect(com.creatix.chatapp.ui.theme.OnDark, Offset(l, t), androidx.compose.ui.geometry.Size(r - l, bt - t),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(3f))
                            for (pt in listOf(Offset(l, t), Offset(r, t), Offset(l, bt), Offset(r, bt)))
                                drawCircle(com.creatix.chatapp.ui.theme.OnDark, 14f, pt)
                        }
                    }
                }

                if (mode == EMode.TEXT) {
                    Text(
                        I18n.s(R.string.angle_drag_move_pinch_zoom_twist_rotate, lastRot.toInt()),
                        color = com.creatix.chatapp.ui.theme.OnDark.copy(alpha = 0.75f),
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 10.dp)
                    )
                }

                if (mode == EMode.CROP) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { applyCrop() }) { Text(I18n.s(R.string.apply_crop)) }
                        TextButton(onClick = { crop = floatArrayOf(0f, 0f, 1f, 1f); mode = EMode.NONE }) { Text(I18n.s(R.string.cancel), color = com.creatix.chatapp.ui.theme.OnDark) }
                    }
                }

            }

            // مكتبة الملصقات بتاعة التطبيق نفسها (ملصقاتك وملصقات المكتبة)، والمختار بيتحرق على الصورة
            if (showStickerPicker) {
                StickerTray(
                    stickers = com.creatix.chatapp.data.StickerStore.load(ctx),
                    onPick = { st ->
                        showStickerPicker = false
                        if (st.isVideo) {
                            android.widget.Toast.makeText(ctx, I18n.s(R.string.animated_stickers_arent_supported_in), android.widget.Toast.LENGTH_SHORT).show()
                        } else {
                            scope.launch {
                                val sb = withContext(Dispatchers.IO) { loadStickerBitmap(st) }
                                if (sb != null) {
                                    stickers.add(ESticker(sb))
                                    mode = EMode.TEXT // عشان الملصق يتسحب ويتحرك زي النص
                                }
                            }
                        }
                    },
                    onNew = { showStickerPicker = false },
                    onDelete = { st -> com.creatix.chatapp.data.StickerStore.remove(ctx, st.id) },
                    onClose = { showStickerPicker = false }
                )
            }

            if (showAllEmojis) {
                com.creatix.chatapp.ui.screens.FullEmojiPickerDialog(
                    onDismiss = { showAllEmojis = false },
                    onSelect = { e ->
                        showAllEmojis = false
                        redoStack.clear()
                        texts.add(EText(e, color).also { it.size = 0.18f })
                        mode = EMode.TEXT
                        recentEmojis = com.creatix.chatapp.data.EditorEmojiStore.push(ctx, e)
                    }
                )
            }

            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    // هامش ثابت سخي تحت مجموعة التحكم (شريط التعليق وزرار الإرسال):
                    // بيرفعهم لفوق عن آخر الشاشة بمسافة واضحة، فوق شريط التنقل، مهما كانت
                    // قراية الـ insets في الـ Dialog. مفيش أي حساب ذكي هنا.
                    .padding(bottom = 72.dp)
                    .onSizeChanged { bottomBarHeightPx = it.height }
            ) {
                Column {
                if (showAdjust) {
                    AdjustPanel(
                        bright = bright, contrast = contrast,
                        onBright = { bright = it }, onContrast = { contrast = it },
                        onApply = { applyAdjust() },
                        onCancel = { bright = 0f; contrast = 1f; showAdjust = false }
                    )
                }
                // شريط الأدوات زي الموكاب: أيقونة + الاسم تحتها، والمختار في مربع أبيض
                EditorToolStrip(
                    mode = mode,
                    onCrop = { mode = if (mode == EMode.CROP) EMode.NONE else EMode.CROP },
                    onRotate = { rotate90() },
                    onAdjust = { showAdjust = !showAdjust },
                    onDraw = { mode = if (mode == EMode.DRAW) EMode.NONE else EMode.DRAW },
                    onText = { mode = EMode.TEXT; askText = true },
                    onArrow = { mode = if (mode == EMode.ARROW) EMode.NONE else EMode.ARROW },
                    onEmoji = { mode = EMode.TEXT },
                    onSticker = { mode = EMode.TEXT; showStickerPicker = true }
                )
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { showStickerPicker = true }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_app_plus),
                            contentDescription = I18n.s(R.string.sticker),
                            tint = com.creatix.chatapp.ui.theme.OnDark,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .clip(RoundedCornerShape(23.dp))
                            .background(com.creatix.chatapp.ui.theme.OnDark.copy(alpha = 0.08f))
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        androidx.compose.foundation.text.BasicTextField(
                            value = caption,
                            onValueChange = { caption = it },
                            singleLine = true,
                            textStyle = androidx.compose.ui.text.TextStyle(
                                color = com.creatix.chatapp.ui.theme.OnDark,
                                fontSize = 14.sp
                            ),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(com.creatix.chatapp.ui.theme.OnDark),
                            modifier = Modifier.fillMaxWidth(),
                            decorationBox = { inner ->
                                if (caption.isEmpty()) {
                                    Text(
                                        I18n.s(R.string.add_caption),
                                        color = com.creatix.chatapp.ui.theme.OnDark.copy(alpha = 0.55f),
                                        fontSize = 14.sp
                                    )
                                }
                                inner()
                            }
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(if (saving) AccentGreenDark else AccentGreen)
                            .clickable(enabled = !saving) { doSend() },
                        contentAlignment = Alignment.Center
                    ) {
                        if (saving) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = com.creatix.chatapp.ui.theme.OnAccent)
                        } else {
                            Icon(
                                painter = painterResource(R.drawable.ic_app_send),
                                contentDescription = I18n.s(R.string.send),
                                tint = com.creatix.chatapp.ui.theme.OnAccent,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
                }
            }
            }
        }
    }

    if (askText) {
        var value by remember { mutableStateOf("") }
        val focus = remember { androidx.compose.ui.focus.FocusRequester() }
        androidx.compose.runtime.LaunchedEffect(Unit) { focus.requestFocus() }
        AlertDialog(
            onDismissRequest = { askText = false },
            title = { Text(I18n.s(R.string.type_text)) },
            text = {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    singleLine = true,
                    modifier = Modifier.focusRequester(focus)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (value.isNotBlank()) texts.add(EText(value.trim(), color))
                    askText = false
                    mode = EMode.TEXT
                }) { Text(I18n.s(R.string.add)) }
            },
            dismissButton = { TextButton(onClick = { askText = false }) { Text(I18n.s(R.string.cancel)) } }
        )
    }
}

// ------------------------------------------------------------------ الفيديو

private fun editVideoDuration(context: android.content.Context, uri: Uri): Long {
    val r = MediaMetadataRetriever()
    return try {
        r.setDataSource(context, uri)
        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
    } catch (e: Exception) { 0L } finally { try { r.release() } catch (_: Exception) { } }
}

private fun editFrameAt(context: android.content.Context, uri: Uri, ms: Long): Bitmap? {
    val r = MediaMetadataRetriever()
    return try {
        r.setDataSource(context, uri)
        val f = r.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
        if (f.width > 320) Bitmap.createScaledBitmap(f, 320, (f.height * 320 / f.width).coerceAtLeast(1), true) else f
    } catch (e: Exception) { null } finally { try { r.release() } catch (_: Exception) { } }
}

private fun editFmt(ms: Long) = "%d:%02d".format(ms / 60000, (ms / 1000) % 60)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VideoTrimDialog(source: ByteArray, onDone: (ByteArray) -> Unit, onSkip: () -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tmp by remember { mutableStateOf<File?>(null) }
    var durMs by remember { mutableStateOf(0L) }
    var range by remember { mutableStateOf(0f..0f) }
    var f1 by remember { mutableStateOf<Bitmap?>(null) }
    var f2 by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }

    LaunchedEffect(source) {
        val f = withContext(Dispatchers.IO) {
            try { File.createTempFile("trim_src_", ".mp4", context.cacheDir).apply { writeBytes(source) } } catch (e: Exception) { null }
        }
        val d = if (f != null) withContext(Dispatchers.IO) { editVideoDuration(context, Uri.fromFile(f)) } else 0L
        if (f == null || d <= 0L) { failed = true } else { tmp = f; durMs = d; range = 0f..d.toFloat() }
    }
    DisposableEffect(Unit) { onDispose { try { tmp?.delete() } catch (_: Exception) { } } }
    if (failed) { LaunchedEffect(Unit) { onSkip() }; return }

    LaunchedEffect(tmp, range) {
        val f = tmp ?: return@LaunchedEffect
        kotlinx.coroutines.delay(150)
        f1 = withContext(Dispatchers.IO) { editFrameAt(context, Uri.fromFile(f), range.start.toLong()) }
        f2 = withContext(Dispatchers.IO) { editFrameAt(context, Uri.fromFile(f), (range.endInclusive.toLong() - 200).coerceAtLeast(0)) }
    }

    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = com.creatix.chatapp.ui.theme.ScrimBlack) {
            Column(Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .imePadding()
                .padding(16.dp)) {
                Text(I18n.s(R.string.trim_video), color = com.creatix.chatapp.ui.theme.OnDark, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(f1, f2).forEach { fr ->
                        Box(
                            Modifier.weight(1f).height(160.dp).clip(RoundedCornerShape(10.dp)).background(Color.DarkGray),
                            contentAlignment = Alignment.Center
                        ) {
                            if (fr != null) Image(bitmap = fr.asImageBitmap(), contentDescription = null,
                                contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (durMs > 0) {
                    RangeSlider(
                        value = range,
                        onValueChange = { r ->
                            val minLen = minOf(1000f, durMs.toFloat())
                            var s = r.start; var e = r.endInclusive
                            if (e - s < minLen) { if (s != range.start) s = e - minLen else e = s + minLen }
                            range = s.coerceAtLeast(0f)..e.coerceAtMost(durMs.toFloat())
                        },
                        valueRange = 0f..durMs.toFloat(),
                        enabled = !busy
                    )
                    Text(
                        I18n.s(R.string.from_to_of, editFmt(range.start.toLong()), editFmt(range.endInclusive.toLong()), editFmt((range.endInclusive - range.start).toLong()), editFmt(durMs)),
                        color = com.creatix.chatapp.ui.theme.OnDark, style = MaterialTheme.typography.bodyMedium
                    )
                }
                error?.let { Text(it, color = com.creatix.chatapp.ui.theme.ErrorRedDark, style = MaterialTheme.typography.bodySmall) }
                if (busy) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(I18n.s(R.string.preparing_video), color = com.creatix.chatapp.ui.theme.OnDark)
                    }
                }
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    TextButton(enabled = !busy, onClick = onCancel) { Text(I18n.s(R.string.cancel), color = com.creatix.chatapp.ui.theme.OnDark) }
                    TextButton(enabled = !busy, onClick = onSkip) { Text(I18n.s(R.string.send_all), color = com.creatix.chatapp.ui.theme.OnDark) }
                    Button(
                        enabled = !busy && tmp != null,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val untouched = range.start < 500f && range.endInclusive > durMs - 500f
                            if (untouched) { onSkip(); return@Button }
                            busy = true; error = null
                            scope.launch {
                                val out = MediaCompressor.trimVideo(
                                    context, Uri.fromFile(tmp!!), range.start.toLong(), range.endInclusive.toLong()
                                )
                                busy = false
                                if (out == null) error = I18n.s(R.string.couldnt_trim_video_try_again_send_all)
                                else onDone(out)
                            }
                        }
                    ) { Text(I18n.s(R.string.trim_send)) }
                }
            }
        }
    }
}

/** مستطيل القص (l,t,r,b بين 0 و1) حسب شكل القص (0 أصلي، 1 مربع، 2 طولي 9:16، 3 عرضي 16:9) ومكانه [pan]. */
fun cropRectFor(aspect: Int, pan: Float, w: Int, h: Int): FloatArray {
    if (aspect == 0 || w <= 0 || h <= 0) return floatArrayOf(0f, 0f, 1f, 1f)
    val target = when (aspect) { 1 -> 1f; 2 -> 9f / 16f; else -> 16f / 9f }
    val a = w.toFloat() / h
    return if (target < a) {
        val cw = target / a
        val x0 = pan.coerceIn(0f, 1f) * (1f - cw)
        floatArrayOf(x0, 0f, x0 + cw, 1f)
    } else {
        val ch = a / target
        val y0 = pan.coerceIn(0f, 1f) * (1f - ch)
        floatArrayOf(0f, y0, 1f, y0 + ch)
    }
}

/**
 * شريط زمني بكل الفيديو (لقطات متتالية) وفيه مقبضين (بداية ونهاية) بتسحبهم بحرية.
 * المسافة بينهم محصورة بحد أقصى [maxSpanMs] وحد أدنى ثانية. وتقدر تسحب النص نفسه عشان تحرك الجزء كله.
 */
@Composable
fun VideoTimeline(
    uri: Uri, durationMs: Long, startMs: Long, endMs: Long, maxSpanMs: Long, enabled: Boolean,
    onChange: (Long, Long) -> Unit
) {
    val context = LocalContext.current
    val frames = remember(uri) { mutableStateListOf<Bitmap?>() }
    LaunchedEffect(uri) {
        frames.clear()
        val n = 8
        repeat(n) { frames.add(null) }
        for (i in 0 until n) {
            val ms = (durationMs * (2 * i + 1) / (2 * n))
            val f = withContext(Dispatchers.IO) { editFrameAt(context, uri, ms) }
            if (i < frames.size) frames[i] = f
        }
    }
    var widthPx by remember { mutableStateOf(1f) }
    val minSpan = minOf(1000L, durationMs)
    val curStart by rememberUpdatedState(startMs)
    val curEnd by rememberUpdatedState(endMs)
    val curChange by rememberUpdatedState(onChange)
    val handleDp = 18.dp

    Box(
        Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(8.dp)).background(Color.DarkGray)
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
    ) {
        Row(Modifier.fillMaxSize()) {
            frames.forEach { fr ->
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    if (fr != null) Image(bitmap = fr.asImageBitmap(), contentDescription = null,
                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
        }
        val sFrac = startMs.toFloat() / durationMs
        val eFrac = endMs.toFloat() / durationMs
        Canvas(Modifier.fillMaxSize()) {
            val l = sFrac * size.width; val r = eFrac * size.width
            val dim = com.creatix.chatapp.ui.theme.ScrimBlack.copy(alpha = 0.6f)
            drawRect(dim, Offset(0f, 0f), androidx.compose.ui.geometry.Size(l, size.height))
            drawRect(dim, Offset(r, 0f), androidx.compose.ui.geometry.Size(size.width - r, size.height))
            drawRect(com.creatix.chatapp.ui.theme.AccentGreen, Offset(l, 0f), androidx.compose.ui.geometry.Size(r - l, size.height),
                style = androidx.compose.ui.graphics.drawscope.Stroke(5f))
        }
        if (enabled) {
            // سحب الجزء كله (النص)
            Box(
                Modifier.fillMaxSize().pointerInput(durationMs) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        val d = (drag.x / widthPx * durationMs).toLong()
                        val span = curEnd - curStart
                        val ns = (curStart + d).coerceIn(0L, durationMs - span)
                        curChange(ns, ns + span)
                    }
                }
            )
            // مقبض البداية
            Box(
                Modifier.fillMaxHeight().width(handleDp * 2)
                    .offset(x = with(androidx.compose.ui.platform.LocalDensity.current) { (sFrac * widthPx).toDp() } - handleDp)
                    .pointerInput(durationMs) {
                        detectDragGestures { change, drag ->
                            change.consume()
                            val d = (drag.x / widthPx * durationMs).toLong()
                            val ns = (curStart + d).coerceIn(maxOf(0L, curEnd - maxSpanMs), curEnd - minSpan)
                            curChange(ns, curEnd)
                        }
                    },
                contentAlignment = Alignment.Center
            ) { Box(Modifier.fillMaxHeight().width(8.dp).background(com.creatix.chatapp.ui.theme.AccentGreen)) }
            // مقبض النهاية
            Box(
                Modifier.fillMaxHeight().width(handleDp * 2)
                    .offset(x = with(androidx.compose.ui.platform.LocalDensity.current) { (eFrac * widthPx).toDp() } - handleDp)
                    .pointerInput(durationMs) {
                        detectDragGestures { change, drag ->
                            change.consume()
                            val d = (drag.x / widthPx * durationMs).toLong()
                            val ne = (curEnd + d).coerceIn(curStart + minSpan, minOf(durationMs, curStart + maxSpanMs))
                            curChange(curStart, ne)
                        }
                    },
                contentAlignment = Alignment.Center
            ) { Box(Modifier.fillMaxHeight().width(8.dp).background(com.creatix.chatapp.ui.theme.AccentGreen)) }
        }
    }
}

// ------------------------------------------------------------------ شريط أدوات المحرر

@Composable
internal fun EditorToolStrip(
    mode: EMode,
    onCrop: () -> Unit,
    onRotate: () -> Unit,
    onAdjust: () -> Unit,
    onDraw: () -> Unit,
    onText: () -> Unit,
    onArrow: () -> Unit,
    onEmoji: () -> Unit,
    onSticker: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.Top
    ) {
        EditorToolTile(R.drawable.ic_app_crop, I18n.s(R.string.crop), mode == EMode.CROP, onCrop)
        EditorToolTile(R.drawable.ic_app_rotate, I18n.s(R.string.rotate), false, onRotate)
        EditorToolTile(R.drawable.ic_app_sliders, I18n.s(R.string.adjust), false, onAdjust)
        EditorToolTile(R.drawable.ic_app_brush, I18n.s(R.string.draw), mode == EMode.DRAW, onDraw)
        EditorToolTile(R.drawable.ic_app_text, I18n.s(R.string.text), mode == EMode.TEXT, onText)
        EditorToolTile(R.drawable.ic_app_arrow, I18n.s(R.string.arrow), mode == EMode.ARROW, onArrow)
        EditorToolTile(R.drawable.ic_app_emoji, I18n.s(R.string.emoji), false, onEmoji)
        EditorToolTile(R.drawable.ic_app_sticker, I18n.s(R.string.sticker), false, onSticker)
    }
}

@Composable
internal fun EditorToolTile(icon: Int, label: String, on: Boolean, onClick: () -> Unit) {
    Column(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(horizontal = 3.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (on) com.creatix.chatapp.ui.theme.OnDark else com.creatix.chatapp.ui.theme.CallSurface),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = label,
                tint = if (on) com.creatix.chatapp.ui.theme.ScrimBlack else com.creatix.chatapp.ui.theme.OnDark,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            label,
            color = if (on) com.creatix.chatapp.ui.theme.OnDark else com.creatix.chatapp.ui.theme.OnDarkMuted,
            fontSize = 10.sp
        )
    }
}

@Composable
internal fun AdjustPanel(
    bright: Float,
    contrast: Float,
    onBright: (Float) -> Unit,
    onContrast: (Float) -> Unit,
    onApply: () -> Unit,
    onCancel: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(I18n.s(R.string.brightness), color = com.creatix.chatapp.ui.theme.OnDark, fontSize = 11.sp)
            Slider(
                value = bright, onValueChange = onBright, valueRange = -0.35f..0.35f,
                modifier = Modifier.weight(1f).padding(start = 8.dp)
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(I18n.s(R.string.contrast), color = com.creatix.chatapp.ui.theme.OnDark, fontSize = 11.sp)
            Slider(
                value = contrast, onValueChange = onContrast, valueRange = 0.5f..1.8f,
                modifier = Modifier.weight(1f).padding(start = 8.dp)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onApply) { Text(I18n.s(R.string.apply)) }
            TextButton(onClick = onCancel) { Text(I18n.s(R.string.cancel), color = com.creatix.chatapp.ui.theme.OnDark) }
        }
    }
}
