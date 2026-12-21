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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.creatix.chatapp.data.LibrarySticker
import com.creatix.chatapp.data.Sticker
import com.creatix.chatapp.data.StickerLibrary
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.clickable
import com.creatix.chatapp.i18n.I18n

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
            error = friendlyError(e, I18n.s(R.string.couldnt_load_library))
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
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.88f).padding(horizontal = 10.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            I18n.s(R.string.sticker_library),
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            I18n.s(R.string.tap_send_long_press_report),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TipIconButton(R.drawable.ic_app_close, I18n.s(R.string.close), onClose)
                }

                Spacer(Modifier.height(12.dp))

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    textStyle = LocalTextStyle.current.copy(fontSize = 14.sp),
                    placeholder = { Text(I18n.s(R.string.search_word_laugh_sad_cat), fontSize = 13.sp) },
                    leadingIcon = {
                        Icon(
                            painterResource(R.drawable.ic_app_search),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        unfocusedBorderColor = Color.Transparent,
                        focusedBorderColor = com.creatix.chatapp.ui.theme.AccentGreen
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                info?.let {
                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(com.creatix.chatapp.ui.theme.AccentGreen.copy(alpha = 0.14f))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
                    }
                }

                Spacer(Modifier.height(10.dp))

                when {
                    loading || searching -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = com.creatix.chatapp.ui.theme.AccentGreen,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    error != null -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Text(error!!, fontSize = 13.sp, color = MaterialTheme.colorScheme.error)
                    }
                    shown.isEmpty() -> Column(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_app_star),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            if (query.isBlank()) I18n.s(R.string.library_still_empty) else I18n.s(R.string.no_stickers_close, query),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (query.isBlank()) I18n.s(R.string.publish_first_sticker_shows_here) else I18n.s(R.string.try_another_word),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    else -> LazyVerticalGrid(
                        columns = GridCells.Fixed(5),
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(shown, key = { it.id }) { st ->
                            Box(
                                modifier = Modifier
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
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
                                    modifier = Modifier.fillMaxSize().padding(3.dp)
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
        Dialog(onDismissRequest = { menuFor = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(vertical = 8.dp)
            ) {
                Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)) {
                    Text(
                        if (mine) I18n.s(R.string.sticker_2) else I18n.s(R.string.sticker_in_library),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (mine || isAdmin) I18n.s(R.string.can_delete_library_its_removed_everyone)
                        else I18n.s(R.string.if_sticker_isnt_appropriate_report_after_3),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (mine || isAdmin) {
                    StickerMenuRow(R.drawable.ic_app_trash, I18n.s(R.string.delete_library)) {
                        menuFor = null
                        scope.launch {
                            try {
                                StickerLibrary.delete(st.id)
                                all = all.filterNot { it.id == st.id }
                                shown = shown.filterNot { it.id == st.id }
                                info = I18n.s(R.string.deleted_library)
                            } catch (e: Exception) { info = friendlyError(e) }
                        }
                    }
                }
                if (!mine) {
                    StickerMenuRow(R.drawable.ic_app_shield, I18n.s(R.string.report_sticker)) {
                        menuFor = null
                        scope.launch {
                            try {
                                StickerLibrary.report(st.id)
                                info = I18n.s(R.string.reported_thanks)
                            } catch (e: Exception) { info = friendlyError(e) }
                        }
                    }
                }
                StickerMenuRow(R.drawable.ic_app_close, I18n.s(R.string.cancel)) { menuFor = null }
            }
        }
    }
}

@Composable
private fun StickerMenuRow(icon: Int, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(19.dp)
        )
        Spacer(Modifier.width(12.dp))
        Text(label, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}
