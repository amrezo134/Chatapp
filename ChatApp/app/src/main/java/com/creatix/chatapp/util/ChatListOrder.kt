package com.creatix.chatapp.util

/**
 * ترتيب المحادثات في الصفحة الرئيسية:
 * المثبت الأول، وبعده الأحدث رسالة فوق، ولو الوقت متساوي بنفس المفتاح عشان الترتيب
 * يبقى ثابت وما يتنططش بين رسمة ورسمة.
 *
 * المفتاح بيفرّق بين شات شخص وشات جروب حتى لو الاتنين وقتهم صفر.
 */
object ChatListOrder {

    fun <T> comparator(
        keyOf: (T) -> String,
        isPinned: (T) -> Boolean,
        lastActivity: (T) -> Long
    ): Comparator<T> =
        compareByDescending<T> { isPinned(it) }
            .thenByDescending { lastActivity(it) }
            .thenBy { keyOf(it) }
}
