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

private val LightColors = lightColorScheme(
    primary = AccentGreen,          // اللون الأساسي الجديد: أخضر التطبيق (سويتشات، أزرار، تحديد)
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE3E1FF),
    onPrimaryContainer = BrandPrimaryDark,
    secondary = BrandSecondary,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCFF4EE),
    onSecondaryContainer = Color(0xFF0B4F49),
    tertiary = BrandTertiary,
    onTertiary = Color.White,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = LightOutline,
    error = ErrorRed,
    onError = Color.White,
)

private val DarkColors = darkColorScheme(
    primary = AccentGreen,          // نفس الأخضر في الفاتح كمان
    onPrimary = Color(0xFF1B1440),
    primaryContainer = Color(0xFF3A339C),
    onPrimaryContainer = Color(0xFFE3E1FF),
    secondary = BrandSecondary,
    onSecondary = Color(0xFF04302B),
    secondaryContainer = Color(0xFF0F4A43),
    onSecondaryContainer = Color(0xFFCFF4EE),
    tertiary = BrandTertiary,
    onTertiary = Color(0xFF3D2100),
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    outline = DarkOutline,
    error = ErrorRed,
    onError = Color.White,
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

/** تدرج لوني موحّد يُستخدم في الـ AppBar الرئيسي وشاشات الدخول والزرار الرئيسي */
val ChatAppBrandGradient
    @Composable get() = Brush.linearGradient(listOf(GradientStart, GradientMid, GradientEnd))

/** تدرج فقاعة الرسالة المرسلة (بتاعتي) */
val ChatAppSentBubbleGradient
    @Composable get() = Brush.linearGradient(listOf(BubbleSentGradientStart, BubbleSentGradientEnd))

/** لون فقاعة الرسالة المستقبَلة حسب الوضع (فاتح/داكن) */
val ColorScheme.bubbleReceived: Color
    @Composable get() = if (appIsDark()) BubbleReceivedDark else BubbleReceivedLight

/** الوضع الفعلي حسب اختيار المستخدم (زي النظام / فاتح / داكن) */
@Composable
fun appIsDark(): Boolean {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    com.creatix.chatapp.util.ThemePrefs.load(ctx)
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
    val colorScheme = if (darkTheme) DarkColors else LightColors

    val lookCtx = androidx.compose.ui.platform.LocalContext.current
    com.creatix.chatapp.util.LookPrefs.load(lookCtx)
    val baseDensity = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(
            baseDensity.density, baseDensity.fontScale * com.creatix.chatapp.util.LookPrefs.fontScale
        )
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = Shapes,
            content = content
        )
    }
}

/** لون خلفية الشات حسب اختيار المستخدم (0 = الافتراضي) */
@Composable
fun chatWallpaperColor(default: Color): Color {
    val light = listOf(0xFFE8F5E9, 0xFFE3F2FD, 0xFFFCE4EC, 0xFFFFF8E1)
    val dark = listOf(0xFF14261A, 0xFF10202E, 0xFF2A1520, 0xFF2A2412)
    val i = com.creatix.chatapp.util.LookPrefs.wallpaper
    if (i <= 0 || i > 4) return default
    return Color(if (appIsDark()) dark[i - 1] else light[i - 1])
}
