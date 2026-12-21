package com.creatix.chatapp.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.creatix.chatapp.repository.FriendRequest
import com.creatix.chatapp.repository.SocialRepository
import com.creatix.chatapp.viewmodel.SocialViewModel
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/** بانر للي لسه معندوش يوزرنيم (زي بانر النسخ الاحتياطي): يقرا بس لحد ما يعمل واحد */
@Composable
fun UsernameBanner(onClick: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(I18n.s(R.string.set_username_privacy), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onErrorContainer)
            Spacer(Modifier.height(4.dp))
            Text(
                I18n.s(R.string.without_username_can_only_read_cant_send),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = onClick) { Text(I18n.s(R.string.set_username)) }
        }
    }
}

@Composable
fun CreateUsernameDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var value by remember { mutableStateOf("") }
    val valid = SocialRepository.USERNAME_REGEX.matches(value)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(I18n.s(R.string.pick_username)) },
        text = {
            Column {
                Text(I18n.s(R.string.permanent_cant_changed_later_3_20))
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = value,
                    onValueChange = { v -> value = v.lowercase().filter { it.code < 128 && (it.isLetterOrDigit() || it == '_' || it == '.') }.take(20) },
                    prefix = { Text("@") }, singleLine = true
                )
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { onConfirm(value) }) { Text(I18n.s(R.string.reserve)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(I18n.s(R.string.cancel)) } }
    )
}

@Composable
fun AddFriendDialog(vm: SocialViewModel, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val result by vm.lookup.collectAsState()
    var value by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { vm.clearLookup(); onDismiss() },
        title = { Text(I18n.s(R.string.add_friend_username)) },
        text = {
            Column {
                OutlinedTextField(
                    value = value, onValueChange = { value = it.trim() }, prefix = { Text("@") },
                    singleLine = true, placeholder = { Text(I18n.s(R.string.exact_username)) }
                )
                Spacer(Modifier.height(8.dp))
                Button(enabled = value.isNotBlank(), onClick = { vm.search(value) }) { Text(I18n.s(R.string.search)) }
                result?.let { r ->
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (r.photoUrl.isNotBlank()) {
                            AsyncImage(model = r.photoUrl, contentDescription = null, contentScale = ContentScale.Crop,
                                modifier = Modifier.size(44.dp).clip(CircleShape))
                        } else Box(Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(r.displayName, fontWeight = FontWeight.Bold)
                            Text(com.creatix.chatapp.i18n.Bidi.ltr("@${r.username}"), style = MaterialTheme.typography.bodySmall)
                        }
                        val self = r.uid == com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid
                        if (self) Text(I18n.s(R.string.thats_own_account), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        Button(enabled = !self, onClick = { vm.sendRequest(context, r.uid) }) { Text(I18n.s(R.string.add)) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { vm.clearLookup(); onDismiss() }) { Text(I18n.s(R.string.close_2)) } }
    )
}

@Composable
fun RequestRow(req: FriendRequest, onAccept: () -> Unit, onDecline: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (req.fromPhoto.isNotBlank()) {
            AsyncImage(model = req.fromPhoto, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.size(44.dp).clip(CircleShape))
        } else Box(Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(req.fromName.ifBlank { I18n.s(R.string.user) }, fontWeight = FontWeight.Bold)
            Text(I18n.s(R.string.wants_add, req.fromUsername), style = MaterialTheme.typography.bodySmall)
        }
        TextButton(onClick = onDecline) { Text(I18n.s(R.string.decline)) }
        Button(onClick = onAccept) { Text(I18n.s(R.string.accept)) }
    }
}
