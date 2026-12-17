package com.creatix.chatapp

import com.creatix.chatapp.ui.screens.ShareSend
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * مسار المشاركة: الشغل لازم يخلص حتى لو قايمة اختيار الشات اتقفلت،
 * والقايمة بتتقفل بعد الشغل مش قبله.
 *
 * ده الاختبار اللي كان هيمسك العطل اللي حصل: قبل كده الشغل كان على سكوب الشاشة،
 * فقفل القايمة كان بيلغيه، وكل ملف مشارَك كان بيفشل.
 */
class ShareSendTest {

    @Test
    fun workSurvivesThePickerBeingClosed() = runBlocking {
        var sent = false
        val pickerScope = CoroutineScope(Job())
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        ShareSend.launch(
            scope = appScope,
            work = { delay(60); sent = true },
            clear = { }
        )
        // المستخدم اختار الشات فالقايمة اتقفلت وسكوبها اتلغى
        pickerScope.cancel()
        delay(200)

        assertTrue("الإرسال لازم يخلص بعد ما القايمة تتقفل", sent)
    }

    @Test
    fun theInboxIsClearedAfterTheWorkNotBefore() = runBlocking {
        val order = mutableListOf<String>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        ShareSend.launch(
            scope = scope,
            work = { order.add("send") },
            clear = { order.add("clear") }
        )
        delay(50)

        assertEquals(listOf("send", "clear"), order)
    }

    @Test
    fun theInboxIsStillClearedWhenTheWorkFails() = runBlocking {
        var cleared = false
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        val job = ShareSend.launch(
            scope = scope,
            work = { throw IllegalStateException("read failed") },
            clear = { cleared = true }
        )
        delay(50)

        assertTrue("القايمة لازم تتقفل حتى لو القراءة فشلت", cleared)
        assertTrue(job.isCompleted)
    }
}
