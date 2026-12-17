package com.creatix.chatapp.ui.screens

import com.creatix.chatapp.ui.components.TipIconButton
import com.creatix.chatapp.R
import androidx.compose.ui.res.painterResource
import com.creatix.chatapp.util.friendlyError

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.creatix.chatapp.data.LibrarySticker
import com.creatix.chatapp.data.Sticker
import com.creatix.chatapp.data.StickerLibrary
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * المكتبة العامة: بحث بكلمة (عربي أو إنجليزي). ضغطة = يتبعت. ضغطة طويلة = إبلاغ (أو حذف لو ملصقك).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StickerLibraryDialog(
    onPick: (Sticker) -> Unit,
    onClose: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val me = FirebaseAuth.getInstance().currentUser
    val myUid = me?.uid.orEmpty()
    val isAdmin = me?.email.orEmpty().equals("amrezo134@chat.com", ignoreCase = true)

    var all by remember { mutableStateOf<List<LibrarySticker>>(emptyList()) }
    var shown by remember { mutableStateOf<List<LibrarySticker>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var searching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var menuFor by remember { mutableStateOf<LibrarySticker?>(null) }

    LaunchedEffect(Unit) {
        try {
            all = StickerLibrary.list()
            shown = all
        } catch (e: Exception) {
            error = friendlyError(e, "ما قدرتش أحمّل المكتبة")
        } finally {
            loading = false
        }
    }

    // بحث بعد ما المستخدم يوقف كتابة نص ثانية
    LaunchedEffect(query, all) {
        if (loading) return@LaunchedEffect
        if (query.isBlank()) { shown = all; return@LaunchedEffect }
        delay(500)
        searching = true
        shown = try { StickerLibrary.search(all, query) } catch (_: Exception) { emptyList() }
        searching = false
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.85f).padding(10.dp),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "مكتبة الملصقات",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    TipIconButton(R.drawable.ic_app_close, "قفل", onClose)
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text("دوّر بكلمة: ضحك، حزين، cat...") },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_app_search), contentDescription = null) },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "ضغطة تبعت · ضغطة طويلة للإبلاغ",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                info?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                Spacer(Modifier.height(8.dp))

                when {
                    loading || searching -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    error != null -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Text(error!!, color = MaterialTheme.colorScheme.error)
                    }
                    shown.isEmpty() -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Text(
                            if (query.isBlank()) "المكتبة فاضية لسه. انشر أول ملصق!" else "مفيش ملصقات قريبة من \"$query\"",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    else -> LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(shown, key = { it.id }) { st ->
                            Box(
                                modifier = Modifier
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .combinedClickable(
                                        onClick = { onPick(Sticker(id = st.id, url = st.url, isVideo = st.thumb.isNotBlank(), hasSound = st.thumb.isNotBlank())) },
                                        onLongClick = { menuFor = st }
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                AsyncImage(
                                    model = if (st.thumb.isNotBlank()) st.thumb else st.url,
                                    contentDescription = st.caption,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize().padding(4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    menuFor?.let { st ->
        val mine = st.ownerUid == myUid
        AlertDialog(
            onDismissRequest = { menuFor = null },
            title = { Text(if (mine) "ملصقك" else "ملصق في المكتبة") },
            text = {
                Text(
                    if (mine || isAdmin) "تقدر تحذفه من المكتبة (بيتمسح للكل)."
                    else "لو الملصق مش مناسب ابلّغ عنه. بعد ٣ بلاغات من ٣ أشخاص مختلفين بيختفي."
                )
            },
            confirmButton = {
                if (mine || isAdmin) {
                    TextButton(onClick = {
                        menuFor = null
                        scope.launch {
                            try {
                                StickerLibrary.delete(st.id)
                                all = all.filterNot { it.id == st.id }
                                shown = shown.filterNot { it.id == st.id }
                                info = "اتمسح من المكتبة"
                            } catch (e: Exception) { info = friendlyError(e) }
                        }
                    }) { Text("احذف من المكتبة") }
                }
                if (!mine) {
                    TextButton(onClick = {
                        menuFor = null
                        scope.launch {
                            try {
                                StickerLibrary.report(st.id)
                                info = "تم الإبلاغ، شكرًا"
                            } catch (e: Exception) { info = friendlyError(e) }
                        }
                    }) { Text("ابلّغ عن الملصق") }
                }
            },
            dismissButton = { TextButton(onClick = { menuFor = null }) { Text("إلغاء") } }
        )
    }
}
