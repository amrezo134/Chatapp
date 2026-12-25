package com.creatix.chatapp.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * فرع تجريبي: شكل واجهة مستوحى من لغة تصميم Signal (الألوان والأسطح والفقاعات).
 *
 * كل اللي هنا مكتوب من عندنا بالأرقام والدرجات، مش منقول من كود Signal:
 * Signal مفتوح المصدر بترخيص AGPLv3، وأي كود منقول منه كان هيلزم التطبيق كله
 * يبقى مفتوح بنفس الترخيص. إحنا بنقلّد الشكل بس، والكود كله كودنا.
 */
object Signal {
    // اللون الأساسي في Signal
    val Blue = Color(0xFF3A76F0)
    val BlueDark = Color(0xFF2C5FCC)
    val BlueSoft = Color(0xFF7BA5F5)

    // ===== الوضع الفاتح =====
    val LightBackground = Color(0xFFFFFFFF)
    val LightSurface = Color(0xFFFFFFFF)
    val LightSurfaceVariant = Color(0xFFF0F0F0)
    val LightOnSurface = Color(0xFF1B1B1B)
    val LightOnSurfaceVariant = Color(0xFF5E5E5E)
    val LightOutline = Color(0xFFE0E0E0)

    // ===== الوضع الداكن =====
    val DarkBackground = Color(0xFF121212)
    val DarkSurface = Color(0xFF1B1B1B)
    val DarkSurfaceVariant = Color(0xFF2A2A2A)
    val DarkOnSurface = Color(0xFFF2F2F2)
    val DarkOnSurfaceVariant = Color(0xFFA6A6A6)
    val DarkOutline = Color(0xFF3A3A3A)

    // ===== الفقاعات =====
    // الصادرة زرقاء بنص أبيض في الوضعين، والجاية رمادي فاتح/غامق بنص عالي التباين
    val OutgoingBubble = Blue
    val OnOutgoingBubble = Color(0xFFFFFFFF)
    val IncomingBubbleLight = Color(0xFFF0F0F0)
    val OnIncomingBubbleLight = Color(0xFF1B1B1B)
    val IncomingBubbleDark = Color(0xFF2A2A2A)
    val OnIncomingBubbleDark = Color(0xFFF2F2F2)

    /** فقاعة رسالتي: زاوية كبيرة، والطرف اللي عند صاحب الرسالة أصغر (زي ذيل الفقاعة) */
    val OutgoingBubbleShape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 6.dp)
    /** فقاعة الرسالة الجاية */
    val IncomingBubbleShape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 6.dp, bottomEnd = 18.dp)

    /** أسطح مجمّعة (الإعدادات والبروفايل): كارت واحد لكل مجموعة */
    val GroupShape = RoundedCornerShape(16.dp)
}
