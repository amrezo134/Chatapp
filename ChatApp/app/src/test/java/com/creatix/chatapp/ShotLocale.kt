package com.creatix.chatapp

/**
 * لغة رسم الصور: الـ workflow بيشغّل نفس الاختبارات مرتين، مرة ar ومرة en.
 * الـ locale بيتحط على deviceConfig عشان الموارد (والاتجاه) تطلع صح في الاتنين.
 */
internal fun shotLocale(): String =
    if ((System.getenv("RASL_SHOT_LANG") ?: System.getProperty("rasl.lang")) == "en") "en" else "ar-rEG"
