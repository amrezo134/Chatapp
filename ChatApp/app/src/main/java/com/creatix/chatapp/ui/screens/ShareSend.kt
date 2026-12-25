package com.creatix.chatapp.ui.screens

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * تنفيذ إرسال المحتوى اللي جاي من "مشاركة".
 *
 * القاعدة المهمة اللي اتكسرت قبل كده: الشغل لازم يعيش على سكوب التطبيق، مش على سكوب الشاشة.
 * لما الشغل كان على rememberCoroutineScope، قفل قايمة اختيار الشات كان بيلغي القراءة من الـ URI
 * في نصها، فكل ملف مشارَك كان بيفشل. وكمان القايمة بتتقفل بعد ما الشغل يخلص، مش قبله.
 */
object ShareSend {

    fun launch(
        scope: CoroutineScope,
        work: suspend () -> Unit,
        clear: () -> Unit
    ): Job = scope.launch {
        try {
            work()
        } finally {
            clear()
        }
    }
}
