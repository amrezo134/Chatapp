package com.creatix.chatapp

import android.app.Application
import android.os.Build
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder

/** بيخلي صور GIF تتحرك في كل التطبيق */
class ChatApplication : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        com.creatix.chatapp.util.E2ee.appContext = applicationContext
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .components {
            if (Build.VERSION.SDK_INT >= 28) add(ImageDecoderDecoder.Factory()) else add(GifDecoder.Factory())
        }
        // صور "مرة واحدة" (وأي ملف لما السيرفر يطلب تسجيل دخول) محتاجة توكن الدخول مع الطلب
        .okHttpClient {
            okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
                val req = chain.request()
                if (req.url.host.endsWith("workers.dev") && req.url.encodedPath.startsWith("/file/")) {
                    val tok = try {
                        val u = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser
                        if (u != null) com.google.android.gms.tasks.Tasks.await(u.getIdToken(false), 10, java.util.concurrent.TimeUnit.SECONDS).token else null
                    } catch (e: Exception) { null }
                    if (tok != null) return@addInterceptor chain.proceed(req.newBuilder().header("Authorization", "Bearer $tok").build())
                }
                chain.proceed(req)
            }.build()
        }
        .build()
}
