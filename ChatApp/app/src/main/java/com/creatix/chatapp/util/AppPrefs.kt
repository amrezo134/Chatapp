package com.creatix.chatapp.util

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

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
