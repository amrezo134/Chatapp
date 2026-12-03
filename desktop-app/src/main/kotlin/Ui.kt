import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date

private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

@Composable
fun App() {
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
        else -> MainScreen(onLogout = { Auth.signOut(); Session.clear(); Store.wipeCache(); screen = "login" })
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
fun MainScreen(onLogout: () -> Unit) {
    val scope = rememberCoroutineScope()
    val me = Auth.uid
    var myName by remember { mutableStateOf("") }
    var convs by remember { mutableStateOf<List<Conv>>(emptyList()) }
    var loadingConvs by remember { mutableStateOf(true) }
    var sel by remember { mutableStateOf<Conv?>(null) }
    var msgs by remember { mutableStateOf<List<Msg>>(emptyList()) }
    var search by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var encOn by remember { mutableStateOf(E2ee.enabled()) }
    var showEnc by remember { mutableStateOf(false) }
    var update by remember { mutableStateOf<Pair<String, String>?>(null) }
    var input by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }

    fun loadConvs() {
        scope.launch {
            loadingConvs = true
            try { convs = io { Repo.conversations(me) }; status = "" } catch (e: Exception) { status = friendlyError(e) }
            loadingConvs = false
        }
    }
    LaunchedEffect(Unit) {
        myName = io { Repo.myName(me) }
        loadConvs()
        update = io { Updater.check() }
    }
    // تحديث تلقائي لقايمة المحادثات كل دقيقة
    LaunchedEffect(Unit) { while (true) { delay(60_000); try { convs = io { Repo.conversations(me) } } catch (e: Exception) { /* بنسيبها */ } } }

    // الرسايل: الكاش على طول، وبعدين polling كل ٣ ثواني للشات المفتوح
    LaunchedEffect(sel, encOn) {
        val c = sel ?: return@LaunchedEffect
        msgs = io { Repo.cached(c, me) }
        while (true) {
            try { msgs = io { Repo.refresh(c, me) }; status = "" } catch (e: Exception) { status = friendlyError(e) }
            delay(3000)
        }
    }

    fun send() {
        val c = sel ?: return
        val t = input.trim()
        if (t.isEmpty() || sending) return
        sending = true; input = ""
        scope.launch {
            try { io { Repo.sendText(c, me, myName, t) }; msgs = io { Repo.refresh(c, me) } }
            catch (e: Exception) { input = t; status = friendlyError(e) }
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
            Column(Modifier.width(320.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f))) {
                Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(myName.ifEmpty { "Chatapp" }, Modifier.weight(1f), fontSize = 18.sp)
                    TextButton(onClick = { showEnc = true }) { Text(if (encOn) "🔒" else "🔓") }
                    TextButton(onClick = { loadConvs() }) { Text("↻") }
                    TextButton(onClick = onLogout) { Text("خروج") }
                }
                OutlinedTextField(search, { search = it }, placeholder = { Text("🔎 دوّر على محادثة") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp))
                if (loadingConvs && convs.isEmpty()) Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                LazyColumn(Modifier.fillMaxSize()) {
                    items(convs.filter { search.isBlank() || it.name.contains(search.trim(), ignoreCase = true) }) { c ->
                        val active = sel?.key == c.key
                        Row(
                            Modifier.fillMaxWidth().background(if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                .clickable { sel = c }.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(38.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(19.dp)), contentAlignment = Alignment.Center) {
                                Text(c.name.replace(Regex("^\\S+\\s"), "").take(1).ifEmpty { "?" }, color = MaterialTheme.colorScheme.onPrimary)
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(c.name, maxLines = 1)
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
                        Text(c.name + (if (c.type == "private" && encOn) " 🔒" else ""), fontSize = 18.sp)
                    }
                    HorizontalDivider()
                    val listState = rememberLazyListState()
                    LaunchedEffect(msgs.size, c.key) { if (msgs.isNotEmpty()) listState.scrollToItem(msgs.lastIndex) }
                    LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp), state = listState, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(msgs, key = { it.id }) { m -> Bubble(m, m.senderId == me, c.type != "private") }
                    }
                    if (status.isNotEmpty()) Text(status, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 12.dp))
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
    }

    if (showEnc) EncDialog(me, encOn, onClose = { showEnc = false }, onChanged = { encOn = E2ee.enabled() })
}

@Composable
fun Bubble(m: Msg, mine: Boolean, group: Boolean) {
    val time = remember(m.timestamp) { SimpleDateFormat("HH:mm").format(Date(m.timestamp)) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.Start else Arrangement.End) {
        Column(
            Modifier.widthIn(max = 520.dp).background(if (mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)).padding(10.dp)
        ) {
            val fg = if (mine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
            if (group && !mine && m.senderName.isNotEmpty()) Text(m.senderName, fontSize = 12.sp, color = fg.copy(alpha = 0.8f))
            if (m.replyText.isNotEmpty()) Text("↩ " + (if (m.replyText == "🔒") "رسالة" else m.replyText), fontSize = 12.sp, color = fg.copy(alpha = 0.7f))
            Text(Repo.display(m), color = fg)
            Text((if (m.edited) "(معدلة) " else "") + time, fontSize = 11.sp, color = fg.copy(alpha = 0.7f))
        }
    }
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
