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
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/** قفل التطبيق: كود (PIN) وبصمة اختيارية. الكود متخزن كـ hash بس على التليفون. */
object AppLock {
    private const val PREF = "app_lock"
    var locked by mutableStateOf(false)
    private var stoppedAt = 0L

    private fun sp(c: Context) = c.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
    /**
     * قفل لقطات الشاشة بشكل مؤقت (معاينة صورة البروفايل مثلًا).
     * عند الإغلاق بنرجّع إعداد المستخدم زي ما هو، مش بنلغيه.
     */
    fun setPreviewSecure(c: Context, on: Boolean) {
        val w = (c as? android.app.Activity)?.window ?: return
        if (on) w.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        else applySecure(c)
    }

    /**
     * مفيش خيار عام لمنع لقطات الشاشة خلاص. الدالة دي بترجّع الشاشة لحالتها العادية
     * (بعد ما شاشة كانت قافلة اللقطات بنفسها تخرج).
     */
    fun applySecure(c: Context) {
        var x: Context? = c
        while (x is android.content.ContextWrapper && x !is android.app.Activity) x = x.baseContext
        val w = (x as? android.app.Activity)?.window ?: return
        w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
    }

    /** بنمسح الإعداد القديم لو كان متخزن على تليفون المستخدم من نسخة قديمة. */
    fun clearLegacySecure(c: Context) { sp(c).edit().remove("secure").apply() }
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
            s < 60 -> I18n.s(R.string.seconds, s)
            s < 3600 -> I18n.s(R.string.minutes, (s + 59) / 60)
            else -> I18n.s(R.string.hours, (s + 3599) / 3600)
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
            .setTitle(I18n.s(R.string.open_chatapp)).setNegativeButtonText(I18n.s(R.string.use_code))
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK).build()
        prompt.authenticate(info)
    }
    val bio = AppLock.useBio(ctx) && AppLock.bioAvailable(ctx)
    LaunchedEffect(Unit) { if (bio) showBio() }
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(painter = androidx.compose.ui.res.painterResource(com.creatix.chatapp.R.drawable.ic_app_lock), contentDescription = null, modifier = Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(12.dp))
            Text(I18n.s(R.string.app_locked), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = pin, onValueChange = { pin = it.filter(Char::isDigit).take(8); wrong = false },
                label = { Text(I18n.s(R.string.code)) }, singleLine = true, isError = wrong || waitMs > 0,
                enabled = waitMs == 0L,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
            )
            if (waitMs > 0) {
                Text(I18n.s(R.string.wait_before_trying_again, AppLock.waitText(waitMs)), color = MaterialTheme.colorScheme.error)
            } else if (wrong) {
                Text(I18n.s(R.string.wrong_code), color = MaterialTheme.colorScheme.error)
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
            ) { Text(I18n.s(R.string.open)) }
            if (bio) TextButton(onClick = { showBio() }) { Text(I18n.s(R.string.use_fingerprint)) }
            TextButton(onClick = { recoveryOpen = true }) { Text(I18n.s(R.string.forgot_code)) }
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
        title = { Text(I18n.s(R.string.chat_locked)) },
        text = {
            Column {
                OutlinedTextField(
                    value = pin, onValueChange = { pin = it.filter(Char::isDigit).take(8); wrong = false },
                    label = { Text(I18n.s(R.string.code)) }, singleLine = true, isError = wrong || waitMs > 0,
                    enabled = waitMs == 0L,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
                )
                if (waitMs > 0) {
                    Text(I18n.s(R.string.wait_before_trying_again, AppLock.waitText(waitMs)), color = MaterialTheme.colorScheme.error)
                } else if (wrong) {
                    Text(I18n.s(R.string.wrong_code), color = MaterialTheme.colorScheme.error)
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
            ) { Text(I18n.s(R.string.open)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(I18n.s(R.string.cancel)) } }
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
            Text(I18n.s(R.string.app_lock), style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(I18n.s(R.string.lock_app_code), modifier = Modifier.weight(1f))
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
                Text(I18n.s(R.string.unlock_fingerprint), modifier = Modifier.weight(1f))
                Switch(colors = chatSwitchColors(), checked = bio, onCheckedChange = { bio = it; AppLock.setBio(ctx, it) })
            }
            if (enabled) {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(I18n.s(R.string.recovery), modifier = Modifier.weight(1f))
                    Text(
                        if (savedConfirmed) I18n.s(R.string.rasl_mail_words) else I18n.s(R.string.not_confirmed),
                        fontSize = 12.sp,
                        color = if (savedConfirmed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(I18n.s(R.string.wipe_messages_friends_after_wrong_attempts), style = MaterialTheme.typography.titleSmall)
                Text(
                    if (wipeAfter == 0) I18n.s(R.string.off_now_if_turn_messages_friends_wiped)
                    else I18n.s(R.string.after_wrong_attempts_in_row_messages, wipeAfter),
                    fontSize = 12.sp,
                    color = if (wipeAfter == 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                )
                if (!savedConfirmed) Text(
                    I18n.s(R.string.confirm_recovery_words_before_turning_wipe),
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
                            label = { Text(if (n == 0) I18n.s(R.string.off) else "$n") }
                        )
                    }
                }
                Text(
                    I18n.s(R.string.locks_when_app_stays_in_background_more),
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
    if (setting) AlertDialog(
        onDismissRequest = { setting = false },
        title = { Text(I18n.s(R.string.choose_code_4_digits_more)) },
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
            }) { Text(I18n.s(R.string.next)) }
        },
        dismissButton = { TextButton(onClick = { setting = false }) { Text(I18n.s(R.string.cancel)) } }
    )
    // التحقق من كلمات الاسترجاع: هي نفس كلمات بريد رَسْل، مش كلمات جديدة
    if (phraseOpen) AlertDialog(
        onDismissRequest = { phraseOpen = false },
        title = { Text(I18n.s(R.string.recovery_words)) },
        text = {
            Column {
                Text(
                    I18n.s(R.string.type_12_recovery_words_rasl_mail_we_check),
                    fontSize = 13.sp
                )
                if (!mailPhraseAvailable) Text(
                    I18n.s(R.string.account_has_no_recovery_words_yet_create),
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.error
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = phraseInput, onValueChange = { phraseInput = it; phraseErr = null },
                    label = { Text(I18n.s(R.string.words_12)) }, singleLine = true, isError = phraseErr != null,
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
                            phraseErr = I18n.s(R.string.wrong_words)
                            phraseInput = ""
                        }
                    }
                }
            ) { Text(if (phraseBusy) I18n.s(R.string.checking) else I18n.s(R.string.verify)) }
        },
        dismissButton = { TextButton(onClick = { phraseOpen = false; pendingPin = "" }) { Text(I18n.s(R.string.cancel)) } }
    )
    if (confirmWipe > 0) AlertDialog(
        onDismissRequest = { confirmWipe = 0 },
        title = { Text(I18n.s(R.string.wipe_messages_friends_after_wrong_attempts_2, confirmWipe)) },
        text = { Text(I18n.s(R.string.if_code_entered_wrong_times_in_row, confirmWipe)) },
        confirmButton = {
            TextButton(onClick = { AppLock.setWipeAfter(ctx, confirmWipe); wipeAfter = confirmWipe; confirmWipe = 0 }) { Text(I18n.s(R.string.turn)) }
        },
        dismissButton = { TextButton(onClick = { confirmWipe = 0 }) { Text(I18n.s(R.string.cancel)) } }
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
        title = { Text(I18n.s(R.string.forgot_code)) },
        text = {
            Column {
                Text(
                    I18n.s(R.string.type_12_recovery_words_rasl_mail_if_wipe),
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = phrase, onValueChange = { phrase = it; err = null },
                    label = { Text(I18n.s(R.string.words_12)) }, singleLine = true,
                    enabled = !busy && waitMs == 0L, isError = err != null
                )
                if (waitMs > 0) Text(
                    I18n.s(R.string.wait_before_trying_again, AppLock.waitText(waitMs)),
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
                                err = I18n.s(R.string.wrong_words)
                                waitMs = AppLock.registerFailure(ctx)
                            } else {
                                AppLock.resetFails(ctx)
                                if (AppLock.wipeAfter(ctx) > 0) SecurityWipe.performWipe(ctx)
                                AppLock.clearCredential(ctx)
                                AppLock.locked = false
                                onRecovered()
                            }
                        } catch (e: Exception) {
                            err = com.creatix.chatapp.util.friendlyError(e, I18n.s(R.string.something_went_wrong_try_again_2))
                        }
                        busy = false
                    }
                }
            ) { Text(if (busy) I18n.s(R.string.checking_2) else I18n.s(R.string.unlock)) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text(I18n.s(R.string.cancel)) } }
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
            Text(I18n.s(R.string.account_password), style = MaterialTheme.typography.titleMedium)
            Text(
                I18n.s(R.string.if_forgot_account_password_while_still),
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { phrase = ""; pw = ""; pw2 = ""; err = null; open = true }) { Text(I18n.s(R.string.change_password)) }
        }
    }
    if (open) AlertDialog(
        onDismissRequest = { if (!busy) open = false },
        title = { Text(I18n.s(R.string.new_password)) },
        text = {
            Column {
                Text(I18n.s(R.string.type_12_recovery_words_new_password), fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = phrase, onValueChange = { phrase = it; err = null }, label = { Text(I18n.s(R.string.words_12)) }, singleLine = true, enabled = !busy)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = pw, onValueChange = { pw = it; err = null }, label = { Text(I18n.s(R.string.new_password_2)) }, singleLine = true, enabled = !busy, visualTransformation = PasswordVisualTransformation())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = pw2, onValueChange = { pw2 = it; err = null }, label = { Text(I18n.s(R.string.confirm_password)) }, singleLine = true, enabled = !busy, visualTransformation = PasswordVisualTransformation())
                err?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && phrase.isNotBlank() && pw.length >= 6,
                onClick = {
                    if (pw != pw2) { err = I18n.s(R.string.passwords_dont_match); return@TextButton }
                    busy = true; err = null
                    scope.launch {
                        try {
                            if (!MailPhrase.verify(uid, phrase)) err = I18n.s(R.string.wrong_words_password_unchanged)
                            else {
                                val user = FirebaseAuth.getInstance().currentUser
                                if (user == null) err = I18n.s(R.string.not_signed_in)
                                else { user.updatePassword(pw).await(); open = false }
                            }
                        } catch (e: Exception) {
                            err = com.creatix.chatapp.util.friendlyError(e, I18n.s(R.string.couldnt_change_password))
                        }
                        busy = false
                    }
                }
            ) { Text(if (busy) I18n.s(R.string.checking_2) else I18n.s(R.string.change)) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = { open = false }) { Text(I18n.s(R.string.cancel)) } }
    )
}
