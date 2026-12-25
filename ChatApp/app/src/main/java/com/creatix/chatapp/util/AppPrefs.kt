package com.creatix.chatapp.util

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/** وضع الشكل: 0 = زي النظام، 1 = فاتح، 2 = داكن. محفوظ على الجهاز. */
object ThemePrefs {
    private var loaded = false
    var mode by mutableIntStateOf(0); private set

    fun load(context: Context) {
        if (loaded) return
        mode = context.applicationContext.getSharedPreferences("app_prefs", Context.MODE_PRIVATE).getInt("theme_mode", 0)
        loaded = true
    }

    fun set(context: Context, value: Int) {
        mode = value
        context.applicationContext.getSharedPreferences("app_prefs", Context.MODE_PRIVATE).edit().putInt("theme_mode", value).apply()
    }
}

/**
 * لون التطبيق الأساسي (الأكسنت). خمس ألوان بس، الأخضر هو الافتراضي،
 * والاختيار بيتخزن على التليفون وبيتطبق على طول من غير ما التطبيق يتقفل.
 */
object AccentPrefs {
    /** لون واحد من الخمسة: id ثابت، الاسم اللي بيظهر، واللون */
    data class Choice(
        val id: Int,
        /** الاسم بلغة التطبيق الحالية — من I18n عشان يتغير على طول من غير إعادة تشغيل */
        val name: String,
        val color: androidx.compose.ui.graphics.Color
    )

    // الأسماء بتوصف الدرجة نفسها مش اللون العام: زمردي، سماوي، أرجواني، كهرماني، وردي
    val choices = listOf(
        Choice(0, I18n.s(R.string.accent_emerald), androidx.compose.ui.graphics.Color(0xFF1FA463)),
        Choice(1, I18n.s(R.string.accent_royal_blue), if (com.creatix.chatapp.ui.theme.UiSkin.SIGNAL_UI)
            androidx.compose.ui.graphics.Color(0xFF3A76F0) else androidx.compose.ui.graphics.Color(0xFF2F6FD0)),
        Choice(2, I18n.s(R.string.accent_violet), androidx.compose.ui.graphics.Color(0xFF7A4FD0)),
        Choice(3, I18n.s(R.string.accent_burnt_orange), androidx.compose.ui.graphics.Color(0xFFC8621F)),
        Choice(4, I18n.s(R.string.accent_rose), androidx.compose.ui.graphics.Color(0xFFC2407F))
    )

    private var loaded = false
    var index by androidx.compose.runtime.mutableIntStateOf(0); private set

    val color: androidx.compose.ui.graphics.Color get() = choices.getOrElse(index) { choices[0] }.color
    /** درجة أغمق — للجريدنت والضغط */
    val dark: androidx.compose.ui.graphics.Color get() = mix(color, androidx.compose.ui.graphics.Color.Black, 0.25f)
    /** درجة أفتح — للتدرجات */
    val soft: androidx.compose.ui.graphics.Color get() = mix(color, androidx.compose.ui.graphics.Color.White, 0.30f)

    private fun mix(a: androidx.compose.ui.graphics.Color, b: androidx.compose.ui.graphics.Color, t: Float) =
        androidx.compose.ui.graphics.Color(
            red = a.red * (1 - t) + b.red * t,
            green = a.green * (1 - t) + b.green * t,
            blue = a.blue * (1 - t) + b.blue * t,
            alpha = 1f
        )

    fun load(context: Context) {
        if (loaded) return
        index = context.applicationContext.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
            .getInt("accent", if (com.creatix.chatapp.ui.theme.UiSkin.SIGNAL_UI) 1 else 0).coerceIn(0, choices.size - 1)
        loaded = true
        runCatching { applyLauncherIcon(context, index) }
    }

    fun set(context: Context, value: Int) {
        index = value.coerceIn(0, choices.size - 1)
        val app = context.applicationContext
        app.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
            .edit().putInt("accent", index).putInt(KEY_PENDING, index).apply()
        applyLauncherIcon(app, index)
        pushRemote(app, index)
    }

    // ===== اللون مشترك بين التطبيقين =====
    // الاختيار بيتحفظ في users/{uid}.accent في نفس مشروع فايربيز، والتطبيقين بيسمعوا عليه،
    // فلو غيّرت اللون في واحد التاني بيتغير لوحده. كاش محلي عشان يفتح صح من غير نت،
    // والكتابة اللي فشلت بتتحفظ في طابور وب تتكرر أول ما النت يرجع.

    private const val KEY_PENDING = "accent_pending"
    private var syncing = false

    private fun prefsOf(context: Context) = context.applicationContext.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)

    /** يبدأ الاستماع على اللون المشترك — بيتنادى مرة واحدة بعد الدخول */
    fun startSync(context: Context) {
        if (syncing) return
        val uid = runCatching { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid }.getOrNull() ?: return
        syncing = true
        runCatching {
            com.google.firebase.firestore.FirebaseFirestore.getInstance()
                .collection("users").document(uid)
                .addSnapshotListener { snap, _ ->
                    val remote = snap?.getLong("accent")?.toInt() ?: return@addSnapshotListener
                    applyRemote(context, remote)
                }
        }
    }

    /** اللون اللي جاي من التطبيق التاني: بيفضل المحلي لو لسه في كتابة معلّقة، ويصلّح الاتنين لو اختلفوا */
    fun applyRemote(context: Context, remote: Int) {
        val app = context.applicationContext
        val pending = prefsOf(app).getInt(KEY_PENDING, -1)
        if (pending >= 0) {
            if (pending != remote) pushRemote(app, pending) else prefsOf(app).edit().remove(KEY_PENDING).apply()
            return
        }
        val v = remote.coerceIn(0, choices.size - 1)
        if (v == index) return
        index = v
        prefsOf(app).edit().putInt("accent", v).apply()
        applyLauncherIcon(app, v)
    }

    private fun pushRemote(context: Context, value: Int) {
        val uid = runCatching { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid }.getOrNull() ?: return
        runCatching {
            com.google.firebase.firestore.FirebaseFirestore.getInstance()
                .collection("users").document(uid)
                .update("accent", value)
                .addOnSuccessListener { prefsOf(context).edit().remove(KEY_PENDING).apply() }
        }
    }

    // ===== أيقونة التطبيق بلون الأكسنت =====
    // ٥ مداخل (activity-alias) في المانيفست، كل واحد بأيقونة بلون، وبنفعّل واحد بس.
    // التغيير بياخد لحظة لحد ما اللانشر يحدّث الأيقونة، وممكن يحتاج يقفل الشاشة ويفتحها.
    private val ALIASES = arrayOf(
        "com.creatix.chatapp.AccentEmerald",
        "com.creatix.chatapp.AccentSky",
        "com.creatix.chatapp.AccentViolet",
        "com.creatix.chatapp.AccentAmber",
        "com.creatix.chatapp.AccentRose"
    )

    /** بيفعّل مدخل الأيقونة اللي بلون الأكسنت الحالي وبيقفل الباقي */
    fun applyLauncherIcon(context: Context, value: Int) {
        val pm = context.applicationContext.packageManager
        val wanted = ALIASES.getOrElse(value.coerceIn(0, ALIASES.size - 1)) { ALIASES[0] }
        ALIASES.forEach { name ->
            val state = if (name == wanted)
                android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else
                android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            runCatching {
                pm.setComponentEnabledSetting(
                    android.content.ComponentName(context.applicationContext.packageName, name),
                    state,
                    // من غير DONT_KILL_APP كان التطبيق بيتقفل كل مرة يتغير فيها اللون
                    android.content.pm.PackageManager.DONT_KILL_APP
                )
            }
        }
    }
}

/** إعدادات الإشعارات على الجهاز ده (بتتقرا من خدمة الإشعارات مباشرة) */
object NotifPrefs {
    private fun p(c: Context) = c.applicationContext.getSharedPreferences("notif_prefs", Context.MODE_PRIVATE)
    fun messagesOn(c: Context) = p(c).getBoolean("messages", true)
    fun groupsOn(c: Context) = p(c).getBoolean("groups", true)
    fun hideContent(c: Context) = p(c).getBoolean("hide", false)
    fun set(c: Context, key: String, v: Boolean) { p(c).edit().putBoolean(key, v).apply() }
}

/**
 * لون فقاعة الرسايل الصادرة: 0 = الافتراضي، 1 = بمبي، 2 = أزرق، 3 = أخضر.
 * الرسايل الجاية بتفضل محايدة زي واتساب، عشان كلام الطرف التاني يفضل مقروء في الوضعين.
 */
object BubblePrefs {
    private var loaded = false
    var color by mutableIntStateOf(0); private set
    private fun p(c: Context) = c.applicationContext.getSharedPreferences("bubble_prefs", Context.MODE_PRIVATE)
    fun load(c: Context) {
        if (loaded) return
        color = p(c).getInt("color", 0)
        loaded = true
    }
    fun set(c: Context, v: Int) {
        color = v
        loaded = true
        p(c).edit().putInt("color", v).apply()
    }
    /** تغيير اللون في الذاكرة بس (للرندر والاختبارات)، من غير حفظ على الجهاز */
    internal fun setInMemory(v: Int) {
        color = v
        loaded = true
    }
}

/** شاشة "الجديد": علم واحد على الجهاز، بتظهر مرة واحدة بس ومش لكل إصدار */
object WhatsNewStore {
    private fun p(c: Context) = c.applicationContext.getSharedPreferences("whats_new_prefs", Context.MODE_PRIVATE)
    fun shouldShow(c: Context) = !p(c).getBoolean("shown", false)
    fun markShown(c: Context) { p(c).edit().putBoolean("shown", true).apply() }
}

/** حجم الخط وخلفية الشات: محفوظين على الجهاز */
object LookPrefs {
    private var loaded = false
    var fontScale by mutableFloatStateOf(1f); private set
    var wallpaper by mutableIntStateOf(0); private set
    /** الشاشة المقسومة: القايمة والمحادثة جنب بعض على الشاشات الكبيرة */
    var splitView by mutableStateOf(true); private set
    /**
     * اتجاهات الشاشة المقسومة:
     * 0 = العرض بس، 1 = العرض والطول.
     * الافتراضي 1 لأنه اللي شغال دلوقتي (الشاشة العريضة بتتقسّم في أي اتجاه)،
     * فاللي محدّش عنده اختيار الشكل ما يتغيرش عليه حاجة بعد التحديث.
     */
    var splitOrientation by mutableIntStateOf(1); private set
    /**
     * عرض آخر ظهور: لما يتقفل، التطبيق مايعرضش آخر ظهور لحد، وصاحبه كمان مايبعتش آخر ظهوره.
     * الافتراضي مفتوح (زي السلوك القديم).
     */
    var showLastSeen by mutableStateOf(true); private set
    private fun p(c: Context) = c.applicationContext.getSharedPreferences("look_prefs", Context.MODE_PRIVATE)
    fun load(c: Context) {
        if (loaded) return
        fontScale = p(c).getFloat("font", 1f); wallpaper = p(c).getInt("wall", 0)
        splitView = p(c).getBoolean("split", true)
        splitOrientation = p(c).getInt("split_orient", 1)
        showLastSeen = p(c).getBoolean("show_last_seen", true)
        loaded = true
    }
    fun setFont(c: Context, v: Float) { fontScale = v; p(c).edit().putFloat("font", v).apply() }
    fun hdPhotos(c: Context) = p(c).getBoolean("hd", false)
    fun setHdPhotos(c: Context, v: Boolean) { p(c).edit().putBoolean("hd", v).apply() }
    fun setWallpaper(c: Context, v: Int) { wallpaper = v; p(c).edit().putInt("wall", v).apply() }
    fun setSplitView(c: Context, v: Boolean) { splitView = v; p(c).edit().putBoolean("split", v).apply() }
    fun setShowLastSeen(c: Context, v: Boolean) {
        showLastSeen = v
        p(c).edit().putBoolean("show_last_seen", v).apply()
    }
    fun setSplitOrientation(c: Context, v: Int) {
        splitOrientation = v
        p(c).edit().putInt("split_orient", v).apply()
    }
}
