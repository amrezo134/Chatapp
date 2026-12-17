package com.creatix.chatapp.ui.theme

import androidx.compose.ui.graphics.Color

// ===== Brand palette =====
// خط أساسي بنفسجي-نيلي عصري + لون ثانوي فيروزي دافئ، مستوحى من تطبيقات الدردشة
// الاحترافية (Telegram / Discord) لكن بهوية مختلفة ومميزة.

val BrandPrimary = Color(0xFF5B5BF0)          // Indigo/Violet – اللون الأساسي
val BrandPrimaryDark = Color(0xFF4640D8)
val BrandPrimaryLight = Color(0xFF8A87FF)

val BrandSecondary = Color(0xFF17C3B2)        // Teal – لون ثانوي منعش
val BrandTertiary = Color(0xFFFF9F5A)         // Amber/Orange – للتنبيهات والبادجز

// Gradients (تُستخدم في الخلفيات والـ AppBar والأزرار)
val GradientStart = Color(0xFF6A5BF5)
val GradientMid = Color(0xFF5B5BF0)
val GradientEnd = Color(0xFF3E7BFA)

val BubbleSentGradientStart = Color(0xFF6A5BF5)
val BubbleSentGradientEnd = Color(0xFF3E7BFA)

// ===== Light theme neutrals =====
val LightBackground = Color(0xFFF7F7FB)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceVariant = Color(0xFFEEF0FA)
val LightOnSurface = Color(0xFF1B1B2A)
val LightOnSurfaceVariant = Color(0xFF63637A)
val LightOutline = Color(0xFFDFE1EE)
val BubbleReceivedLight = Color(0xFFFFFFFF)

// ===== Dark theme neutrals =====
val DarkBackground = Color(0xFF0F0F17)
val DarkSurface = Color(0xFF181822)
val DarkSurfaceVariant = Color(0xFF242433)
val DarkOnSurface = Color(0xFFEDEDF5)
val DarkOnSurfaceVariant = Color(0xFFA3A3B8)
val DarkOutline = Color(0xFF32324A)
val BubbleReceivedDark = Color(0xFF242433)

// ===== Semantic =====
val OnlineGreen = Color(0xFF2ECC71)
val ErrorRed = Color(0xFFE5484D)
val SeenBlue = Color(0xFF6FD8FF)

// ===== Accent (اللون الأساسي الجديد: أخضر واحد في التطبيق كله) =====
// الأيقونات نفسها أبيض/أسود بس، والأخضر بيتحط على الأزرار الأساسية بس.
val AccentGreen = Color(0xFF1FA463)
val AccentGreenDark = Color(0xFF16804C)
val AccentGreenSoft = Color(0xFF25D366)
