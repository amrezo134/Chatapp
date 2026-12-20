package com.creatix.chatapp.util

import android.net.Uri
import android.os.Looper
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import java.io.File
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
     * هل ده ملف على الـ Worker بتاعنا بالظبط؟ البروتوكول https، والهوست بالظبط بتاعنا (مش أي حاجة
     * بتنتهي بـ workers.dev)، والمنفذ الافتراضي (443 أو مش مذكور)، والمسار /file/.
     * التوكن بيتحط على الطلبات دي بس، فأي رابط جاي من بيانات (زي videoUrl) على أوريجين تاني مبياخدش توكن.
     */
    fun isApprovedMediaUrl(scheme: String?, host: String?, port: Int, path: String?): Boolean =
        scheme != null && scheme.equals("https", ignoreCase = true) &&
            host != null && host.equals(com.creatix.chatapp.config.AppConfig.WORKER_HOST, ignoreCase = true) &&
            (port == -1 || port == 443) &&
            path != null && path.startsWith("/file/")

    fun isWorkerFile(host: String?, path: String?) = isApprovedMediaUrl("https", host, 443, path)
    fun isWorkerFile(uri: Uri) = isApprovedMediaUrl(uri.scheme, uri.host, uri.port, uri.path)
    fun isWorkerFile(url: String) = try { isWorkerFile(Uri.parse(url)) } catch (e: Exception) { false }

    fun headersFor(url: String): Map<String, String> =
        if (isWorkerFile(url)) current()?.let { mapOf("Authorization" to "Bearer $it") } ?: emptyMap() else emptyMap()

    /**
     * مصدر وسائط لـ ExoPlayer: ملفات الـ Worker بتتفتح على OkHttp (مكتبة Media3 الرسمية) من غير redirect
     * ومعاها التوكن، وأي رابط تاني بيفضل على النقل العادي من غير أي توكن (شوف [RoutingMediaDataSource]).
     */
    /** كاش الفيديو والصوت على القرص: الفيديو والستيكر المتحرك والرسايل الصوتية بتتحفظ أول مرة وبتتفرج بعدها أوفلاين */
    @Volatile private var mediaCache: SimpleCache? = null

    /** كاش الفيديو/الصوت الحالي (لو اتفتح) — بيستخدمه [MediaCache] لما يمسح ملف حالة انتهت */
    fun cachedMedia(): SimpleCache? = mediaCache

    @androidx.annotation.OptIn(UnstableApi::class)
    fun mediaSourceFactory(context: android.content.Context): DefaultMediaSourceFactory {
        val app = context.applicationContext
        val cache = mediaCache ?: SimpleCache(
            File(app.cacheDir, "media_cache"),
            LeastRecentlyUsedCacheEvictor(300L * 1024 * 1024),
            StandaloneDatabaseProvider(app)
        ).also { mediaCache = it }
        val cached = CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(AuthorizedMediaSources.factory(app))
            // لو الكاش بايظ ما نمنعش التشغيل: نكمّل من الشبكة
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        return DefaultMediaSourceFactory(app).setDataSourceFactory(cached)
    }
}
