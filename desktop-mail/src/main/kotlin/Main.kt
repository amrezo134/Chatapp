import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date

private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

fun main() = application {
    Window(onCloseRequest = ::exitApplication, title = "Creatix Mail", state = rememberWindowState(width = 900.dp, height = 700.dp)) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { App() } }
        }
    }
}

@Composable
fun App() {
    val scope = rememberCoroutineScope()
    var screen by remember { mutableStateOf("loading") } // loading, login, gate, inbox
    var loginErr by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var gateMode by remember { mutableStateOf("wait") } // wait, secret, new, stuck
    var gateText by remember { mutableStateOf("") }
    var gateErr by remember { mutableStateOf("") }
    var gateCheck by remember { mutableStateOf("") }
    var gatePhrase by remember { mutableStateOf("") }

    fun startGate() {
        screen = "gate"; gateMode = "wait"; gateErr = ""; gateText = "بنفتح الصندوق..."; gateCheck = ""
        scope.launch {
            try {
                when (val g = io { MailSvc.gate(Auth.uid) }) {
                    is GateState.Ready -> screen = "inbox"
                    is GateState.NewPhrase -> { gatePhrase = g.phrase; gateMode = "new"; gateText = "اتعمل لك مفتاح جديد. اكتب الكلمات دي في مكان آمن، هي الطريقة الوحيدة لفتح الصندوق لو فقدت أجهزتك. مش هتظهر تاني." }
                    is GateState.NeedSecret -> { gateMode = "secret"; gateText = "اكتب كلمات الاسترجاع (12 كلمة) أو الـ PIN القديم." }
                    is GateState.Stuck -> { gateMode = "stuck"; gateText = g.msg }
                    is GateState.Wait -> { gateMode = "wait"; gateCheck = g.check; gateText = "وافق على الجهاز ده من Creatix Mail على جهاز موثوق. رقم التأكيد:" }
                }
            } catch (e: Exception) { gateMode = "stuck"; gateText = friendlyError(e) }
        }
    }

    LaunchedEffect(Unit) {
        val ok = io { Session.restore() }
        if (ok) startGate() else screen = "login"
    }
    // استنى موافقة الجهاز الموثوق
    LaunchedEffect(screen, gateMode, gateCheck) {
        if (screen == "gate" && gateMode == "wait" && gateCheck.isNotEmpty()) {
            while (true) {
                delay(3000)
                val ok = try { io { MailSvc.pollGrant(Auth.uid) } } catch (e: Exception) { false }
                if (ok) { screen = "inbox"; break }
            }
        }
    }

    fun logout() { Auth.signOut(); Session.clear(); MailSvc.forget(); screen = "login" }

    when (screen) {
        "loading" -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        "login" -> LoginScreen(loginErr, busy) { emailIn, pass ->
            if (emailIn.isBlank() || pass.isEmpty()) { loginErr = "اكتب الإيميل والباسورد"; return@LoginScreen }
            busy = true; loginErr = ""
            scope.launch {
                try {
                    val em = emailIn.trim().let { if (it.contains("@")) it else "$it@chat.com" }
                    io { Auth.signIn(em, pass); Session.save() }; startGate()
                } catch (e: Exception) { loginErr = friendlyError(e) }
                busy = false
            }
        }
        "gate" -> GateScreen(gateMode, gateText, gateErr, gateCheck, gatePhrase,
            onSecret = { s ->
                scope.launch {
                    var np = ""
                    val err = io { MailSvc.openWithSecret(Auth.uid, s) { np = it } }
                    if (err != null) gateErr = err
                    else if (np.isNotEmpty()) { gatePhrase = np; gateMode = "new"; gateText = "الـ PIN القديم اتستبدل بكلمات استرجاع جديدة. اكتبها في مكان آمن."; gateErr = "" }
                    else screen = "inbox"
                }
            },
            onUseWords = { gateMode = "secret"; gateText = "اكتب كلمات الاسترجاع (12 كلمة) أو الـ PIN القديم."; gateErr = "" },
            onDone = { screen = "inbox" }, onRetry = { startGate() }, onLogout = { logout() })
        else -> InboxScreen(onLogout = { logout() })
    }
}

@Composable
fun LoginScreen(err: String, busy: Boolean, onLogin: (String, String) -> Unit) {
    var email by remember { mutableStateOf(Session.savedEmail()) }
    var pass by remember { mutableStateOf("") }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.width(360.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Creatix Mail", fontSize = 30.sp)
            Text("سجّل دخول بنفس إيميل وباسورد Chatapp", color = Color.Gray)
            OutlinedTextField(email, { email = it }, label = { Text("الإيميل") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(pass, { pass = it }, label = { Text("الباسورد") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { if (it.key == Key.Enter && it.type == KeyEventType.KeyDown) { onLogin(email, pass); true } else false })
            if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error)
            Button(onClick = { onLogin(email, pass) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(if (busy) "..." else "تسجيل الدخول") }
        }
    }
}

@Composable
fun GateScreen(mode: String, text: String, err: String, check: String, phrase: String,
               onSecret: (String) -> Unit, onUseWords: () -> Unit, onDone: () -> Unit, onRetry: () -> Unit, onLogout: () -> Unit) {
    var secret by remember { mutableStateOf("") }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.width(460.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("فتح الصندوق", fontSize = 24.sp)
            Text(text, color = Color.Gray)
            when (mode) {
                "wait" -> if (check.isNotEmpty()) {
                    Text(check, fontSize = 40.sp)
                    TextButton(onClick = onUseWords) { Text("عندي الـ 12 كلمة") }
                }
                "secret" -> {
                    OutlinedTextField(secret, { secret = it }, label = { Text("الكلمات أو الـ PIN") }, modifier = Modifier.fillMaxWidth())
                    Button(onClick = { onSecret(secret) }, modifier = Modifier.fillMaxWidth()) { Text("فتح") }
                }
                "new" -> {
                    Text(phrase, fontSize = 20.sp)
                    Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text("كتبتها، كمّل") }
                }
                "stuck" -> Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) { Text("حاول تاني") }
            }
            if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = onLogout) { Text("تسجيل خروج") }
        }
    }
}

@Composable
fun InboxScreen(onLogout: () -> Unit) {
    val scope = rememberCoroutineScope()
    val clip = LocalClipboardManager.current
    val me = Auth.uid
    var items by remember { mutableStateOf<List<MailItem>>(emptyList()) }
    var status by remember { mutableStateOf("") }
    var showDev by remember { mutableStateOf(false) }
    var doc by remember { mutableStateOf<DevDoc?>(null) }
    var update by remember { mutableStateOf<Pair<String, String>?>(null) }
    var recOut by remember { mutableStateOf("") }
    var tick by remember { mutableStateOf(0) }

    LaunchedEffect(Unit) { update = io { Updater.check() } }
    LaunchedEffect(tick) {
        while (true) {
            try { items = io { MailSvc.inbox(me) }; if (showDev) doc = io { MailSvc.readDoc(me) }; status = "" } catch (e: Exception) { status = friendlyError(e) }
            delay(5000)
        }
    }
    LaunchedEffect(showDev) { if (showDev) try { doc = io { MailSvc.readDoc(me) } } catch (e: Exception) { status = friendlyError(e) } }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Creatix Mail", fontSize = 22.sp)
            Text(Auth.email, color = Color.Gray, modifier = Modifier.weight(1f))
            TextButton(onClick = { showDev = !showDev }) { Text("الأجهزة" + (doc?.reqs?.filter { it.id != MailSvc.devId() }?.size?.let { if (it > 0) " ($it)" else "" } ?: "")) }
            TextButton(onClick = onLogout) { Text("خروج") }
        }
        update?.let { Text("فيه نسخة جديدة (${it.first}): ${it.second}", color = MaterialTheme.colorScheme.primary) }
        if (status.isNotEmpty()) Text(status, color = MaterialTheme.colorScheme.error)
        if (showDev) {
            val d = doc
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("الأجهزة الموثوقة", fontSize = 16.sp)
                    d?.reqs?.filter { it.id != MailSvc.devId() }?.forEach { r ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("طلب من ${r.name.ifBlank { "جهاز" }}، رقم التأكيد ${MailSvc.checkCode(r.pub)}", modifier = Modifier.weight(1f))
                            TextButton(onClick = { scope.launch { try { io { MailSvc.approve(me, r) }; doc = io { MailSvc.readDoc(me) } } catch (e: Exception) { status = friendlyError(e) } } }) { Text("موافقة") }
                            TextButton(onClick = { scope.launch { try { io { MailSvc.reject(me, r.id) }; doc = io { MailSvc.readDoc(me) } } catch (e: Exception) { status = friendlyError(e) } } }) { Text("رفض") }
                        }
                    }
                    d?.devs?.forEach { v ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(v.name.ifBlank { "جهاز" } + (if (v.id == MailSvc.devId()) " (ده)" else ""), modifier = Modifier.weight(1f))
                            if (v.id != MailSvc.devId()) TextButton(onClick = { scope.launch { try { io { MailSvc.removeDevice(me, v.id) }; doc = io { MailSvc.readDoc(me) } } catch (e: Exception) { status = friendlyError(e) } } }) { Text("إزالة") }
                        }
                    }
                    TextButton(onClick = { scope.launch { try { val ph = io { MailSvc.newPhrase().also { MailSvc.setRecovery(me, it) } }; recOut = ph } catch (e: Exception) { status = friendlyError(e) } } }) { Text("كلمات استرجاع جديدة (القديمة هتبطل)") }
                    if (recOut.isNotEmpty()) Text(recOut + "\nاكتبها دلوقتي، مش هتظهر تاني.", fontSize = 16.sp)
                }
            }
        }
        if (items.isEmpty()) Text("مفيش أكواد لسه", color = Color.Gray)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(items, key = { it.id }) { m ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(m.code, fontSize = 28.sp)
                            Text((m.purpose.ifBlank { "كود تحقق" }) + (if (m.from.isNotBlank()) " · ${m.from}" else "") + " · " +
                                (if (m.at > 0) SimpleDateFormat("dd/MM HH:mm").format(Date(m.at)) else ""), color = Color.Gray, fontSize = 12.sp)
                        }
                        TextButton(onClick = { clip.setText(AnnotatedString(m.code)) }) { Text("نسخ") }
                        TextButton(onClick = { scope.launch { try { io { MailSvc.deleteItem(me, m.id) }; items = items.filter { it.id != m.id } } catch (e: Exception) { status = friendlyError(e) } } }) { Text("حذف") }
                    }
                }
            }
        }
    }
}
