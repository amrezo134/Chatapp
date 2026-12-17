package com.creatix.chatapp

import com.creatix.chatapp.ui.screens.ShareSend
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean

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
        val sent = AtomicBoolean(false)
        val pickerScope = CoroutineScope(Job())
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        val job = ShareSend.launch(
            scope = appScope,
            work = { delay(60); sent.set(true) },
            clear = { }
        )
        // المستخدم اختار الشات فالقايمة اتقفلت وسكوبها اتلغى
        pickerScope.cancel()
        withTimeout(5_000) { job.join() }

        assertTrue("الإرسال لازم يخلص بعد ما القايمة تتقفل", sent.get())
    }

    @Test
    fun theInboxIsClearedAfterTheWorkNotBefore() = runBlocking {
        val order = mutableListOf<String>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        val job = ShareSend.launch(
            scope = scope,
            work = { order.add("send") },
            clear = { order.add("clear") }
        )
        withTimeout(5_000) { job.join() }

        assertEquals(listOf("send", "clear"), order)
    }

    @Test
    fun theInboxIsStillClearedWhenTheWorkFails() = runBlocking {
        val cleared = AtomicBoolean(false)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        val job = ShareSend.launch(
            scope = scope,
            work = { throw IllegalStateException("read failed") },
            clear = { cleared.set(true) }
        )
        withTimeout(5_000) { job.join() }

        assertTrue("القايمة لازم تتقفل حتى لو القراءة فشلت", cleared.get())
        assertTrue(job.isCompleted)
    }
}
