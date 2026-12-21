package com.creatix.chatapp.i18n

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.LayoutDirection

/**
 * اتجاه الشاشة حسب لغة التطبيق: عربي = من اليمين للشمال، إنجليزي = من الشمال لليمين.
 * بيتحط مرة واحدة على أعلى الشاشة في MainActivity، وكل Row/Column/Icon جواه
 * بيقلب اتجاهه لوحده (start/end) — مش محتاجين نقلب كل شاشة بإيدينا.
 */
@Composable
fun appLayoutDirection(): LayoutDirection =
    if (I18n.isRtl()) LayoutDirection.Rtl else LayoutDirection.Ltr

/**
 * بيعزل نص لاتيني (زي @username أو تاريخ "15 Jan 08:00") جوه جملة عربية،
 * عشان ترتيبه مايتقلبش مع اتجاه الشاشة.
 */
object Bidi {
    fun ltr(text: String): String = "\u2066" + text + "\u2069"
}
