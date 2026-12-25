package com.creatix.chatapp.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/** خلط لونين بنسبة — بيستخدم عشان درجات اللون الأساسي تتبع اختيار المستخدم */
private fun mix(a: Color, b: Color, t: Float) = Color(
    red = a.red * (1 - t) + b.red * t,
    green = a.green * (1 - t) + b.green * t,
    blue = a.blue * (1 - t) + b.blue * t,
    alpha = 1f
)

private fun lightColors(accent: Color, accentDark: Color) = lightColorScheme(
    primary = accent,
    onPrimary = OnAccent,
    primaryContainer = mix(accent, Color.White, 0.85f),
    onPrimaryContainer = mix(accent, Color.Black, 0.55f),
    secondary = LightOnSurfaceVariant,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE7EBED),
    onSecondaryContainer = LightOnSurface,
    tertiary = accentDark,
    onTertiary = OnAccent,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = LightOutline,
    outlineVariant = Color(0xFFE7EBEE),
    error = ErrorRed,
    onError = Color.White,
    inverseSurface = LightOnSurface,
    inverseOnSurface = Color.White,
)

private fun darkColors(accent: Color, accentSoft: Color) = darkColorScheme(
    primary = accent,
    onPrimary = OnAccent,
    primaryContainer = mix(accent, Color.Black, 0.62f),
    onPrimaryContainer = mix(accent, Color.White, 0.78f),
    secondary = DarkOnSurfaceVariant,
    onSecondary = Color(0xFF10141A),
    secondaryContainer = DarkSurfaceVariant,
    onSecondaryContainer = DarkOnSurface,
    tertiary = accentSoft,
    onTertiary = Color(0xFF06281A),
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    outline = DarkOutline,
    outlineVariant = Color(0xFF2B2B3D),
    error = ErrorRedDark,
    onError = Color(0xFF2A0A0A),
    inverseSurface = DarkOnSurface,
    inverseOnSurface = DarkBackground,
)

/** ألوان مفاتيح التبديل: حدود ومسار واضحة في الوضعين الفاتح والداكن
 *  (المفتاح المطفي كان بيختفي على الكروت الداكنة لأن الحدود كانت قريبة جدًا من لون الخلفية) */
@Composable
fun chatSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
    checkedTrackColor = MaterialTheme.colorScheme.primary,
    uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
    uncheckedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant,
    disabledUncheckedThumbColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
    disabledUncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
    disabledUncheckedBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
)

/** ألوان مربعات الاختيار: حدود واضحة في الوضعين */
@Composable
fun chatCheckboxColors() = CheckboxDefaults.colors(
    checkedColor = MaterialTheme.colorScheme.primary,
    uncheckedColor = MaterialTheme.colorScheme.onSurfaceVariant,
    checkmarkColor = MaterialTheme.colorScheme.onPrimary,
)

/** خلفية الزرار الرئيسي: أخضر واحد، مش تدرج */
val ChatAppBrandGradient
    @Composable get() = Brush.linearGradient(listOf(AccentGreen, AccentGreen))

/** فقاعة رسالتي أنا: أخضر هادي في الفاتح وأخضر غامق في الداكن */
val ChatAppSentBubbleGradient
    @Composable get() = Brush.linearGradient(listOf(bubbleSent, bubbleSent))

/** لون فقاعة الرسالة المستقبَلة حسب الوضع (فاتح/داكن) واختيار اللون */
val ColorScheme.bubbleReceived: Color
    @Composable get() {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        com.creatix.chatapp.util.BubblePrefs.load(ctx)
        return receivedBubbleColor(com.creatix.chatapp.util.BubblePrefs.color, appIsDark())
    }

/** نص الفقاعة الجاية والوقت والعلامات، بيتحسب من لون الفقاعة المختار */
val ColorScheme.onReceivedBubble: Color
    @Composable get() {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        com.creatix.chatapp.util.BubblePrefs.load(ctx)
        return onReceivedBubbleColor(com.creatix.chatapp.util.BubblePrefs.color, appIsDark())
    }

/**
 * لون فقاعة الرسايل الصادرة حسب اختيار المستخدم في المظهر.
 * 0 = الافتراضي، 1 = بمبي، 2 = أزرق، 3 = أخضر. الرسايل الجاية مش بتتأثر.
 */
fun sentBubbleColor(option: Int, dark: Boolean): Color = if (UiSkin.SIGNAL_UI) Signal.OutgoingBubble else when (option) {
    1 -> if (dark) ReceivedPinkDark else ReceivedPinkLight
    2 -> if (dark) ReceivedBlueDark else ReceivedBlueLight
    3 -> if (dark) ReceivedGreenDark else ReceivedGreenLight
    else -> if (dark) ReceivedNeutralDark else ReceivedNeutralLight
}

/** لون النص والوقت والعلامات جوه فقاعة رسالتي، لازم يبان على كل لون */
fun onSentBubbleColor(option: Int, dark: Boolean): Color =
    if (UiSkin.SIGNAL_UI) Signal.OnOutgoingBubble else OnReceivedBubble

/** فقاعة الرسايل الجاية: أغمق من الصادرة بنفس اللون، في الوضعين */
fun receivedBubbleColor(option: Int, dark: Boolean): Color = if (UiSkin.SIGNAL_UI) {
    if (dark) Signal.IncomingBubbleDark else Signal.IncomingBubbleLight
} else when (option) {
    1 -> if (dark) SentPinkDark else SentPinkLight
    2 -> if (dark) SentBlueDark else SentBlueLight
    3 -> if (dark) SentGreenDark else SentGreenLight
    else -> if (dark) SentBubbleDark else SentBubbleLight
}

/** نص الفقاعة الجاية: غامق على الفاتح، فاتح على الغامق */
fun onReceivedBubbleColor(option: Int, dark: Boolean): Color = if (UiSkin.SIGNAL_UI) {
    if (dark) Signal.OnIncomingBubbleDark else Signal.OnIncomingBubbleLight
} else when (option) {
    1 -> if (dark) OnSentPinkDark else OnSentPinkLight
    2 -> if (dark) OnSentBlueDark else OnSentBlueLight
    3 -> if (dark) OnSentGreenDark else OnSentGreenLight
    else -> if (dark) OnSentBubbleDark else OnSentBubbleLight
}

/** خلفية فقاعة رسالتي */
val bubbleSent: Color
    @Composable get() {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        com.creatix.chatapp.util.BubblePrefs.load(ctx)
        return sentBubbleColor(com.creatix.chatapp.util.BubblePrefs.color, appIsDark())
    }

/** النص والأيقونات جوه فقاعة رسالتي */
val ColorScheme.onSentBubble: Color
    @Composable get() {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        com.creatix.chatapp.util.BubblePrefs.load(ctx)
        return onSentBubbleColor(com.creatix.chatapp.util.BubblePrefs.color, appIsDark())
    }

/**
 * الوضع اللي الثيم اترسم بيه فعلًا. بيتحط من ChatAppTheme، وبالتالي أي توكن (لون فقاعة،
 * لون نص) بيتحسب من نفس الوضع اللي الشاشة شغالة بيه، مش من إعداد النظام.
 */
val LocalIsDark = androidx.compose.runtime.staticCompositionLocalOf<Boolean?> { null }

/** الوضع الفعلي حسب اختيار المستخدم (زي النظام / فاتح / داكن) */
@Composable
fun appIsDark(): Boolean {
    LocalIsDark.current?.let { return it }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    com.creatix.chatapp.util.ThemePrefs.load(ctx)
    com.creatix.chatapp.util.AccentPrefs.load(ctx)
    return when (com.creatix.chatapp.util.ThemePrefs.mode) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
}

@Composable
fun ChatAppTheme(
    darkTheme: Boolean = appIsDark(),
    content: @Composable () -> Unit
) {
    // اللون الأساسي بيتقرا وقت الرسم، فأي تغيير في المظهر بيمشي على طول من غير إعادة تشغيل
    val colorScheme = if (darkTheme) darkColors(AccentGreen, AccentGreenSoft) else lightColors(AccentGreen, AccentGreenDark)

    // ألوان شريط الحالة والنافيجيشن تتبع الوضع اللي شغال فعلًا (فاتح/داكن) مش إعدادات النظام بس
    val view = androidx.compose.ui.platform.LocalView.current
    if (!view.isInEditMode) {
        androidx.compose.runtime.SideEffect {
            var ctx: android.content.Context? = view.context
            while (ctx is android.content.ContextWrapper && ctx !is android.app.Activity) ctx = ctx.baseContext
            val window = (ctx as? android.app.Activity)?.window
            if (window != null) {
                androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }
        }
    }

    val lookCtx = androidx.compose.ui.platform.LocalContext.current
    // شبكة أمان لو الثيم اشتغل قبل Application (اختبارات الصور)
    com.creatix.chatapp.i18n.I18n.init(lookCtx)
    com.creatix.chatapp.util.LookPrefs.load(lookCtx)
    val baseDensity = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(
            baseDensity.density, baseDensity.fontScale * com.creatix.chatapp.util.LookPrefs.fontScale
        ),
        // اتجاه الشاشة بيتبع لغة التطبيق: عربي من اليمين، إنجليزي من الشمال
        androidx.compose.ui.platform.LocalLayoutDirection provides com.creatix.chatapp.i18n.appLayoutDirection()
    ) {
        androidx.compose.runtime.CompositionLocalProvider(LocalIsDark provides darkTheme) {
            MaterialTheme(
                colorScheme = colorScheme,
                typography = Typography,
                shapes = Shapes,
                content = content
            )
        }
    }
}

/** لون خلفية الشات حسب اختيار المستخدم (0 = الافتراضي) */
@Composable
fun chatWallpaperColor(default: Color): Color {
    val light = listOf(0xFFE9F5EE, 0xFFEDF0F2, 0xFFF1EFF5, 0xFFF3F1E9)
    val dark = listOf(0xFF101F17, 0xFF141420, 0xFF1B1620, 0xFF1B1A12)
    val i = com.creatix.chatapp.util.LookPrefs.wallpaper
    if (i <= 0 || i > 4) return default
    return Color(if (appIsDark()) dark[i - 1] else light[i - 1])
}
