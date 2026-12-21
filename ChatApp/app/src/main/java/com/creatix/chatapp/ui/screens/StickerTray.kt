package com.creatix.chatapp.ui.screens

import com.creatix.chatapp.ui.components.TipIconButton
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.creatix.chatapp.data.Sticker
import androidx.compose.ui.graphics.asImageBitmap
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/**
 * صندوق الملصقات: بيظهر فوق الكيبورد، فيه ملصقات المستخدم + زرار ملصق جديد.
 * ضغطة طويلة على ملصق بتمسحه من الصندوق (الرسائل اللي اتبعتت مش بتتأثر).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StickerTray(
    stickers: List<Sticker>,
    onPick: (Sticker) -> Unit,
    onNew: () -> Unit,
    onDelete: (Sticker) -> Unit,
    onClose: () -> Unit
) {
    var showLibrary by remember { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val sp = remember { ctx.applicationContext.getSharedPreferences("sticker_marks", android.content.Context.MODE_PRIVATE) }
    var favs by remember { mutableStateOf(sp.getStringSet("favs", emptySet())?.toSet() ?: emptySet()) }
    var recents by remember { mutableStateOf((sp.getString("recents", "") ?: "").split(",").filter { it.isNotBlank() }) }
    var menuFor by remember { mutableStateOf<Sticker?>(null) }
    val ordered = remember(stickers, favs, recents) {
        stickers.sortedWith(compareBy<Sticker>({ if (it.id in favs) 0 else 1 }, { val i = recents.indexOf(it.id); if (i < 0) 999 else i }))
    }
    menuFor?.let { st ->
        AlertDialog(
            onDismissRequest = { menuFor = null },
            title = { Text(I18n.s(R.string.sticker_3)) },
            text = {
                Column {
                    TextButton(onClick = {
                        favs = if (st.id in favs) favs - st.id else favs + st.id
                        sp.edit().putStringSet("favs", favs).apply(); menuFor = null
                    }) { Text(if (st.id in favs) I18n.s(R.string.remove_favorites) else I18n.s(R.string.add_favorites_2)) }
                    TextButton(onClick = { menuFor = null; onDelete(st) }) { Text(I18n.s(R.string.delete_sticker), color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = { TextButton(onClick = { menuFor = null }) { Text(I18n.s(R.string.close)) } }
        )
    }
    if (showLibrary) {
        StickerLibraryDialog(
            onPick = { showLibrary = false; onPick(it) },
            onClose = { showLibrary = false }
        )
    }
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        StickerTrayContent(
            stickers = ordered,
            favs = favs,
            onPick = { st ->
                recents = (listOf(st.id) + recents.filter { it != st.id }).take(20)
                sp.edit().putString("recents", recents.joinToString(",")).apply()
                onPick(st)
            },
            onLongClick = { menuFor = it },
            onOpenLibrary = { showLibrary = true },
            onNew = onNew,
            onClose = onClose
        )
    }
}

/** جسم صندوق الملصقات لوحده، عشان يترسم ويتشاف من غير نافذة. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun StickerTrayContent(
    stickers: List<Sticker>,
    favs: Set<String>,
    onPick: (Sticker) -> Unit,
    onLongClick: (Sticker) -> Unit,
    onOpenLibrary: () -> Unit,
    onNew: () -> Unit,
    onClose: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.75f)
            .padding(10.dp),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    I18n.s(R.string.stickers_2),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                TipIconButton(com.creatix.chatapp.R.drawable.ic_app_close, I18n.s(R.string.close_2), onClose)
            }
            Text(
                I18n.s(R.string.tap_sticker_send_long_press_favorite),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))

            if (stickers.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(160.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        I18n.s(R.string.no_stickers_yet_make_first_one_button),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(5),
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(stickers, key = { it.id }) { st ->
                        Box(
                            modifier = Modifier
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .combinedClickable(
                                    onClick = { onPick(st) },
                                    onLongClick = { onLongClick(st) }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (st.isVideo) {
                                StickerVideoThumb(st, Modifier.fillMaxSize().padding(4.dp))
                            } else {
                                AsyncImage(
                                    model = if (st.url.isNotBlank()) st.url else java.io.File(st.localPath),
                                    contentDescription = I18n.s(R.string.sticker),
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize().padding(3.dp)
                                )
                            }
                            if (st.id in favs) {
                                Icon(
                                    painter = androidx.compose.ui.res.painterResource(com.creatix.chatapp.R.drawable.ic_app_star),
                                    contentDescription = I18n.s(R.string.favorite_2),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.align(Alignment.TopStart).padding(3.dp).size(13.dp)
                                )
                            }
                            if (st.hasSound) {
                                Icon(
                                    painter = androidx.compose.ui.res.painterResource(com.creatix.chatapp.R.drawable.ic_app_volume),
                                    contentDescription = I18n.s(R.string.sound),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.align(Alignment.BottomEnd).padding(3.dp).size(13.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = onOpenLibrary, modifier = Modifier.fillMaxWidth()) {
                Text(I18n.s(R.string.public_library_search))
            }
            Spacer(Modifier.height(6.dp))
            Button(onClick = onNew, modifier = Modifier.fillMaxWidth()) {
                Icon(androidx.compose.ui.res.painterResource(com.creatix.chatapp.R.drawable.ic_app_plus), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(I18n.s(R.string.new_sticker_photo_short_video))
            }
        }
    }
}

/** غلاف بسيط لملصق في فقاعة الشات. */
@Composable
fun StickerBubbleImage(url: String, modifier: Modifier = Modifier) {
    AsyncImage(
        model = url,
        contentDescription = I18n.s(R.string.sticker),
        contentScale = ContentScale.Fit,
        modifier = modifier.size(140.dp)
    )
}

/** أول فريم من ملصق الفيديو، من الملف المحلي أو من الرابط، ومحفوظ في الكاش */
@Composable
private fun StickerVideoThumb(st: Sticker, modifier: Modifier = Modifier) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val bmp by androidx.compose.runtime.produceState<android.graphics.Bitmap?>(null, st.id) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { firstFrame(ctx, st) }
    }
    val b = bmp
    if (b != null) {
        androidx.compose.foundation.Image(
            bitmap = b.asImageBitmap(),
            contentDescription = I18n.s(R.string.video_sticker),
            contentScale = ContentScale.Fit,
            modifier = modifier
        )
    } else {
        Box(modifier, contentAlignment = Alignment.Center) {
            Icon(
                painter = androidx.compose.ui.res.painterResource(com.creatix.chatapp.R.drawable.ic_app_video),
                contentDescription = I18n.s(R.string.video_sticker),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

private fun firstFrame(ctx: android.content.Context, st: Sticker): android.graphics.Bitmap? {
    return try {
        val file = when {
            st.localPath.isNotBlank() && java.io.File(st.localPath).exists() -> java.io.File(st.localPath)
            st.url.isNotBlank() -> {
                val f = java.io.File(ctx.cacheDir, "sticker_thumb_${st.id.hashCode()}.mp4")
                if (!f.exists() || f.length() < 1000L) {
                    val req = okhttp3.Request.Builder().url(st.url).apply {
                        com.creatix.chatapp.util.AuthToken.headersFor(st.url).forEach { (k, v) -> addHeader(k, v) }
                    }.build()
                    okhttp3.OkHttpClient().newCall(req).execute().use { r ->
                        if (!r.isSuccessful) return null
                        f.writeBytes(r.body?.bytes() ?: return null)
                    }
                }
                f
            }
            else -> return null
        }
        val retriever = android.media.MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            retriever.getFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } finally {
            try { retriever.release() } catch (e: Exception) {}
        }
    } catch (e: Exception) {
        null
    }
}
