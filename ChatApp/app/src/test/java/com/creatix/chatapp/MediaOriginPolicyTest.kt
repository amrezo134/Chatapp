package com.creatix.chatapp

import com.creatix.chatapp.config.AppConfig
import com.creatix.chatapp.util.AuthToken
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * سياسة الهوست اللي بياخد توكن الدخول: الـ Worker بتاعنا بس ومسار /file/ بس.
 * أي رابط جاي من بيانات (زي videoUrl في الحالة) لو مش على الهوست ده، مبيتبعتش معاه أي توكن.
 */
class MediaOriginPolicyTest {

    @Test
    fun approvedWorkerFileGetsTheToken() {
        assertTrue(AuthToken.isWorkerFile(AppConfig.WORKER_HOST, "/file/1755000000000_abc_status_video.mp4"))
    }

    @Test
    fun anotherWorkersSubdomainIsRejected() {
        // أي حد عنده حساب Cloudflare بيعمل <name>.workers.dev، فالمقارنة لازم تبقى بالهوست بالظبط
        assertFalse(AuthToken.isWorkerFile("someone-else.workers.dev", "/file/x.mp4"))
    }

    @Test
    fun lookalikeSuffixIsRejected() {
        assertFalse(AuthToken.isWorkerFile("${AppConfig.WORKER_HOST}.evil.example", "/file/x.mp4"))
        assertFalse(AuthToken.isWorkerFile("evil-${AppConfig.WORKER_HOST}", "/file/x.mp4"))
    }

    @Test
    fun workerPathsOtherThanFilesAreRejected() {
        assertFalse(AuthToken.isWorkerFile(AppConfig.WORKER_HOST, "/upload"))
        assertFalse(AuthToken.isWorkerFile(AppConfig.WORKER_HOST, "/sticker/list"))
        assertFalse(AuthToken.isWorkerFile(AppConfig.WORKER_HOST, "/"))
    }

    @Test
    fun missingHostOrPathIsRejected() {
        assertFalse(AuthToken.isWorkerFile(null, "/file/x.mp4"))
        assertFalse(AuthToken.isWorkerFile(AppConfig.WORKER_HOST, null))
    }
}
