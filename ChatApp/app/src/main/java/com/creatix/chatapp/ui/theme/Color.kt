package com.creatix.chatapp.ui.theme

import androidx.compose.ui.graphics.Color

// ============================================================
//  توكنز الألوان: كل حاجة في التطبيق بتتاخد من هنا، للوضعين الفاتح والداكن.
//  الأخضر هو اللون الوحيد المميز، والباقي درجات رمادي محايدة.
// ============================================================

// ===== لون التطبيق الأساسي =====
// بيتغيّر من المظهر (خمس ألوان)، والأخضر هو الافتراضي.
// الدوال دي بتقرا الاختيار الحالي، فأي مكان بيرسم بياخد اللون الجديد على طول.
val AccentGreen: Color get() = com.creatix.chatapp.util.AccentPrefs.color
val AccentGreenDark: Color get() = com.creatix.chatapp.util.AccentPrefs.dark
val AccentGreenSoft: Color get() = com.creatix.chatapp.util.AccentPrefs.soft
val OnAccent = Color(0xFFFFFFFF)

// ===== الوضع الفاتح =====
val LightBackground: Color get() = if (UiSkin.SIGNAL_UI) Signal.LightBackground else Color(0xFFF4F6F7)
val LightSurface: Color get() = if (UiSkin.SIGNAL_UI) Signal.LightSurface else Color(0xFFFFFFFF)
val LightSurfaceVariant: Color get() = if (UiSkin.SIGNAL_UI) Signal.LightSurfaceVariant else Color(0xFFEDF0F2)
val LightOnSurface: Color get() = if (UiSkin.SIGNAL_UI) Signal.LightOnSurface else Color(0xFF14181B)
val LightOnSurfaceVariant: Color get() = if (UiSkin.SIGNAL_UI) Signal.LightOnSurfaceVariant else Color(0xFF5B6770)
val LightOutline: Color get() = if (UiSkin.SIGNAL_UI) Signal.LightOutline else Color(0xFFD9DFE3)

// ===== الوضع الداكن =====
val DarkBackground: Color get() = if (UiSkin.SIGNAL_UI) Signal.DarkBackground else Color(0xFF0F0F17)
val DarkSurface: Color get() = if (UiSkin.SIGNAL_UI) Signal.DarkSurface else Color(0xFF181822)
val DarkSurfaceVariant: Color get() = if (UiSkin.SIGNAL_UI) Signal.DarkSurfaceVariant else Color(0xFF242433)
val DarkOnSurface: Color get() = if (UiSkin.SIGNAL_UI) Signal.DarkOnSurface else Color(0xFFEDEDF5)
val DarkOnSurfaceVariant: Color get() = if (UiSkin.SIGNAL_UI) Signal.DarkOnSurfaceVariant else Color(0xFFA3A3B8)
val DarkOutline: Color get() = if (UiSkin.SIGNAL_UI) Signal.DarkOutline else Color(0xFF32324A)

// ===== فقاعات الرسايل =====
// الفاتح: أخضر فاتح هادي ونص غامق. الداكن: أخضر غامق ونص أبيض.
val SentBubbleLight = Color(0xFFE3EAF0)
val OnSentBubbleLight = Color(0xFF14181B)
val ReceivedBubbleLight = Color(0xFFFFFFFF)
val SentBubbleDark = Color(0xFF2B3B4A)
val OnSentBubbleDark = Color(0xFFE9EEF2)
val ReceivedBubbleDark = Color(0xFF242433)

// ===== أسطح بتفضل داكنة في الوضعين =====
// (شاشة المكالمة، الفيوورز بملء الشاشة، كانفس محرر الصور) — دي مش شاشات تطبيق عادية
val CallBackground = Color(0xFF0B0F14)
val CallSurface = Color(0xFF1B242E)
val OnDark = Color(0xFFFFFFFF)
val OnDarkMuted = Color(0xB3FFFFFF)
val ScrimBlack = Color(0xFF000000)

// ===== دلالات =====
val OnlineGreen = Color(0xFF2ECC71)
val ErrorRed = Color(0xFFD32F2F)
val ErrorRedDark = Color(0xFFFF6B6B)
val SeenBlue = Color(0xFF2A9FD6)

// ============================================================
//  أسماء قديمة لسه مستخدمة في كام مكان — كلها بقت بتشاور على نفس التوكنز
//  (عشان مفيش لون بنفسجي أو أزرق يفضل في التطبيق)
// ============================================================
// كلها getters مش قيم ثابتة، عشان تتبع لون التطبيق اللي المستخدم اختاره
val BrandPrimary: Color get() = AccentGreen
val BrandPrimaryDark: Color get() = AccentGreenDark
val BrandPrimaryLight: Color get() = AccentGreenSoft
val BrandSecondary: Color get() = AccentGreenDark
val BrandTertiary: Color get() = AccentGreenSoft
val GradientStart: Color get() = AccentGreenDark
val GradientMid: Color get() = AccentGreen
val GradientEnd: Color get() = AccentGreen
// الفقاعة الأغمق (اللي أنا ببعتها) بنص أبيض، في الوضعين
val ReceivedNeutralLight = Color(0xFF44505C)
val ReceivedPinkLight = Color(0xFFA62E5A)
val ReceivedBlueLight = Color(0xFF2A4C77)
val ReceivedGreenLight = Color(0xFF2A6644)
val ReceivedNeutralDark = Color(0xFF22303D)
val ReceivedPinkDark = Color(0xFF582037)
val ReceivedBlueDark = Color(0xFF1E3550)
val ReceivedGreenDark = Color(0xFF193A26)
/** نص الفقاعة الأغمق: أبيض في الوضعين */
val OnReceivedBubble = Color(0xFFFFFFFF)

// الفقاعة الأفتح (اللي بتوصلني) بنص غامق في الفاتح وفاتح في الداكن
val SentPinkLight = Color(0xFFF9D2E1)
val OnSentPinkLight = Color(0xFF3D1024)
val SentPinkDark = Color(0xFF6B2B43)
val OnSentPinkDark = Color(0xFFFCE3EE)
val SentBlueLight = Color(0xFFD2E3F9)
val OnSentBlueLight = Color(0xFF0E2237)
val SentBlueDark = Color(0xFF25405E)
val OnSentBlueDark = Color(0xFFE3EEFB)
val SentGreenLight = Color(0xFFD2EEDA)
val OnSentGreenLight = Color(0xFF0D3218)
val SentGreenDark = Color(0xFF1F462E)
val OnSentGreenDark = Color(0xFFE2F6E8)

val BubbleSentGradientStart = SentBubbleLight
val BubbleSentGradientEnd = SentBubbleLight
