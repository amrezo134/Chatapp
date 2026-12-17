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
            title = { Text("الملصق") },
            text = {
                Column {
                    TextButton(onClick = {
                        favs = if (st.id in favs) favs - st.id else favs + st.id
                        sp.edit().putStringSet("favs", favs).apply(); menuFor = null
                    }) { Text(if (st.id in favs) "شيل من المفضلة" else " ضيف للمفضلة") }
                    TextButton(onClick = { menuFor = null; onDelete(st) }) { Text("مسح الملصق", color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = { TextButton(onClick = { menuFor = null }) { Text("إغلاق") } }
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
                        "الملصقات",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    TipIconButton(com.creatix.chatapp.R.drawable.ic_app_close, "قفل", onClose)
                }
                Text(
                    "دوس على ملصق يتبعت · ضغطة طويلة للمفضلة أو المسح · المفضلة ثم الأحدث استخدامًا فوق",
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
                            "لسه مفيش ملصقات. اعمل أول ملصق من زرار + تحت.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(ordered, key = { it.id }) { st ->
                            Box(
                                modifier = Modifier
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .combinedClickable(
                                        onClick = {
                                            recents = (listOf(st.id) + recents.filter { it != st.id }).take(20)
                                            sp.edit().putString("recents", recents.joinToString(",")).apply()
                                            onPick(st)
                                        },
                                        onLongClick = { menuFor = st }
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                if (st.isVideo) {
                                    Text("", style = MaterialTheme.typography.headlineSmall)
                                } else {
                                    AsyncImage(
                                        model = if (st.url.isNotBlank()) st.url else java.io.File(st.localPath),
                                        contentDescription = "ملصق",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize().padding(4.dp)
                                    )
                                }
                                if (st.id in favs) {
                                    Text("", style = MaterialTheme.typography.labelSmall, modifier = Modifier.align(Alignment.TopStart).padding(3.dp))
                                }
                                if (st.hasSound) {
                                    Text(
                                        "",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.align(Alignment.BottomEnd).padding(3.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = { showLibrary = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("المكتبة العامة (بحث)")
                }
                Spacer(Modifier.height(6.dp))
                Button(onClick = onNew, modifier = Modifier.fillMaxWidth()) {
                    Icon(androidx.compose.ui.res.painterResource(com.creatix.chatapp.R.drawable.ic_app_plus), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("ملصق جديد (صورة أو فيديو قصير)")
                }
            }
        }
    }
}

/** غلاف بسيط لملصق في فقاعة الشات. */
@Composable
fun StickerBubbleImage(url: String, modifier: Modifier = Modifier) {
    AsyncImage(
        model = url,
        contentDescription = "ملصق",
        contentScale = ContentScale.Fit,
        modifier = modifier.size(140.dp)
    )
}
