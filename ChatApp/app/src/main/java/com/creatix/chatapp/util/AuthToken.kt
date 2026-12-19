package com.creatix.chatapp.util

import android.net.Uri
import android.os.Looper
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import java.util.concurrent.TimeUnit

/**
 * توكن الدخول المحفوظ في الذاكرة: بيتحدّث لوحده مع كل تجديد من Firebase، وبنحطه في أي طلب لملفات الـ Worker
 * (صور، فيديو، صوت، تنزيلات) لأن السيرفر بيرفض أي رابط من غير تسجيل دخول.
 */
object AuthToken {
    @Volatile var token: String? = null

    fun init() {
        val auth = FirebaseAuth.getInstance()
        auth.addIdTokenListener(FirebaseAuth.IdTokenListener { a ->
            val u = a.currentUser
            if (u == null) token = null
            else u.getIdToken(false).addOnSuccessListener { r -> token = r.token }
        })
        auth.currentUser?.getIdToken(false)?.addOnSuccessListener { r -> token = r.token }
    }

    /** التوكن الحالي، ولو مش متاح ومش على الـ main thread بنجيبه بالانتظار */
    fun current(): String? {
        token?.let { return it }
        if (Looper.myLooper() == Looper.getMainLooper()) return null
        return try {
            val u = FirebaseAuth.getInstance().currentUser ?: return null
            Tasks.await(u.getIdToken(false), 10, TimeUnit.SECONDS).token?.also { token = it }
        } catch (e: Exception) { null }
    }

    /**
     * هل الطلب ده لملف على الـ Worker بتاعنا؟ بيتأكد من الهوست بالظبط (مش أي حاجة بتنتهي بـ workers.dev)
     * ومن مسار /file/، لأن التوكن بيتحط على الطلبات دي بس. أي رابط تاني (حتى لو شكله شبهنا) مبياخدش توكن.
     */
    fun isWorkerFile(host: String?, path: String?) = host != null && path != null &&
        host.equals(com.creatix.chatapp.config.AppConfig.WORKER_HOST, ignoreCase = true) &&
        path.startsWith("/file/")
    fun isWorkerFile(uri: Uri) = isWorkerFile(uri.host, uri.path)
    fun isWorkerFile(url: String) = try { isWorkerFile(Uri.parse(url)) } catch (e: Exception) { false }

    fun headersFor(url: String): Map<String, String> =
        if (isWorkerFile(url)) current()?.let { mapOf("Authorization" to "Bearer $it") } ?: emptyMap() else emptyMap()

    /** مصدر وسائط لـ ExoPlayer بيحط التوكن على طلبات الـ Worker */
    @androidx.annotation.OptIn(UnstableApi::class)
    fun mediaSourceFactory(context: android.content.Context): DefaultMediaSourceFactory {
        val resolving = ResolvingDataSource.Factory(DefaultDataSource.Factory(context.applicationContext)) { spec ->
            if (isWorkerFile(spec.uri)) {
                val t = current()
                if (t != null) spec.withAdditionalHeaders(mapOf("Authorization" to "Bearer $t")) else spec
            } else spec
        }
        return DefaultMediaSourceFactory(context.applicationContext).setDataSourceFactory(resolving)
    }
}
