package com.creatix.chatapp.ui.media

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.creatix.chatapp.R
import com.creatix.chatapp.ui.theme.onSentBubble
import com.creatix.chatapp.util.DeviceMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import com.creatix.chatapp.i18n.I18n

/**
 * ميديا مش على التليفون: زرار تحميل بالحجم، ولما يبدأ التحميل بيبقى دايرة تقدّم
 * في نصها X تلغي. أول ما الملف ينزل، بيتعرض المحتوى اللي جوه [content] من الملف المحلي.
 */
@Composable
fun DownloadableMedia(
    url: String,
    fileName: String,
    fileType: String,
    isMine: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable (File) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saved by remember(url) { mutableStateOf(DeviceMedia.saved(context, url, fileName, fileType)) }
    var size by remember(url) { mutableLongStateOf(DeviceMedia.cachedSize(context, url)) }
    var downloading by remember(url) { mutableStateOf(false) }
    var progress by remember(url) { mutableFloatStateOf(0f) }
    var failed by remember(url) { mutableStateOf(false) }
    var job by remember(url) { mutableStateOf<Job?>(null) }

    LaunchedEffect(url) {
        if (size <= 0L) size = DeviceMedia.remoteSize(context, url)
    }

    val onColor = if (isMine) MaterialTheme.colorScheme.onSentBubble else MaterialTheme.colorScheme.onSurface
    val subColor = if (isMine) MaterialTheme.colorScheme.onSentBubble.copy(alpha = 0.75f) else MaterialTheme.colorScheme.onSurfaceVariant
    val bg = if (isMine) com.creatix.chatapp.ui.theme.bubbleSent.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)

    val file = saved
    if (file != null) {
        content(file)
        return
    }

    Column(
        modifier = modifier
            .widthIn(max = 240.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .padding(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.25f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(
                        when (fileType) {
                            "video" -> R.drawable.ic_app_video
                            "audio" -> R.drawable.ic_app_mic
                            else -> R.drawable.ic_app_folder
                        }
                    ),
                    contentDescription = null,
                    tint = onColor,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    fileName.ifBlank {
                        when (fileType) {
                            "video" -> I18n.s(R.string.video)
                            "audio" -> I18n.s(R.string.voice_message)
                            else -> I18n.s(R.string.file)
                        }
                    },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = onColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    when {
                        failed -> I18n.s(R.string.download_didnt_finish_try_again)
                        downloading -> I18n.s(R.string.downloading)
                        size > 0L -> DeviceMedia.sizeLabel(size)
                        else -> I18n.s(R.string.tap_download)
                    },
                    fontSize = 11.sp,
                    color = subColor
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        // زرار التحميل تحت الكارت: سهم، ولما يبدأ بيتحول دايرة تقدّم في نصها X للإلغاء
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                if (downloading) {
                    CircularProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.size(30.dp),
                        strokeWidth = 2.5.dp,
                        color = onColor
                    )
                    Icon(
                        painter = painterResource(R.drawable.ic_app_close),
                        contentDescription = I18n.s(R.string.cancel_download),
                        tint = onColor,
                        modifier = Modifier.size(14.dp).clip(CircleShape).clickable {
                            job?.cancel()
                            job = null
                            downloading = false
                            progress = 0f
                        }
                    )
                } else {
                    Icon(
                        painter = painterResource(R.drawable.ic_app_download),
                        contentDescription = I18n.s(R.string.download),
                        tint = onColor,
                        modifier = Modifier.size(22.dp).clip(CircleShape).clickable {
                            failed = false
                            downloading = true
                            progress = 0f
                            job = scope.launch {
                                var last = 0f
                                val f = DeviceMedia.download(context, url, fileName, fileType) { p ->
                                    if (p - last > 0.02f || p >= 1f) {
                                        last = p
                                        scope.launch { progress = p }
                                    }
                                }
                                downloading = false
                                if (f != null) { saved = f; progress = 1f } else { failed = true }
                            }
                        }
                    )
                }
            }
        }
    }
}

/** صورة مصغّرة = أول فريم من الفيديو، وجواها زرار تشغيل */
@Composable
fun VideoFirstFrame(file: File, onClick: () -> Unit) {
    val context = LocalContext.current
    var frame by remember(file.absolutePath) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(file.absolutePath) { frame = DeviceMedia.firstFrame(context, file) }
    Box(
        Modifier
            .widthIn(max = 240.dp)
            .heightIn(max = 240.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        val f = frame
        if (f != null) {
            Image(
                bitmap = f.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp)
            )
        }
        Box(
            Modifier.size(52.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Color(0x99000000)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_app_play),
                contentDescription = I18n.s(R.string.play),
                tint = androidx.compose.ui.graphics.Color.White,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

/**
 * عارض المستندات جوه التطبيق: PDF بيتعرض صفحة صفحة من الملف المحلي،
 * وأي نوع تاني بنقول للمستخدم بصراحة إنه محفوظ ومش بيتعرض جوه التطبيق.
 */
@Composable
fun InAppDocumentDialog(file: File, fileName: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val isPdf = file.name.endsWith(".pdf", true) || fileName.endsWith(".pdf", true)
    var pages by remember(file.absolutePath) { mutableStateOf<List<Bitmap>>(emptyList()) }
    var loading by remember(file.absolutePath) { mutableStateOf(isPdf) }
    LaunchedEffect(file.absolutePath) {
        if (!isPdf) { loading = false; return@LaunchedEffect }
        pages = withContext(Dispatchers.IO) { renderPdf(context, file) }
        loading = false
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) {
                    Icon(painterResource(R.drawable.ic_app_back), contentDescription = I18n.s(R.string.back), tint = MaterialTheme.colorScheme.onBackground)
                }
                Text(
                    fileName.ifBlank { I18n.s(R.string.document) },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                pages.isNotEmpty() -> LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(pages) { i, bmp ->
                        Column {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = I18n.s(R.string.page, i + 1),
                                contentScale = ContentScale.FillWidth,
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                            )
                            Text(
                                I18n.s(R.string.page_2, i + 1, pages.size),
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
                }
                else -> Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(I18n.s(R.string.file_saved_phone), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        I18n.s(R.string.file_type_cant_opened_in_app),
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/** بيرسم صفحات PDF لصور. بيرجع قايمة فاضية لو الملف مش PDF سليم. */
private fun renderPdf(context: android.content.Context, file: File): List<Bitmap> {
    val out = ArrayList<Bitmap>()
    try {
        val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        PdfRenderer(fd).use { renderer ->
            val w = context.resources.displayMetrics.widthPixels
            for (i in 0 until minOf(renderer.pageCount, 40)) {
                renderer.openPage(i).use { page ->
                    val scale = w.toFloat() / page.width
                    val h = (page.height * scale).toInt().coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(AndroidColor.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    out.add(bmp)
                }
            }
        }
    } catch (_: Exception) { }
    return out
}
