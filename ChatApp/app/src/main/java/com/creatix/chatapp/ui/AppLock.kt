package com.creatix.chatapp.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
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
        sp(c).edit().putString("salt", salt).putString("hash", hash(pin, salt)).apply()
    }
    fun check(c: Context, pin: String): Boolean {
        val s = sp(c)
        return s.getString("hash", null) == hash(pin, s.getString("salt", "") ?: "")
    }
    fun disable(c: Context) { sp(c).edit().remove("hash").remove("salt").remove("bio").apply(); locked = false }

    fun onColdStart(c: Context) { locked = isEnabled(c) }
    fun onStopped() { stoppedAt = System.currentTimeMillis() }
    /** بيقفل لو التطبيق كان في الخلفية أكتر من 20 ثانية (عشان الكاميرا والمعرض ما يقفلوش التطبيق) */
    fun onStarted(c: Context) {
        if (isEnabled(c) && stoppedAt > 0 && System.currentTimeMillis() - stoppedAt > 20_000) locked = true
    }

    fun bioAvailable(c: Context) =
        BiometricManager.from(c).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS
}

@Composable
fun AppLockOverlay(activity: FragmentActivity) {
    if (!AppLock.locked) return
    val ctx = activity
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    BackHandler(true) { }
    fun showBio() {
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(ctx),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { AppLock.locked = false }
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
                label = { Text("الكود") }, singleLine = true, isError = wrong,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
            )
            if (wrong) Text("الكود غلط", color = MaterialTheme.colorScheme.error)
            Spacer(Modifier.height(12.dp))
            Button(onClick = { if (AppLock.check(ctx, pin)) { AppLock.locked = false } else { wrong = true; pin = "" } }) { Text("فتح") }
            if (bio) TextButton(onClick = { showBio() }) { Text("استخدم البصمة") }
        }
    }
}

/** كارت الإعدادات في البروفايل */
@Composable
fun AppLockCard() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var enabled by remember { mutableStateOf(AppLock.isEnabled(ctx)) }
    var bio by remember { mutableStateOf(AppLock.useBio(ctx)) }
    var setting by remember { mutableStateOf(false) }
    var pin by remember { mutableStateOf("") }
    var secure by remember { mutableStateOf(AppLock.secure(ctx)) }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("قفل التطبيق", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("اقفل التطبيق بكود", modifier = Modifier.weight(1f))
                Switch(colors = chatSwitchColors(), checked = enabled, onCheckedChange = { on ->
                    if (on) { pin = ""; setting = true } else { AppLock.disable(ctx); enabled = false; bio = false }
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
            if (enabled) Text("بيتقفل لو التطبيق فضل في الخلفية أكتر من 20 ثانية. لو نسيت الكود لازم تمسح بيانات التطبيق، وده بيمسح الرسايل المحفوظة، فاحفظه.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (setting) AlertDialog(
        onDismissRequest = { setting = false },
        title = { Text("اختار كود (4 أرقام أو أكتر)") },
        text = {
            OutlinedTextField(value = pin, onValueChange = { pin = it.filter(Char::isDigit).take(8) }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
        },
        confirmButton = { TextButton(enabled = pin.length >= 4, onClick = { AppLock.setPin(ctx, pin); enabled = true; setting = false }) { Text("حفظ") } },
        dismissButton = { TextButton(onClick = { setting = false }) { Text("إلغاء") } }
    )
}
