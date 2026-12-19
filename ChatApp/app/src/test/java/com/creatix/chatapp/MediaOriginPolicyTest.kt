package com.creatix.chatapp

import com.creatix.chatapp.config.AppConfig
import com.creatix.chatapp.util.AuthToken
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * سياسة الأوريجين اللي بياخد توكن الدخول: https + هوست الـ Worker بتاعنا بالظبط + المنفذ الافتراضي + /file/.
 * أي حاجة تانية (حتى لو شكلها شبهنا) مبيتبعتش معاها توكن.
 */
class MediaOriginPolicyTest {

    private val host = AppConfig.WORKER_HOST

    @Test
    fun approvedWorkerFileGetsTheToken() {
        assertTrue(AuthToken.isApprovedMediaUrl("https", host, 443, "/file/1755000000000_abc_status.jpg"))
        // المنفذ مش مذكور = المنفذ الافتراضي
        assertTrue(AuthToken.isApprovedMediaUrl("https", host, -1, "/file/1755000000000_abc_video.mp4"))
        assertTrue(AuthToken.isApprovedMediaUrl("HTTPS", host.uppercase(), 443, "/file/x.mp4"))
    }

    @Test
    fun anotherWorkersSubdomainIsRejected() {
        assertFalse(AuthToken.isApprovedMediaUrl("https", "someone-else.workers.dev", 443, "/file/x.mp4"))
        assertFalse(AuthToken.isApprovedMediaUrl("https", "workers.dev", 443, "/file/x.mp4"))
    }

    @Test
    fun lookalikeHostsAreRejected() {
        assertFalse(AuthToken.isApprovedMediaUrl("https", "$host.evil.example", 443, "/file/x.mp4"))
        assertFalse(AuthToken.isApprovedMediaUrl("https", "evil-$host", 443, "/file/x.mp4"))
        assertFalse(AuthToken.isApprovedMediaUrl("https", "${host}x", 443, "/file/x.mp4"))
    }

    @Test
    fun plainHttpOrAnotherPortIsRejected() {
        assertFalse(AuthToken.isApprovedMediaUrl("http", host, 80, "/file/x.mp4"))
        assertFalse(AuthToken.isApprovedMediaUrl("https", host, 8443, "/file/x.mp4"))
    }

    @Test
    fun workerPathsOtherThanFilesAreRejected() {
        assertFalse(AuthToken.isApprovedMediaUrl("https", host, 443, "/upload"))
        assertFalse(AuthToken.isApprovedMediaUrl("https", host, 443, "/sticker/list"))
        assertFalse(AuthToken.isApprovedMediaUrl("https", host, 443, "/"))
    }

    @Test
    fun missingPartsAreRejected() {
        assertFalse(AuthToken.isApprovedMediaUrl(null, host, 443, "/file/x.mp4"))
        assertFalse(AuthToken.isApprovedMediaUrl("https", null, 443, "/file/x.mp4"))
        assertFalse(AuthToken.isApprovedMediaUrl("https", host, 443, null))
    }
}
