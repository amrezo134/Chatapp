package com.creatix.chatapp.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.security.MessageDigest
import com.creatix.chatapp.ui.theme.chatSwitchColors

/** قفل التطبيق: كود (PIN) وبصمة اختيارية. الكود متخزن كـ hash بس على التليفون. */
object AppLock {
    private const val PREF = "app_lock"
    var locked by mutableStateOf(false)
    private var stoppedAt = 0L

    private fun sp(c: Context) = c.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
    fun secure(c: Context) = sp(c).getBoolean("secure", false)
    fun setSecure(c: Context, v: Boolean) { sp(c).edit().putBoolean("secure", v).apply(); applySecure(c) }
    /**
     * قفل لقطات الشاشة بشكل مؤقت (معاينة صورة البروفايل مثلًا).
     * عند الإغلاق بنرجّع إعداد المستخدم زي ما هو، مش بنلغيه.
     */
    fun setPreviewSecure(c: Context, on: Boolean) {
        val w = (c as? android.app.Activity)?.window ?: return
        if (on) w.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        else applySecure(c)
    }

    fun applySecure(c: Context) {
        var x: Context? = c
        while (x is android.content.ContextWrapper && x !is android.app.Activity) x = x.baseContext
        val w = (x as? android.app.Activity)?.window ?: return
        if (secure(c)) w.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        else w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
    }
    fun isEnabled(c: Context) = sp(c).getString("hash", null) != null
    fun useBio(c: Context) = sp(c).getBoolean("bio", false)
    fun setBio(c: Context, v: Boolean) { sp(c).edit().putBoolean("bio", v).apply() }

    private fun hash(pin: String, salt: String): String =
        MessageDigest.getInstance("SHA-256").digest((salt + pin).toByteArray()).joinToString("") { "%02x".format(it) }

    fun setPin(c: Context, pin: String) {
        val salt = java.util.UUID.randomUUID().toString()
        // كود جديد = بداية نضيفة: نمسح عدّاد المحاولات الغلط
        sp(c).edit().putString("salt", salt).putString("hash", hash(pin, salt))
            .remove("fails").remove("lastFail").commit()
    }
    fun check(c: Context, pin: String): Boolean {
        val s = sp(c)
        return s.getString("hash", null) == hash(pin, s.getString("salt", "") ?: "")
    }
    fun disable(c: Context) {
        sp(c).edit().remove("hash").remove("salt").remove("bio")
            .remove("fails").remove("lastFail").remove("wipeAfter").commit()
        SecurityWipe.clearRequest(c)
        locked = false
    }

    /** بعد المسح: كود القفل يتمسح عشان المستخدم يحط كود جديد، والحساب بيفضل مسجّل دخول */
    fun clearCredential(c: Context) {
        sp(c).edit().remove("hash").remove("salt").remove("bio")
            .remove("fails").remove("lastFail").commit()
        LockRecovery.clear(c)
        SecurityWipe.clearRequest(c)
        locked = false
    }

    fun onColdStart(c: Context) { locked = isEnabled(c) }
    fun onStopped() { stoppedAt = System.currentTimeMillis() }
    /** بيقفل لو التطبيق كان في الخلفية أكتر من 20 ثانية (عشان الكاميرا والمعرض ما يقفلوش التطبيق) */
    fun onStarted(c: Context) {
        if (isEnabled(c) && stoppedAt > 0 && System.currentTimeMillis() - stoppedAt > 20_000) locked = true
    }

    fun bioAvailable(c: Context) =
        BiometricManager.from(c).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS

    // ------------------------------------------------------------------
    // المحاولات الغلط: عدّاد محفوظ على الجهاز + تأخير تصاعدي
    // العدّاد في SharedPreferences وبنتكتبه بـ commit عشان يفضل موجود
    // لو المستخدم قفل التطبيق من الريكارس أو قتل العملية.
    // ------------------------------------------------------------------

    /** نتيجة محاولة فتح. waitMs > 0 معناها لسه في وقت انتظار. */
    data class Check(val ok: Boolean, val waitMs: Long, val fails: Int)

    fun failCount(c: Context) = sp(c).getInt("fails", 0)
    private fun lastFailAt(c: Context) = sp(c).getLong("lastFail", 0L)

    /** التأخير بعد كل عدد محاولات غلط. أول 4 محاولات بدون تأخير، بعد كده بيطول لحد 30 دقيقة. */
    fun delayFor(fails: Int): Long = when {
        fails <= 4 -> 0L
        fails == 5 -> 30_000L
        fails == 6 -> 60_000L
        fails == 7 -> 120_000L
        fails == 8 -> 300_000L
        fails == 9 -> 600_000L
        else -> 1_800_000L
    }

    /** كام ثانية فاضلة قبل ما ينفع يحاول تاني. صفر = ينفع دلوقتي. */
    fun remainingWaitMs(c: Context): Long {
        val d = delayFor(failCount(c))
        if (d <= 0) return 0
        val left = d - (System.currentTimeMillis() - lastFailAt(c))
        return if (left > 0) left else 0
    }

    /**
     * الفحص اللي المفروض كل شاشة تستخدمه بدل check(): بيرفض المحاولة لو لسه في وقت انتظار،
     * وبيسجّل المحاولة الغلط ويحسب التأخير الجديد.
     */
    fun checkThrottled(c: Context, pin: String): Check {
        val wait = remainingWaitMs(c)
        if (wait > 0) return Check(false, wait, failCount(c))
        if (check(c, pin)) {
            resetFails(c)
            return Check(true, 0, 0)
        }
        val n = failCount(c) + 1
        sp(c).edit().putInt("fails", n).putLong("lastFail", System.currentTimeMillis()).commit()
        // نقطة واحدة بس: لو العدد وصل للحد اللي المستخدم اختاره، بنسجّل طلب المسح
        SecurityWipe.onFailedAttempt(c, n)
        return Check(false, delayFor(n), n)
    }

    fun resetFails(c: Context) { sp(c).edit().remove("fails").remove("lastFail").commit() }

    /**
     * محاولة استرجاع غلط (كلمات الاسترجاع): بتتسجل على نفس العدّاد وبتاخد نفس التأخير،
     * فمفيش طريقة تتخطى بيها الانتظار. وبترجّع التأخير الجديد.
     */
    fun registerFailure(c: Context): Long {
        val n = failCount(c) + 1
        sp(c).edit().putInt("fails", n).putLong("lastFail", System.currentTimeMillis()).commit()
        SecurityWipe.onFailedAttempt(c, n)
        return delayFor(n)
    }

    /** نص الوقت المتبقي للمستخدم */
    fun waitText(ms: Long): String {
        val s = (ms + 999) / 1000
        return when {
            s < 60 -> "$s ثانية"
            s < 3600 -> "${(s + 59) / 60} دقيقة"
            else -> "${(s + 3599) / 3600} ساعة"
        }
    }

    // ------------------------------------------------------------------
    // إعداد "امسح الحساب بعد كام محاولة غلط"
    // ------------------------------------------------------------------

    /** 0 = مقفول. غير كده = عدد المحاولات اللي بعده المسح. */
    fun wipeAfter(c: Context) = sp(c).getInt("wipeAfter", 0)
    fun setWipeAfter(c: Context, n: Int) {
        sp(c).edit().putInt("wipeAfter", n).commit()
        SecurityWipe.clearRequest(c)
    }
}

/** شاشة القفل: بتغطي التطبيق كله */
@Composable
fun AppLockOverlay(activity: FragmentActivity) {
    if (!AppLock.locked) return
    val ctx = activity
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    var waitMs by remember { mutableStateOf(AppLock.remainingWaitMs(ctx)) }
    var recoveryOpen by remember { mutableStateOf(false) }
    LaunchedEffect(waitMs) {
        if (waitMs > 0) {
            delay(1000)
            waitMs = AppLock.remainingWaitMs(ctx)
        }
    }
    BackHandler(true) { }
    fun showBio() {
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(ctx),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    AppLock.resetFails(ctx)
                    AppLock.locked = false
                }
            })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("افتح Chatapp").setNegativeButtonText("استخدم الكود")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK).build()
        prompt.authenticate(info)
    }
    val bio = AppLock.useBio(ctx) && AppLock.bioAvailable(ctx)
    LaunchedEffect(Unit) { if (bio) showBio() }
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(painter = androidx.compose.ui.res.painterResource(com.creatix.chatapp.R.drawable.ic_app_lock), contentDescription = null, modifier = Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(12.dp))
            Text("التطبيق مقفول", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = pin, onValueChange = { pin = it.filter(Char::isDigit).take(8); wrong = false },
                label = { Text("الكود") }, singleLine = true, isError = wrong || waitMs > 0,
                enabled = waitMs == 0L,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
            )
            if (waitMs > 0) {
                Text("استنى ${AppLock.waitText(waitMs)} قبل ما تجرب تاني", color = MaterialTheme.colorScheme.error)
            } else if (wrong) {
                Text("الكود غلط", color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(12.dp))
            Button(
                enabled = waitMs == 0L,
                onClick = {
                    val r = AppLock.checkThrottled(ctx, pin)
                    if (r.ok) {
                        AppLock.locked = false
                    } else {
                        wrong = true
                        pin = ""
                        waitMs = r.waitMs
                    }
                }
            ) { Text("فتح") }
            if (bio) TextButton(onClick = { showBio() }) { Text("استخدم البصمة") }
            TextButton(onClick = { recoveryOpen = true }) { Text("نسيت الكود؟") }
            if (recoveryOpen) LockRecoveryDialog(
                onDismiss = { recoveryOpen = false },
                onRecovered = { recoveryOpen = false; waitMs = 0 }
            )
        }
    }
}

/**
 * نافذة قفل محادثة واحدة. نفس الكود ونفس التأخير بتاع قفل التطبيق،
 * وبتستخدمها قايمة الشات وكمان الفتح من إشعار أو لينك.
 */
@Composable
fun ChatLockDialog(onDismiss: () -> Unit, onUnlocked: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    var waitMs by remember { mutableStateOf(AppLock.remainingWaitMs(ctx)) }
    LaunchedEffect(waitMs) {
        if (waitMs > 0) {
            delay(1000)
            waitMs = AppLock.remainingWaitMs(ctx)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(" الشات مقفول") },
        text = {
            Column {
                OutlinedTextField(
                    value = pin, onValueChange = { pin = it.filter(Char::isDigit).take(8); wrong = false },
                    label = { Text("الكود") }, singleLine = true, isError = wrong || waitMs > 0,
                    enabled = waitMs == 0L,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
                )
                if (waitMs > 0) {
                    Text("استنى ${AppLock.waitText(waitMs)} قبل ما تجرب تاني", color = MaterialTheme.colorScheme.error)
                } else if (wrong) {
                    Text("الكود غلط", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = waitMs == 0L,
                onClick = {
                    val r = AppLock.checkThrottled(ctx, pin)
                    if (r.ok) onUnlocked() else { wrong = true; pin = ""; waitMs = r.waitMs }
                }
            ) { Text("فتح") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

/** كارت الإعدادات في البروفايل */
@Composable
fun AppLockCard() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val uid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
    var enabled by remember { mutableStateOf(AppLock.isEnabled(ctx)) }
    var bio by remember { mutableStateOf(AppLock.useBio(ctx)) }
    var secure by remember { mutableStateOf(AppLock.secure(ctx)) }
    var wipeAfter by remember { mutableStateOf(AppLock.wipeAfter(ctx)) }
    var confirmWipe by remember { mutableStateOf(0) }
    var setting by remember { mutableStateOf(false) }
    var pin by remember { mutableStateOf("") }
    var pendingPin by remember { mutableStateOf("") }
    var phraseOpen by remember { mutableStateOf(false) }
    var phraseInput by remember { mutableStateOf("") }
    var phraseErr by remember { mutableStateOf<String?>(null) }
    var phraseBusy by remember { mutableStateOf(false) }
    var mailPhraseAvailable by remember { mutableStateOf(true) }
    var savedConfirmed by remember { mutableStateOf(LockRecovery.confirmed(ctx)) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("قفل التطبيق", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("اقفل التطبيق بكود", modifier = Modifier.weight(1f))
                Switch(colors = chatSwitchColors(), checked = enabled, onCheckedChange = { on ->
                    if (on) {
                        pin = ""; setting = true
                    } else {
                        AppLock.disable(ctx); LockRecovery.clear(ctx)
                        enabled = false; bio = false; wipeAfter = 0; savedConfirmed = false
                    }
                })
            }
            if (enabled && AppLock.bioAvailable(ctx)) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("افتح بالبصمة", modifier = Modifier.weight(1f))
                Switch(colors = chatSwitchColors(), checked = bio, onCheckedChange = { bio = it; AppLock.setBio(ctx, it) })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("امنع لقطات الشاشة وإخفاء التطبيق في الأحدث", modifier = Modifier.weight(1f))
                Switch(colors = chatSwitchColors(), checked = secure, onCheckedChange = { secure = it; AppLock.setSecure(ctx, it) })
            }
            if (enabled) {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("الاسترجاع", modifier = Modifier.weight(1f))
                    Text(
                        if (savedConfirmed) "بكلمات بريد رَسْل" else "مش متأكد منها",
                        fontSize = 12.sp,
                        color = if (savedConfirmed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text("امسح الرسايل والأصدقاء بعد محاولات غلط", style = MaterialTheme.typography.titleSmall)
                Text(
                    if (wipeAfter == 0) "مقفول دلوقتي. لو شغّلته، الرسايل والأصدقاء بيتمسحوا بعد عدد المحاولات اللي تختاره — مش هينفع ترجع في القرار ده."
                    else "بعد $wipeAfter محاولة غلط ورا بعض، الرسايل والأصدقاء بيتمسحوا نهائيًا. الحساب بيفضل موجود. مش هينفع ترجع في القرار ده.",
                    fontSize = 12.sp,
                    color = if (wipeAfter == 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                )
                if (!savedConfirmed) Text(
                    "لازم تتأكد من كلمات الاسترجاع الأول قبل ما تشغّل المسح.",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.error
                )
                Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                    listOf(0, 5, 10, 15).forEach { n ->
                        FilterChip(
                            selected = wipeAfter == n,
                            enabled = savedConfirmed || n == 0,
                            onClick = {
                                if (n == 0) { wipeAfter = 0; AppLock.setWipeAfter(ctx, 0) }
                                else confirmWipe = n
                            },
                            label = { Text(if (n == 0) "مقفول" else "$n") }
                        )
                    }
                }
                Text(
                    "بيتقفل لو التطبيق فضل في الخلفية أكتر من 20 ثانية. الاسترجاع بكلمات الاسترجاع بتاعتك (12 كلمة)؛ من غير الكود أو الكلمات مفيش طريقة تانية تدخل بيها التطبيق.",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
    if (setting) AlertDialog(
        onDismissRequest = { setting = false },
        title = { Text("اختار كود (4 أرقام أو أكتر)") },
        text = {
            OutlinedTextField(value = pin, onValueChange = { pin = it.filter(Char::isDigit).take(8) }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
        },
        confirmButton = {
            TextButton(enabled = pin.length >= 4, onClick = {
                pendingPin = pin
                setting = false
                phraseInput = ""; phraseErr = null; phraseOpen = true
                scope.launch { mailPhraseAvailable = MailPhrase.available(uid) }
            }) { Text("التالي") }
        },
        dismissButton = { TextButton(onClick = { setting = false }) { Text("إلغاء") } }
    )
    // التحقق من كلمات الاسترجاع: هي نفس كلمات بريد رَسْل، مش كلمات جديدة
    if (phraseOpen) AlertDialog(
        onDismissRequest = { phraseOpen = false },
        title = { Text("كلمات الاسترجاع") },
        text = {
            Column {
                Text(
                    "اكتب كلمات الاسترجاع بتاعتك (12 كلمة) من بريد رَسْل. بنتأكد إنها صح قبل ما نفعّل القفل، عشان تقدر ترجع لو نسيت الكود.",
                    fontSize = 13.sp
                )
                if (!mailPhraseAvailable) Text(
                    "الحساب ده لسه ماعملش كلمات استرجاع. اعملها من بريد رَسْل الأول، وبعدين ارجع هنا.",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.error
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = phraseInput, onValueChange = { phraseInput = it; phraseErr = null },
                    label = { Text("12 كلمة") }, singleLine = true, isError = phraseErr != null,
                    enabled = !phraseBusy && mailPhraseAvailable
                )
                phraseErr?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !phraseBusy && mailPhraseAvailable && phraseInput.isNotBlank(),
                onClick = {
                    phraseBusy = true
                    scope.launch {
                        val ok = MailPhrase.verify(uid, phraseInput)
                        phraseBusy = false
                        if (ok) {
                            AppLock.setPin(ctx, pendingPin)
                            LockRecovery.set(ctx, phraseInput)
                            savedConfirmed = true
                            enabled = true
                            phraseOpen = false
                            phraseInput = ""
                            pendingPin = ""
                        } else {
                            phraseErr = "الكلمات غلط"
                            phraseInput = ""
                        }
                    }
                }
            ) { Text(if (phraseBusy) "بنتأكد..." else "تحقق") }
        },
        dismissButton = { TextButton(onClick = { phraseOpen = false; pendingPin = "" }) { Text("إلغاء") } }
    )
    if (confirmWipe > 0) AlertDialog(
        onDismissRequest = { confirmWipe = 0 },
        title = { Text("تمسح الرسايل والأصدقاء بعد $confirmWipe محاولة غلط؟") },
        text = { Text("لو الكود اتكتب غلط $confirmWipe مرة ورا بعض، الرسايل والأصدقاء بيتمسحوا نهائيًا. الحساب بيفضل موجود وتقدر تدخل بكلمات الاسترجاع. اختار ده بس لو متأكد.") },
        confirmButton = {
            TextButton(onClick = { AppLock.setWipeAfter(ctx, confirmWipe); wipeAfter = confirmWipe; confirmWipe = 0 }) { Text("شغّله") }
        },
        dismissButton = { TextButton(onClick = { confirmWipe = 0 }) { Text("إلغاء") } }
    )
}


/**
 * استرجاع قفل التطبيق بكلمات بريد رَسْل (12 كلمة).
 *
 * - الكلمات بتتحقق من users/{uid}.mailPrivEnc (فك تشفير المفتاح) — نفس كلمات بريد رَسْل.
 * - كلمة غلط = محاولة على نفس العدّاد، بنفس التأخير التصاعدي، فمفيش تخطي للانتظار.
 * - كلمة صح = العدّاد يتنضف. لو خيار المسح شغال، المسح بيتنفذ زي ما بيحصل عند الوصول للحد
 *   (رسايل + صداقة + باك اب + كاش)، وبعدها القفل بيتمسح ويدخل التطبيق.
 */
@Composable
fun LockRecoveryDialog(onDismiss: () -> Unit, onRecovered: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val uid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
    var phrase by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    var waitMs by remember { mutableStateOf(AppLock.remainingWaitMs(ctx)) }
    LaunchedEffect(waitMs) {
        if (waitMs > 0) {
            delay(1000)
            waitMs = AppLock.remainingWaitMs(ctx)
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("نسيت الكود؟") },
        text = {
            Column {
                Text(
                    "اكتب كلمات الاسترجاع بتاعتك (12 كلمة) من بريد رَسْل. لو خيار المسح شغال، الرسايل والأصدقاء بيتمسحوا زي ما بيحصل لما محاولات الكود تخلص. وبعدها القفل بيتمسح وتدخل على طول.",
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = phrase, onValueChange = { phrase = it; err = null },
                    label = { Text("12 كلمة") }, singleLine = true,
                    enabled = !busy && waitMs == 0L, isError = err != null
                )
                if (waitMs > 0) Text(
                    "استنى ${AppLock.waitText(waitMs)} قبل ما تجرب تاني",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.error
                )
                err?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && waitMs == 0L && phrase.isNotBlank(),
                onClick = {
                    busy = true; err = null
                    scope.launch {
                        try {
                            val ok = uid.isNotEmpty() && MailPhrase.verify(uid, phrase)
                            if (!ok) {
                                err = "الكلمات غلط"
                                waitMs = AppLock.registerFailure(ctx)
                            } else {
                                AppLock.resetFails(ctx)
                                if (AppLock.wipeAfter(ctx) > 0) SecurityWipe.performWipe(ctx)
                                AppLock.clearCredential(ctx)
                                AppLock.locked = false
                                onRecovered()
                            }
                        } catch (e: Exception) {
                            err = e.message ?: "حصل خطأ، جرب تاني"
                        }
                        busy = false
                    }
                }
            ) { Text(if (busy) "بنتحقق..." else "افتح") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("إلغاء") } }
    )
}

/**
 * تغيير باسورد الحساب وإنت داخل التطبيق: كلمات الاسترجاع بتتأكد الأول، وبعدها الباسورد بيتغير
 * من غير ما تخرج من الجلسة (Firebase بيسمح بكده للجلسة الحالية).
 */
@Composable
fun AccountPasswordCard() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val uid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
    var open by remember { mutableStateOf(false) }
    var phrase by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("باسورد الحساب", style = MaterialTheme.typography.titleMedium)
            Text(
                "لو نسيت باسورد حسابك وإنت لسه داخل على التطبيق، تقدر تحط واحد جديد بكلمات بريد رَسْل.",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { phrase = ""; pw = ""; pw2 = ""; err = null; open = true }) { Text("تغيير الباسورد") }
        }
    }
    if (open) AlertDialog(
        onDismissRequest = { if (!busy) open = false },
        title = { Text("باسورد جديد") },
        text = {
            Column {
                Text("اكتب كلمات الاسترجاع (12 كلمة) والباسورد الجديد.", fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = phrase, onValueChange = { phrase = it; err = null }, label = { Text("12 كلمة") }, singleLine = true, enabled = !busy)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = pw, onValueChange = { pw = it; err = null }, label = { Text("الباسورد الجديد") }, singleLine = true, enabled = !busy, visualTransformation = PasswordVisualTransformation())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = pw2, onValueChange = { pw2 = it; err = null }, label = { Text("أكد الباسورد") }, singleLine = true, enabled = !busy, visualTransformation = PasswordVisualTransformation())
                err?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && phrase.isNotBlank() && pw.length >= 6,
                onClick = {
                    if (pw != pw2) { err = "الباسوردين مش متطابقين"; return@TextButton }
                    busy = true; err = null
                    scope.launch {
                        try {
                            if (!MailPhrase.verify(uid, phrase)) err = "الكلمات غلط — الباسورد زي ما هو"
                            else {
                                val user = FirebaseAuth.getInstance().currentUser
                                if (user == null) err = "مش مسجل دخول"
                                else { user.updatePassword(pw).await(); open = false }
                            }
                        } catch (e: Exception) {
                            err = e.message ?: "مقدرناش نغير الباسورد"
                        }
                        busy = false
                    }
                }
            ) { Text(if (busy) "بنتحقق..." else "غيّر") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = { open = false }) { Text("إلغاء") } }
    )
}
