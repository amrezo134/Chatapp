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
        // مفاتيح التشفير القديمة (المفتاح الخاص ومفاتيح الجروبات) بتتشفر بمفتاح الـ Keystore أول فتحة
        runCatching { com.creatix.chatapp.util.SecureStore.migrate(com.creatix.chatapp.util.E2ee.p(applicationContext)) }
        // لغة التطبيق (عربي/إنجليزي) لازم تتقرا قبل أي نص يظهر للمستخدم
        com.creatix.chatapp.i18n.I18n.init(applicationContext)
        // اللون المشترك بين الشات والبريد: بنسمع عليه من أول ما التطبيق يفتح
        runCatching {
            com.creatix.chatapp.util.AccentPrefs.load(this)
            com.google.firebase.auth.FirebaseAuth.getInstance().addAuthStateListener { a ->
                if (a.currentUser != null) com.creatix.chatapp.util.AccentPrefs.startSync(this)
            }
            if (com.google.firebase.auth.FirebaseAuth.getInstance().currentUser != null)
                com.creatix.chatapp.util.AccentPrefs.startSync(this)
        }
        try { com.creatix.chatapp.util.AuthToken.init() } catch (_: Exception) { }
        com.creatix.chatapp.data.StickerLibrary.appContext = applicationContext
        com.creatix.chatapp.repository.PresenceRepository.appContext = applicationContext
        // تنضيف كاش الحالات اللي عدّى وقتها (٢٤ ساعة) في كل فتحة
        runCatching { com.creatix.chatapp.util.StatusMediaCache.sweep(this) }
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        // كاش في الذاكرة للأحجام اللي بتتعرض على الشاشة، وكاش على القرص عشان السكرول ما ينزّلش تاني
        .memoryCache {
            coil.memory.MemoryCache.Builder(this)
                .maxSizePercent(0.25)
                .build()
        }
        .diskCache {
            coil.disk.DiskCache.Builder()
                .directory(cacheDir.resolve("image_cache"))
                // ميزانية ثابتة بدل نسبة من القرص: الصور تفضل محفوظة لحد ما المساحة تحتاجها
                .maxSizeBytes(300L * 1024 * 1024)
                .build()
        }
        // من غير ده Coil بيحترم Cache-Control اللي جاي من السيرفر (max-age=ساعة)،
        // فالصور كانت بتترمي بعد ساعة وبتنزل تاني. الاستثناء الوحيد هو صور «مرة واحدة»
        // ودي بتتظبط في طلبها نفسه بـ CachePolicy.DISABLED.
        .respectCacheHeaders(false)
        .components {
            if (Build.VERSION.SDK_INT >= 28) add(ImageDecoderDecoder.Factory()) else add(GifDecoder.Factory())
        }
        // صور "مرة واحدة" (وأي ملف لما السيرفر يطلب تسجيل دخول) محتاجة توكن الدخول مع الطلب
        .okHttpClient {
            // network interceptor (مش application interceptor): بيتنفّذ على كل قفزة شبكة،
            // فلو حصل redirect لهوست تاني التوكن مبيتحطش عليه
            okhttp3.OkHttpClient.Builder().addNetworkInterceptor { chain ->
                val req = chain.request()
                if (com.creatix.chatapp.util.AuthToken.isApprovedMediaUrl(req.url.scheme, req.url.host, req.url.port, req.url.encodedPath)) {
                    val tok = com.creatix.chatapp.util.AuthToken.current()
                    if (tok != null) return@addNetworkInterceptor chain.proceed(req.newBuilder().header("Authorization", "Bearer $tok").build())
                }
                chain.proceed(req)
            }.build()
        }
        .build()
}
