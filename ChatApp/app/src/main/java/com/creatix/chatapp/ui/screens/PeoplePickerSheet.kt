package com.creatix.chatapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.creatix.chatapp.data.ChatGroup
import com.creatix.chatapp.data.ChatUser
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/**
 * قايمة اختيار أشخاص/جروبات موحّدة: بوتوم شيت كامل، كل صف بصورة (أو حرف) + اسم + يوزرنيم.
 * القاعدة: أي قايمة فيها ناس أو جروبات تبقى بالشكل ده، مش بوب أب صغير.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeoplePickerSheet(
    title: String,
    people: List<ChatUser>,
    groups: List<ChatGroup> = emptyList(),
    header: String = "",
    searchable: Boolean = false,
    multiSelect: Boolean = false,
    confirmLabel: String = I18n.s(R.string.done),
    preselect: Set<String> = emptySet(),
    extraTop: (@Composable () -> Unit)? = null,
    onPickPerson: (ChatUser) -> Unit = {},
    onPickGroup: (ChatGroup) -> Unit = {},
    onConfirm: (List<String>) -> Unit = {},
    onClose: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheetState) {
        PeoplePickerContent(
            title = title,
            people = people,
            groups = groups,
            header = header,
            searchable = searchable,
            multiSelect = multiSelect,
            confirmLabel = confirmLabel,
            preselect = preselect,
            extraTop = extraTop,
            onPickPerson = onPickPerson,
            onPickGroup = onPickGroup,
            onConfirm = onConfirm
        )
    }
}

/** جسم القايمة لوحده، عشان يترسم ويتشاف من غير شيت. */
@Composable
internal fun PeoplePickerContent(
    title: String,
    people: List<ChatUser>,
    groups: List<ChatGroup> = emptyList(),
    header: String = "",
    searchable: Boolean = false,
    multiSelect: Boolean = false,
    confirmLabel: String = I18n.s(R.string.done),
    preselect: Set<String> = emptySet(),
    extraTop: (@Composable () -> Unit)? = null,
    onPickPerson: (ChatUser) -> Unit = {},
    onPickGroup: (ChatGroup) -> Unit = {},
    onConfirm: (List<String>) -> Unit = {}
) {
    var query by remember { mutableStateOf("") }
    val selected = remember { mutableStateOf(preselect) }

    val filteredPeople = remember(query, people) {
        if (query.isBlank()) people else people.filter {
            it.displayName.contains(query, true) || it.username.contains(query, true) || it.email.contains(query, true)
        }
    }
    val filteredGroups = remember(query, groups) {
        if (query.isBlank()) groups else groups.filter { it.name.contains(query, true) }
    }

    Column(Modifier.fillMaxWidth()) {
        Text(
            title,
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
        )
        if (header.isNotBlank()) {
            Text(
                header,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp)
            )
        }
        if (searchable) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(I18n.s(R.string.search_name_username)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
            extraTop?.let { item { it() } }
            if (filteredGroups.isNotEmpty()) {
                item { PickerSectionTitle(I18n.s(R.string.groups)) }
                items(filteredGroups, key = { "g" + it.id }) { g ->
                    PickerRow(
                        name = g.name.ifBlank { I18n.s(R.string.group) },
                        sub = I18n.s(R.string.members_2, g.memberIds.size),
                        photoUrl = g.photoUrl,
                        isGroup = true,
                        selected = multiSelect && selected.value.contains(g.id),
                        multi = multiSelect,
                        onClick = {
                            if (multiSelect) {
                                selected.value = if (selected.value.contains(g.id)) selected.value - g.id else selected.value + g.id
                            } else onPickGroup(g)
                        }
                    )
                }
            }
            if (filteredPeople.isNotEmpty()) {
                item { PickerSectionTitle(I18n.s(R.string.people)) }
                items(filteredPeople, key = { "p" + it.uid }) { u ->
                    PickerRow(
                        name = u.displayName.ifBlank { u.email },
                        sub = if (u.username.isNotBlank()) com.creatix.chatapp.i18n.Bidi.ltr("@${u.username}") else u.email,
                        photoUrl = u.photoUrl,
                        isGroup = false,
                        selected = multiSelect && selected.value.contains(u.uid),
                        multi = multiSelect,
                        onClick = {
                            if (multiSelect) {
                                selected.value = if (selected.value.contains(u.uid)) selected.value - u.uid else selected.value + u.uid
                            } else onPickPerson(u)
                        }
                    )
                }
            }
            if (filteredPeople.isEmpty() && filteredGroups.isEmpty()) {
                item {
                    Text(
                        I18n.s(R.string.no_results_2),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)
                    )
                }
            }
            item { Spacer(Modifier.height(10.dp)) }
        }
        if (multiSelect) {
            Button(
                onClick = { onConfirm(selected.value.toList()) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            ) { Text("$confirmLabel (${selected.value.size})") }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun PickerSectionTitle(text: String) {
    Text(
        text,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        fontSize = 13.sp,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp)
    )
}

/** صف موحّد: صورة 48dp أو حرف، اسم، سطر تحت (يوزرنيم/إيميل/عدد أعضاء) */
@Composable
fun PickerRow(
    name: String,
    sub: String,
    photoUrl: String,
    isGroup: Boolean,
    selected: Boolean,
    multi: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (photoUrl.isNotBlank()) {
            AsyncImage(
                model = photoUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(48.dp).clip(if (isGroup) androidx.compose.foundation.shape.RoundedCornerShape(14.dp) else CircleShape)
            )
        } else {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(if (isGroup) androidx.compose.foundation.shape.RoundedCornerShape(14.dp) else CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    (name.firstOrNull() ?: '?').toString(),
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name.ifBlank { I18n.s(R.string.user) }, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotBlank()) {
                Text(
                    sub,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (multi) {
            Checkbox(checked = selected, onCheckedChange = { onClick() })
        } else {
            Icon(
                painter = androidx.compose.ui.res.painterResource(com.creatix.chatapp.R.drawable.ic_app_check),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.0f)
            )
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
}
