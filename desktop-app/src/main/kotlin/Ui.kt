import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import javax.swing.JFileChooser

private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

@Composable
fun App(onShow: () -> Unit = {}, onExit: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var screen by remember { mutableStateOf("loading") } // loading, login, gate, main
    var loginErr by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var gateMode by remember { mutableStateOf("wait") } // wait, setup, code
    var gateText by remember { mutableStateOf("") }
    var gateErr by remember { mutableStateOf("") }
    var gateReason by remember { mutableStateOf("") }

    fun startGate() {
        screen = "gate"; gateMode = "wait"; gateErr = ""; gateText = "بنتحقق من الحماية..."
        scope.launch {
            try {
                val reason = io { Gate.reason(Auth.uid) }
                if (reason == null) { E2ee.load(Auth.uid); screen = "main"; return@launch }
                gateReason = reason
                if (!io { Gate.hasMailPin(Auth.uid) }) { gateMode = "setup"; gateText = "مطلوب إعداد Creatix Mail على موبايلك الأول."; return@launch }
                io { Gate.issue(Auth.uid, reason) }
                gateMode = "code"
                gateText = (when (reason) {
                    "تفعيل الحساب" -> "لازم نتأكد من حسابك. "
                    "تفعيل حماية الدخول" -> "الحماية بخطوتين إجبارية لكل الحسابات. "
                    else -> "الجهاز ده جديد على حسابك. "
                }) + "بعتنا كود من ٦ أرقام لتطبيق Creatix Mail على موبايلك: افتحه (أول مرة وافق على الجهاز من جهازك القديم أو اكتب كلمات الاسترجاع)، وهتلاقي الكود في الوارد (صالح ١٠ دقايق)."
            } catch (e: Exception) {
                gateMode = "setup"; gateText = "معرفتش أتحقق من الحماية."; gateErr = friendlyError(e)
            }
        }
    }

    LaunchedEffect(Unit) {
        val ok = io { Session.restore() }
        if (ok) startGate() else screen = "login"
    }

    when (screen) {
        "loading" -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        "login" -> LoginScreen(loginErr, busy) { email, pass ->
            if (email.isBlank() || pass.isEmpty()) { loginErr = "اكتب الإيميل والباسورد"; return@LoginScreen }
            busy = true; loginErr = ""
            scope.launch {
                try { io { Auth.signIn(email.trim(), pass); Session.save() }; startGate() }
                catch (e: Exception) { loginErr = friendlyError(e) }
                busy = false
            }
        }
        "gate" -> GateScreen(gateMode, gateText, gateErr,
            onCode = { code ->
                scope.launch {
                    val err = io { Gate.check(Auth.uid, code) }
                    if (err != null) gateErr = err else { E2ee.load(Auth.uid); screen = "main" }
                }
            },
            onRetry = { startGate() },
            onLogout = { Auth.signOut(); Session.clear(); screen = "login" })
        else -> MainScreen(onLogout = {
            Auth.signOut(); Session.clear(); Store.wipeCache(); Notify.exit(); screen = "login"
        }, onShow = onShow, onExit = onExit)
    }
}

@Composable
fun LoginScreen(err: String, busy: Boolean, onLogin: (String, String) -> Unit) {
    var email by remember { mutableStateOf(Session.savedEmail()) }
    var pass by remember { mutableStateOf("") }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.width(360.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Chatapp", fontSize = 30.sp)
            Text("سجّل دخول بحسابك", color = Color.Gray)
            OutlinedTextField(email, { email = it }, label = { Text("الإيميل") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(pass, { pass = it }, label = { Text("الباسورد") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { if (it.key == Key.Enter && it.type == KeyEventType.KeyDown) { onLogin(email, pass); true } else false })
            if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error)
            Button(onClick = { onLogin(email, pass) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(if (busy) "..." else "تسجيل الدخول") }
        }
    }
}

@Composable
fun GateScreen(mode: String, text: String, err: String, onCode: (String) -> Unit, onRetry: () -> Unit, onLogout: () -> Unit) {
    var code by remember { mutableStateOf("") }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.width(420.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("التحقق بخطوتين", fontSize = 24.sp)
            Text(text, color = Color.Gray)
            if (mode == "code") {
                OutlinedTextField(code, { code = it.filter { c -> c.isDigit() }.take(6) }, label = { Text("الكود (٦ أرقام)") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                    .onPreviewKeyEvent { if (it.key == Key.Enter && it.type == KeyEventType.KeyDown) { onCode(code); true } else false })
                Button(onClick = { onCode(code) }, modifier = Modifier.fillMaxWidth()) { Text("تأكيد") }
                TextButton(onClick = onRetry) { Text("ابعت كود جديد") }
            }
            if (mode == "setup") Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) { Text("تم، تحقق") }
            if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = onLogout) { Text("تسجيل خروج") }
        }
    }
}

@Composable
fun MainScreen(onLogout: () -> Unit, onShow: () -> Unit = {}, onExit: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val me = Auth.uid
    var myName by remember { mutableStateOf("") }
    var profile by remember { mutableStateOf<Map<String, Any?>?>(null) }
    var convs by remember { mutableStateOf<List<Conv>>(emptyList()) }
    var loadingConvs by remember { mutableStateOf(true) }
    var sel by remember { mutableStateOf<Conv?>(null) }
    var msgs by remember { mutableStateOf<List<Msg>>(emptyList()) }
    var search by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var pollErr by remember { mutableStateOf("") }
    var info by remember { mutableStateOf("") }
    var encOn by remember { mutableStateOf(E2ee.enabled()) }
    var showEnc by remember { mutableStateOf(false) }
    var showProfile by remember { mutableStateOf(false) }
    var showReqs by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf(false) }
    var viewer by remember { mutableStateOf<Msg?>(null) }
    var reqs by remember { mutableStateOf<List<FriendReq>>(emptyList()) }
    var unread by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var notifOn by remember { mutableStateOf(Prefs.notif()) }
    var update by remember { mutableStateOf<Pair<String, String>?>(null) }
    var input by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var profileTick by remember { mutableStateOf(0) }

    fun loadConvs() {
        scope.launch {
            loadingConvs = true
            try { convs = io { Repo.conversations(me) }; status = "" } catch (e: Exception) { status = friendlyError(e) }
            loadingConvs = false
        }
    }
    LaunchedEffect(Unit) {
        Notify.init(onShow, onExit)
        myName = io { Repo.myName(me) }
        loadConvs()
        update = io { Updater.check() }
    }
    LaunchedEffect(profileTick) {
        try { profile = io { Social.profile(me) } } catch (e: Exception) { /* بنسيبها */ }
    }
    // تحديث قايمة المحادثات كل دقيقتين (قرايات أقل على السيرفر)
    LaunchedEffect(Unit) { while (true) { delay(120_000); try { convs = io { Repo.conversations(me) } } catch (e: Exception) { /* بنسيبها */ } } }

    // الرسايل: الكاش على طول، وبعدين تحديث رخيص كل ٣ ثواني + تحديث كامل كل ٣٠ ثانية
    LaunchedEffect(sel?.key, encOn) {
        val c = sel ?: return@LaunchedEffect
        msgs = io { Repo.cached(c, me) }
        var i = 0
        while (true) {
            try {
                val full = (i % 10 == 0) || msgs.isEmpty()
                val fresh = io {
                    if (full) Repo.recent(c, me, 40) else Repo.messagesSince(c, me, msgs.lastOrNull()?.timestamp ?: 0L)
                }
                if (fresh.isNotEmpty()) msgs = io { Repo.mergeAndSave(c, me, fresh) }
                pollErr = ""
            } catch (e: Exception) { pollErr = friendlyError(e) }
            i++
            delay(3000)
        }
    }

    // الإشعارات: كل دقيقة بنشوف مين عنده رسالة جديدة ومين بعتلك طلب صداقة
    LaunchedEffect(Unit) {
        var reqsLoaded = false
        while (true) {
            delay(60_000)
            try {
                val incoming = io { Social.incoming(me) }
                if (reqsLoaded) {
                    val known = reqs.map { it.id }.toSet()
                    incoming.filter { it.id !in known }.forEach { r ->
                        Notify.show("طلب صداقة", (r.fromName.ifBlank { "مستخدم" }) + " عايز يضيفك")
                    }
                }
                reqs = incoming
                reqsLoaded = true
                if (!Prefs.notif()) continue
                val friends = convs.filter { it.type == "private" }.map { it.id }
                if (friends.isEmpty()) continue
                val acts = io { Social.activity(me, friends) }
                for (a in acts) {
                    val prev = Prefs.getLong("ts_" + a.key)
                    if (a.ts <= prev) continue
                    Prefs.setLong("ts_" + a.key, a.ts)
                    if (prev == 0L || sel?.key == a.key) continue
                    val chatId = a.chatId.removePrefix("chats/")
                    val last = if (a.group) null else io { Repo.lastOf(chatId) }
                    if (!a.group && (last == null || last.senderId == me)) continue
                    val name = if (a.group) a.name else convs.firstOrNull { it.key == a.key }?.name ?: "رسالة جديدة"
                    val preview = when {
                        a.group -> if (a.preview.startsWith("🔒")) "رسالة جديدة" else a.preview.ifBlank { "رسالة جديدة" }
                        last == null -> "رسالة جديدة"
                        last.fileUrl.isNotEmpty() -> when (last.fileType) {
                            "image" -> "📷 صورة"; "video" -> "🎬 فيديو"; "audio" -> "🎵 مقطع صوتي"; "sticker" -> "🏷 ملصق"; else -> "📄 ملف"
                        }
                        last.text.startsWith("enc1:") -> "🔒 رسالة مشفرة"
                        else -> Repo.displayText(last)
                    }
                    Notify.show(name, preview)
                    unread = unread + (a.key to ((unread[a.key] ?: 0) + 1))
                }
            } catch (e: Exception) { /* الإشعارات مش بتوقف الشات */ }
        }
    }

    fun send() {
        val c = sel ?: return
        val t = input.trim()
        if (t.isEmpty() || sending) return
        sending = true; input = ""
        scope.launch {
            try {
                io { Repo.sendText(c, me, myName, t) }
                msgs = io { Repo.mergeAndSave(c, me, Repo.recent(c, me, 40)) }
            } catch (e: Exception) { input = t; status = friendlyError(e) }
            sending = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        update?.let { u ->
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primaryContainer).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("فيه نسخة جديدة (${u.first})", Modifier.weight(1f))
                TextButton(onClick = { try { java.awt.Desktop.getDesktop().browse(java.net.URI(u.second)) } catch (e: Exception) { } }) { Text("نزّلها") }
                TextButton(onClick = { update = null }) { Text("بعدين") }
            }
        }
        Row(Modifier.weight(1f).fillMaxWidth()) {
            // ---------- القايمة ----------
            Column(Modifier.width(330.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f))) {
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(myName.ifEmpty { "Chatapp" }, Modifier.weight(1f), fontSize = 18.sp, maxLines = 1)
                    MiniBtn(if (notifOn) "🔔" else "🔕") {
                        notifOn = !notifOn; Prefs.setNotif(notifOn)
                        if (notifOn) Notify.show("الإشعارات شغالة", "هنبلغك أول ما حد يبعتلك")
                    }
                    MiniBtn("👥", reqs.size) { showReqs = true }
                    MiniBtn("👤") { showProfile = true }
                    MiniBtn(if (encOn) "🔒" else "🔓") { showEnc = true }
                    MiniBtn("↻") { loadConvs() }
                }
                OutlinedTextField(search, { search = it }, placeholder = { Text("🔎 دوّر على محادثة") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp))
                if (loadingConvs && convs.isEmpty()) Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                LazyColumn(Modifier.fillMaxSize()) {
                    items(convs.filter { search.isBlank() || it.name.contains(search.trim(), ignoreCase = true) }, key = { it.key }) { c ->
                        val active = sel?.key == c.key
                        Row(
                            Modifier.fillMaxWidth().background(if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                .clickable { sel = c; unread = unread - c.key }.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(38.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(19.dp)), contentAlignment = Alignment.Center) {
                                Text(c.name.replace(Regex("^\\S+\\s"), "").take(1).ifEmpty { "?" }, color = MaterialTheme.colorScheme.onPrimary)
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(c.name, maxLines = 1, modifier = Modifier.weight(1f))
                            val n = unread[c.key] ?: 0
                            if (n > 0) Box(Modifier.size(20.dp).background(Color(0xFFE53935), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                                Text(if (n > 9) "9+" else "$n", fontSize = 10.sp, color = Color.White)
                            }
                        }
                    }
                }
            }
            // ---------- الشات ----------
            Column(Modifier.weight(1f).fillMaxHeight()) {
                val c = sel
                if (c == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("اختار محادثة من القايمة", color = Color.Gray) }
                } else {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(c.name + (if (c.type == "private" && encOn) " 🔒" else ""), fontSize = 18.sp, modifier = Modifier.weight(1f))
                        if (c.type == "private" && encOn) Text("مشفّر", fontSize = 11.sp, color = Color.Gray)
                    }
                    HorizontalDivider()
                    val listState = rememberLazyListState()
                    LaunchedEffect(c.key) { if (msgs.isNotEmpty()) listState.scrollToItem(msgs.lastIndex) }
                    LaunchedEffect(msgs.size) {
                        if (msgs.isEmpty()) return@LaunchedEffect
                        val shown = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                        if (shown >= msgs.lastIndex - 2) listState.scrollToItem(msgs.lastIndex)
                    }
                    LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp), state = listState, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(msgs, key = { it.id }) { m ->
                            Bubble(m, m.senderId == me, c.type != "private", onView = { viewer = it }, onError = { status = it })
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(input, { input = it }, placeholder = { Text("اكتب رسالة...") }, modifier = Modifier.weight(1f).onPreviewKeyEvent {
                            if (it.key == Key.Enter && it.type == KeyEventType.KeyDown && !it.isShiftPressed) { send(); true } else false
                        }, maxLines = 4)
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = { send() }, enabled = !sending) { Text("إرسال") }
                    }
                }
            }
        }
        val shown = status.ifEmpty { pollErr }.ifEmpty { info }
        if (shown.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(shown, Modifier.weight(1f), fontSize = 12.sp,
                    color = if (status.isNotEmpty() || pollErr.isNotEmpty()) MaterialTheme.colorScheme.error else Color.Gray)
                MiniBtn("✕") { status = ""; info = ""; pollErr = "" }
            }
        }
    }

    if (showEnc) EncDialog(me, encOn, onClose = { showEnc = false }, onChanged = { encOn = E2ee.enabled() })
    if (showProfile) ProfileDialog(
        me = me, profile = profile, onClose = { showProfile = false },
        onReload = { profileTick++ },
        onLogout = { showProfile = false; onLogout() },
        onInfo = { info = it }, onError = { status = it }
    )
    if (showReqs) RequestsDialog(
        reqs = reqs, onClose = { showReqs = false }, onAddFriend = { showReqs = false; showAdd = true },
        onAccept = { r ->
            scope.launch {
                try { io { Social.accept(me, r) }; reqs = io { Social.incoming(me) }; loadConvs(); info = "بقيتوا أصحاب" }
                catch (e: Exception) { status = friendlyError(e) }
            }
        },
        onDecline = { r ->
            scope.launch {
                try { io { Social.decline(r) }; reqs = io { Social.incoming(me) } }
                catch (e: Exception) { status = friendlyError(e) }
            }
        }
    )
    if (showAdd) AddFriendDialog(
        me = me, myName = myName, myUsername = profile?.get("username") as? String ?: "",
        myPhoto = profile?.get("photoUrl") as? String ?: "",
        onClose = { showAdd = false }, onDone = { msg -> info = msg; loadConvs() }
    )
    viewer?.let { v -> ImageViewer(v, onClose = { viewer = null }, onError = { status = it }) }
}

@Composable
fun MiniBtn(text: String, badge: Int = 0, onClick: () -> Unit) {
    Box(Modifier.size(34.dp).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(text, fontSize = 16.sp)
        if (badge > 0) Box(
            Modifier.align(Alignment.TopEnd).size(16.dp).background(Color(0xFFE53935), RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center
        ) { Text(if (badge > 9) "9+" else "$badge", fontSize = 9.sp, color = Color.White) }
    }
}

@Composable
fun Bubble(m: Msg, mine: Boolean, group: Boolean, onView: (Msg) -> Unit, onError: (String) -> Unit) {
    val time = remember(m.timestamp) { SimpleDateFormat("HH:mm").format(Date(m.timestamp)) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.Start else Arrangement.End) {
        Column(
            Modifier.widthIn(max = 520.dp).background(if (mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)).padding(10.dp)
        ) {
            val fg = if (mine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
            if (group && !mine && m.senderName.isNotEmpty()) Text(m.senderName, fontSize = 12.sp, color = fg.copy(alpha = 0.8f))
            if (m.replyText.isNotEmpty()) Text("↩ " + (if (m.replyText == "🔒") "رسالة" else m.replyText), fontSize = 12.sp, color = fg.copy(alpha = 0.7f))
            if (!m.deleted) BubbleMedia(m, mine, onView, onError)
            val t = Repo.displayText(m)
            if (t.isNotEmpty()) Text(t, color = fg)
            Text((if (m.edited) "(معدلة) " else "") + time, fontSize = 11.sp, color = fg.copy(alpha = 0.7f))
        }
    }
}

@Composable
fun BubbleMedia(m: Msg, mine: Boolean, onView: (Msg) -> Unit, onError: (String) -> Unit) {
    val hasFile = m.fileUrl.isNotEmpty() && m.fileType !in listOf("poll", "contact", "event")
    if (!hasFile) return
    if (m.fileType == "sticker") {
        val bmp = rememberImage(m)
        val b = bmp.first
        when {
            b != null -> Image(b, contentDescription = "ملصق", modifier = Modifier.size(110.dp), contentScale = ContentScale.Fit)
            bmp.second.isNotEmpty() -> Text(bmp.second, fontSize = 12.sp, color = Color.Gray)
            else -> Text("🏷 ملصق", fontSize = 13.sp)
        }
        return
    }
    if (Media.isOnce(m)) {
        var opened by remember(m.id) { mutableStateOf(Prefs.getStr("once_" + m.id) == "1") }
        when {
            mine -> Text("📷 صورة مرة واحدة (اتبعتت)", fontSize = 13.sp)
            opened -> Text("📷 اتفتحت (مرة واحدة)", fontSize = 13.sp)
            else -> TextButton(onClick = { opened = true; Prefs.setStr("once_" + m.id, "1"); onView(m) }, contentPadding = PaddingValues(0.dp)) {
                Text("📷 صورة مرة واحدة، اضغط للفتح", fontSize = 13.sp)
            }
        }
        return
    }
    when (m.fileType) {
        "image" -> {
            val bmp = rememberImage(m)
            val b = bmp.first
            when {
                b != null -> Image(b, contentDescription = "صورة", modifier = Modifier.widthIn(max = 280.dp).heightIn(max = 260.dp).clickable { onView(m) }, contentScale = ContentScale.Fit)
                bmp.second.isNotEmpty() -> Text(bmp.second, fontSize = 12.sp, color = Color.Gray)
                else -> Box(Modifier.size(140.dp).background(Color(0x22000000), RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) { Text("بننزّل الصورة...", fontSize = 12.sp) }
            }
        }
        "video" -> MediaButton(m, "▶ تشغيل الفيديو", onError)
        "audio" -> MediaButton(m, "🎵 تشغيل المقطع الصوتي", onError)
        else -> MediaButton(m, "📄 حفظ الملف", onError)
    }
}

/** بيحمّل صورة الرسالة من الكاش أو السيرفر ويرجّع الصورة أو رسالة الخطأ */
@Composable
fun rememberImage(m: Msg): Pair<ImageBitmap?, String> {
    var bmp by remember(m.fileUrl) { mutableStateOf<ImageBitmap?>(null) }
    var err by remember(m.fileUrl) { mutableStateOf("") }
    LaunchedEffect(m.fileUrl) {
        try {
            val bytes = io { Media.plainBytes(m) }
            bmp = org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
        } catch (e: Exception) { err = if (e is MediaError) (e.message ?: "الصورة مش متاحة") else "الصورة مش متاحة" }
    }
    return bmp to err
}

@Composable
fun MediaButton(m: Msg, label: String, onError: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    TextButton(enabled = !busy, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp), onClick = {
        busy = true
        scope.launch {
            try {
                if (m.fileType == "video" || m.fileType == "audio") {
                    val f = io { Media.tempFile(m) }
                    Media.openExternal(f)
                } else {
                    val bytes = io { Media.plainBytes(m) }
                    val mime = Media.mimeOf(bytes, m.fileType)
                    val dest = chooseSave(Media.neutralName(m, mime))
                    if (dest != null) io { dest.writeBytes(bytes) }
                }
            } catch (e: Exception) { onError(if (e is MediaError) (e.message ?: friendlyError(e)) else friendlyError(e)) }
            busy = false
        }
    }) { Text(if (busy) "..." else label, fontSize = 13.sp) }
}

@Composable
fun ImageViewer(m: Msg, onClose: () -> Unit, onError: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val bmp = rememberImage(m)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("صورة") },
        text = {
            val b = bmp.first
            if (b != null) Image(b, contentDescription = "صورة", modifier = Modifier.widthIn(max = 760.dp).heightIn(max = 520.dp), contentScale = ContentScale.Fit)
            else Text(if (bmp.second.isNotEmpty()) bmp.second else "بننزّل الصورة...", fontSize = 13.sp, color = Color.Gray)
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    try {
                        val bytes = io { Media.plainBytes(m) }
                        val mime = Media.mimeOf(bytes, m.fileType)
                        val dest = chooseSave(Media.neutralName(m, mime))
                        if (dest != null) io { dest.writeBytes(bytes) }
                    } catch (e: Exception) { onError(if (e is MediaError) (e.message ?: friendlyError(e)) else friendlyError(e)) }
                }
            }) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("إغلاق") } }
    )
}

@Composable
fun EncDialog(uid: String, on: Boolean, onClose: () -> Unit, onChanged: () -> Unit) {
    val scope = rememberCoroutineScope()
    var pw by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (on) "🔒 التشفير مفتوح" else "فتح التشفير") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("المفتاح السري بتاع التشفير موجود على موبايلك بس، وكود الإيميل مش بيدّيه للكمبيوتر. عشان تفتح الشات المشفر هنا اكتب كلمة سر النسخة الاحتياطية للمفتاح (اللي عملتها من الموبايل: الإعدادات > التشفير > نسخة احتياطية). المفتاح بيتخزن على الجهاز ده بس وبيتمسح لما تقفل التشفير.", fontSize = 13.sp, color = Color.Gray)
                if (!on) {
                    OutlinedTextField(pw, { pw = it }, label = { Text("كلمة سر النسخة الاحتياطية") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                    if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            if (on) TextButton(onClick = { E2ee.lock(uid); onChanged(); onClose() }) { Text("اقفل التشفير هنا") }
            else TextButton(enabled = !busy && pw.isNotEmpty(), onClick = {
                busy = true; err = ""
                scope.launch {
                    val e = io { E2ee.unlock(uid, pw) }
                    busy = false
                    if (e != null) err = e else { pw = ""; onChanged(); onClose() }
                }
            }) { Text(if (busy) "..." else "افتح") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("إغلاق") } }
    )
}

@Composable
fun ProfileDialog(me: String, profile: Map<String, Any?>?, onClose: () -> Unit, onReload: () -> Unit, onLogout: () -> Unit, onInfo: (String) -> Unit, onError: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val name = (profile?.get("displayName") as? String).takeUnless { it.isNullOrBlank() } ?: (profile?.get("username") as? String) ?: "مستخدم"
    val username = profile?.get("username") as? String ?: ""
    val email = profile?.get("email") as? String ?: Auth.email
    val photo = profile?.get("photoUrl") as? String ?: ""
    var bio by remember(profile) { mutableStateOf(profile?.get("bio") as? String ?: "") }
    var busy by remember { mutableStateOf(false) }
    var showName by remember { mutableStateOf(false) }
    var avatar by remember(photo) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(photo) {
        if (photo.isNotBlank()) {
            val f = io { Media.photoFile(photo) }
            if (f != null) try { avatar = org.jetbrains.skia.Image.makeFromEncoded(f.readBytes()).toComposeImageBitmap() } catch (e: Exception) { /* بنسيب الحرف */ }
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("حسابي") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val a = avatar
                    if (a != null) Image(a, contentDescription = null, modifier = Modifier.size(56.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                    else Box(Modifier.size(56.dp).background(MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                        Text(name.take(1), color = MaterialTheme.colorScheme.onPrimary, fontSize = 20.sp)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(name, fontSize = 17.sp)
                        Text(if (username.isBlank()) "معندكش يوزرنيم" else "@$username", fontSize = 13.sp, color = Color.Gray)
                        Text(email, fontSize = 12.sp, color = Color.Gray)
                    }
                }
                if (username.isBlank()) {
                    Text("من غير يوزرنيم مش هتقدر تبعت رسايل ولا حد يقدر يضيفك. اليوزرنيم دايم ومينفعش يتغير بعد كده.", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                    Button(onClick = { showName = true }, enabled = !busy) { Text("اعمل يوزرنيم") }
                }
                HorizontalDivider()
                OutlinedTextField(bio, { bio = it }, label = { Text("البايو (نبذة عنك)") }, modifier = Modifier.fillMaxWidth(), maxLines = 3)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !busy, onClick = {
                        busy = true
                        scope.launch {
                            try { io { Social.saveBio(me, bio.trim()) }; onInfo("اتحفظ البايو"); onReload() }
                            catch (e: Exception) { onError(friendlyError(e)) }
                            busy = false
                        }
                    }) { Text("حفظ البايو") }
                    TextButton(enabled = !busy, onClick = {
                        val f = chooseImage() ?: return@TextButton
                        busy = true
                        scope.launch {
                            try {
                                val bytes = io { f.readBytes() }
                                val mime = Media.mimeOf(bytes, "image")
                                val url = io { Social.uploadPhoto(bytes, mime) }
                                io { Social.savePhoto(me, url) }
                                onInfo("اتغيرت صورتك"); onReload()
                            } catch (e: Exception) { onError(if (e is MediaError) (e.message ?: friendlyError(e)) else friendlyError(e)) }
                            busy = false
                        }
                    }) { Text("تغيير الصورة") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("إغلاق") } },
        dismissButton = { TextButton(onClick = onLogout) { Text("تسجيل خروج") } }
    )
    if (showName) {
        var value by remember { mutableStateOf("") }
        val valid = Social.USERNAME_REGEX.matches(value)
        AlertDialog(
            onDismissRequest = { showName = false },
            title = { Text("اختار يوزرنيم") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("دايم ومينفعش يتغير بعد كده. من 3 لـ 20 حرف إنجليزي صغير وأرقام و _ و .", fontSize = 13.sp)
                    OutlinedTextField(value, { v -> value = v.lowercase().filter { it.code < 128 && (it.isLetterOrDigit() || it == '_' || it == '.') }.take(20) }, prefix = { Text("@") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(enabled = valid && !busy, onClick = {
                    busy = true
                    scope.launch {
                        val err = io { Social.claimUsername(me, value, name, photo) }
                        busy = false
                        if (err != null) onError(err) else { onInfo("اتعمل اليوزرنيم @" + value); showName = false; onReload() }
                    }
                }) { Text("حجز") }
            },
            dismissButton = { TextButton(onClick = { showName = false }) { Text("إلغاء") } }
        )
    }
}

@Composable
fun RequestsDialog(
    reqs: List<FriendReq>, onClose: () -> Unit, onAddFriend: () -> Unit,
    onAccept: (FriendReq) -> Unit, onDecline: (FriendReq) -> Unit
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("طلبات الصداقة") },
        text = {
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (reqs.isEmpty()) Text("مفيش طلبات جديدة", color = Color.Gray)
                reqs.forEach { r ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(36.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                            Text((r.fromName.ifBlank { "م" }).take(1), fontSize = 15.sp)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(r.fromName.ifBlank { "مستخدم" }, fontSize = 15.sp)
                            Text("@" + r.fromUsername + " عايز يضيفك", fontSize = 12.sp, color = Color.Gray)
                        }
                        TextButton(onClick = { onDecline(r) }) { Text("رفض", fontSize = 13.sp) }
                        Button(onClick = { onAccept(r) }) { Text("قبول", fontSize = 13.sp) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onAddFriend) { Text("إضافة صاحب باليوزرنيم") } },
        dismissButton = { TextButton(onClick = onClose) { Text("إغلاق") } }
    )
}

@Composable
fun AddFriendDialog(me: String, myName: String, myUsername: String, myPhoto: String, onClose: () -> Unit, onDone: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var value by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<Map<String, Any?>?>(null) }
    var msg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("إضافة صاحب باليوزرنيم") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (myUsername.isBlank()) {
                    Text("لازم تعمل يوزرنيم الأول (من حسابي) عشان تقدر تبعت طلبات صداقة.", fontSize = 13.sp, color = MaterialTheme.colorScheme.error)
                }
                OutlinedTextField(value, { value = it.trim() }, prefix = { Text("@") }, singleLine = true, label = { Text("اليوزرنيم بالظبط") })
                Button(enabled = value.isNotBlank() && !busy, onClick = {
                    busy = true; msg = ""; found = null
                    scope.launch {
                        try { found = io { Social.lookup(value) } } catch (e: Exception) { msg = friendlyError(e) }
                        busy = false
                        if (found == null && msg.isEmpty()) msg = "مفيش حد باليوزرنيم ده"
                    }
                }) { Text("بحث") }
                found?.let { r ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(r["displayName"] as? String ?: "مستخدم", fontSize = 15.sp)
                            Text("@" + value.trim().removePrefix("@").lowercase(), fontSize = 11.sp, color = Color.Gray)
                        }
                        Button(enabled = !busy && myUsername.isNotBlank(), onClick = {
                            val toUid = r["uid"] as? String ?: return@Button
                            busy = true
                            scope.launch {
                                val err = io { Social.sendRequest(me, myName, myUsername, myPhoto, toUid) }
                                busy = false
                                if (err == null) { onDone("اتبعت الطلب"); onClose() } else msg = err
                            }
                        }) { Text("إضافة") }
                    }
                }
                if (msg.isNotEmpty()) Text(msg, fontSize = 13.sp, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("قفل") } }
    )
}

/** اختيار مكان الحفظ باسم محايد (من غير اسم السيرفر) */
fun chooseSave(suggested: String): File? {
    return try {
        val fc = JFileChooser()
        fc.dialogTitle = "حفظ الملف"
        fc.selectedFile = File(suggested)
        if (fc.showSaveDialog(null) == JFileChooser.APPROVE_OPTION) fc.selectedFile else null
    } catch (e: Exception) { null }
}

/** اختيار صورة من الجهاز */
fun chooseImage(): File? {
    return try {
        val fc = JFileChooser()
        fc.dialogTitle = "اختار صورة"
        fc.fileFilter = javax.swing.filechooser.FileNameExtensionFilter("صور", "jpg", "jpeg", "png", "webp", "gif")
        if (fc.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) fc.selectedFile else null
    } catch (e: Exception) { null }
}
