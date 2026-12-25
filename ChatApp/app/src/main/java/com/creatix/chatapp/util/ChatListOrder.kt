package com.creatix.chatapp.util

/**
 * ترتيب المحادثات في الصفحة الرئيسية.
 *
 * الجروبات بتفضل في أقسام حسب المجتمع زي ما كانت، والقسم اللي فيه أحدث رسالة بيطلع الأول،
 * وجوه كل قسم الأحدث رسالة فوق والمثبت قبل غيره. المحادثات الشخصية ليها قسمها لوحده
 * وبتترتب بنفس الطريقة.
 *
 * أي تساوي في الوقت بيتكسر بمفتاح ثابت، عشان الترتيب ما يتنططش بين رسمة ورسمة.
 */
object ChatListOrder {

    /** ترتيب بسيط: المثبت الأول، وبعده الأحدث نشاطًا، وبعده المفتاح */
    fun <T> comparator(
        keyOf: (T) -> String,
        isPinned: (T) -> Boolean,
        lastActivity: (T) -> Long
    ): Comparator<T> =
        compareByDescending<T> { isPinned(it) }
            .thenByDescending { lastActivity(it) }
            .thenBy { keyOf(it) }

    /**
     * ترتيب الأقسام: القسم (المجتمع) اللي فيه أحدث نشاط بيطلع الأول،
     * وجوه كل قسم المثبت الأول وبعده الأحدث رسالة.
     *
     * [sectionOf] بترجّع اسم القسم (فاضي = قسم المحادثات اللي مش تابعة لمجتمع)،
     * و[sectionActivity] بترجّع أحدث وقت في القسم كله.
     */
    fun <T> sectionedComparator(
        keyOf: (T) -> String,
        sectionOf: (T) -> String,
        sectionActivity: (T) -> Long,
        isPinned: (T) -> Boolean,
        lastActivity: (T) -> Long
    ): Comparator<T> =
        compareByDescending<T> { sectionActivity(it) }
            .thenBy { sectionOf(it) }
            .thenByDescending { isPinned(it) }
            .thenByDescending { lastActivity(it) }
            .thenBy { keyOf(it) }
}
