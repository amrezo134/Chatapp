package com.creatix.chatapp

import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.creatix.chatapp.util.authorizedMediaClientBuilder
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * عميل الوسائط الموثوق: مفيش redirects خالص، والـ adapter اللي بيستخدمه هو بتاع Media3 الرسمي.
 * الاختبارات دي بتشتغل من غير شبكة وبتتأكد من الإعدادات بس.
 */
class AuthorizedMediaClientTest {

    @Test
    fun redirectsAreOffOnTheAuthorizedClient() {
        val client = authorizedMediaClientBuilder().build()
        assertFalse("followRedirects must be off", client.followRedirects)
        assertFalse("followSslRedirects must be off", client.followSslRedirects)
    }

    @Test
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun theMaintainedMedia3OkHttpAdapterIsAvailable() {
        val client = authorizedMediaClientBuilder().build()
        // لو الـ artifact مش موجود أو نسخته متعارضة مع OkHttp، السطر ده بيفشل
        val factory = OkHttpDataSource.Factory(client)
        assertNotNull(factory.createDataSource())
    }
}
