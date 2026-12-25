package com.creatix.chatapp.ui.screens

import com.creatix.chatapp.ui.components.TipIconButton
import com.creatix.chatapp.R
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.creatix.chatapp.data.ChatUser
import com.creatix.chatapp.ui.theme.ChatAppBrandGradient
import com.creatix.chatapp.viewmodel.AuthViewModel
import com.creatix.chatapp.viewmodel.ChatViewModel
import com.creatix.chatapp.viewmodel.CreateGroupState
import com.creatix.chatapp.ui.theme.chatSwitchColors
import com.creatix.chatapp.ui.theme.AccentGreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateGroupScreen(
    authViewModel: AuthViewModel,
    chatViewModel: ChatViewModel,
    onBack: () -> Unit,
    onGroupCreated: (String) -> Unit
) {
    val myUid = authViewModel.currentUid ?: return
    val users by chatViewModel.users.collectAsState()
    val createState by chatViewModel.createGroupState.collectAsState()

    var groupName by remember { mutableStateOf("") }
    var isChannel by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf("") }
    val selectedMemberIds = remember { mutableStateListOf<String>() }

    LaunchedEffect(Unit) { chatViewModel.loadUsers(myUid) }

    LaunchedEffect(createState) {
        val state = createState
        if (state is CreateGroupState.Success) {
            onGroupCreated(state.groupId)
            chatViewModel.resetCreateGroupState()
        }
    }

    DisposableEffect(Unit) {
        onDispose { chatViewModel.resetCreateGroupState() }
    }

    val filteredUsers = remember(users, searchText) {
        if (searchText.isBlank()) {
            users.filter { !it.noGroupAdds }
        } else {
            users.filter { !it.noGroupAdds }.filter {
                it.displayName.contains(searchText, ignoreCase = true) ||
                    it.email.contains(searchText, ignoreCase = true)
            }
        }
    }

    Scaffold(
        topBar = {
            Box(modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)) {
                TopAppBar(
                    title = { Text("جروب جديد", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold) },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                    navigationIcon = {
                        com.creatix.chatapp.ui.components.TipIconButton(
                            com.creatix.chatapp.R.drawable.ic_app_back,
                            "رجوع",
                            onBack
                        )
                    }
                )
            }
        },
        bottomBar = {
            Column(modifier = Modifier.navigationBarsPadding().imePadding().padding(16.dp)) {
                if (createState is CreateGroupState.Error) {
                    Text(
                        (createState as CreateGroupState.Error).message,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
                Button(
                    onClick = {
                        chatViewModel.createCustomGroup(groupName, myUid, selectedMemberIds.toList(), isChannel)
                    },
                    enabled = createState != CreateGroupState.Loading,
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize().background(AccentGreen, RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (createState == CreateGroupState.Loading) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = com.creatix.chatapp.ui.theme.OnAccent)
                        } else {
                            Text(
                                "إنشاء الجروب (${selectedMemberIds.size})",
                                color = com.creatix.chatapp.ui.theme.OnAccent,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = groupName,
                onValueChange = { groupName = it },
                label = { Text("اسم الجروب") },
                shape = RoundedCornerShape(16.dp),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(16.dp)
            )

            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("اعمله قناة")
                    Text("أنت بس اللي بتنشر والباقي بيقروا. بيتعمل كود دعوة تلقائي للمتابعين.", style = MaterialTheme.typography.bodySmall)
                }
                Switch(colors = chatSwitchColors(), checked = isChannel, onCheckedChange = { isChannel = it })
            }
            OutlinedTextField(
                value = searchText,
                onValueChange = { searchText = it },
                placeholder = { Text("دور على مستخدم بالاسم...") },
                leadingIcon = { Icon(painterResource(R.drawable.ic_app_search), contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
            )

            Spacer(Modifier.height(8.dp))

            if (filteredUsers.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text("مفيش مستخدمين مطابقين", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(filteredUsers, key = { it.uid }) { user ->
                        val isSelected = selectedMemberIds.contains(user.uid)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (isSelected) selectedMemberIds.remove(user.uid) else selectedMemberIds.add(user.uid)
                                }
                                .background(if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f) else Color.Transparent)
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            UserAvatar(user)
                            Spacer(Modifier.width(14.dp))
                            Text(
                                user.displayName.ifBlank { user.email },
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.titleSmall
                            )
                            if (isSelected) {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(AccentGreen),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(painterResource(R.drawable.ic_app_check),
                                        contentDescription = "متختار",
                                        tint = com.creatix.chatapp.ui.theme.OnAccent,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UserAvatar(user: ChatUser) {
    if (user.photoUrl.isNotBlank()) {
        AsyncImage(
            model = user.photoUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(44.dp).clip(CircleShape)
        )
    } else {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Text(
                (user.displayName.firstOrNull() ?: '?').toString(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
