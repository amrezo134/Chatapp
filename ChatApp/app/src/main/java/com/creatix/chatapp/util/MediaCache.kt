package com.creatix.chatapp.util

import android.content.Context
import coil.Coil
import java.io.File

/**
 * كاش الوسائط على التليفون: صور (Coil) وفيديو/صوت (Media3).
 *
 * - [forget] بيمسح نسخة ملف واحد من الكاشين مع بعض. بيتنادى لما حاجة المفروض تختفي
 *   (حالة عدّى عليها ٢٤ ساعة مثلًا) عشان ما نفضلش محتفظين بحاجة المفروض راحت.
 * - صور «مرة واحدة» مش بتتحفظ من الأصل، فمفيش حاجة تتشال هنا.
 */
object MediaCache {

    /** بيمسح الملف من كاش الصور وكاش الفيديو/الصوت */
    fun forget(context: Context, urls: Collection<String>) {
        val app = context.applicationContext
        val imageCache = runCatching { Coil.imageLoader(app).diskCache }.getOrNull()
        val mediaCache = runCatching { AuthToken.cachedMedia() }.getOrNull()
        urls.filter { it.isNotBlank() }.forEach { url ->
            runCatching { imageCache?.remove(url) }
            runCatching { mediaCache?.removeResource(url) }
        }
    }
}

/**
 * وسائط الحالات: بنسجّل كل ملف حالة شفناه مع وقت انتهاء الحالة (٢٤ ساعة من نشرها)،
 * وأول ما الوقت يعدّي بنمسح الملف من الكاش. كده الحالة بتختفي من التليفون زي ما بتختفي من السيرفر.
 */
object StatusMediaCache {
    private const val PREF = "status_media"
    private const val DAY_MS = 24L * 60 * 60 * 1000

    private fun p(c: Context) = c.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    /** بيسجّل ملفات حالة مع وقت انتهائها (at = وقت النشر) */
    fun remember(context: Context, urls: Collection<String>, publishedAt: Long) {
        val expires = publishedAt + DAY_MS
        if (expires <= System.currentTimeMillis()) return
        val e = p(context).edit()
        urls.filter { it.isNotBlank() }.forEach { e.putLong(it, expires) }
        e.apply()
    }

    /** بيمسح أي ملف حالة عدّى وقته من الكاش ومن السجل */
    fun sweep(context: Context) {
        val prefs = p(context)
        val now = System.currentTimeMillis()
        val expired = prefs.all.filterValues { (it as? Long ?: 0L) in 1 until now }.keys.toList()
        if (expired.isEmpty()) return
        MediaCache.forget(context, expired)
        val e = prefs.edit()
        expired.forEach { e.remove(it) }
        e.apply()
    }

    /** وقت انتهاء حالة مسجّلة (أو صفر) */
    fun expiryOf(context: Context, url: String): Long = p(context).getLong(url, 0L)

    /** تنضيف كامل — بيستخدم لما المستخدم يمسح بياناته */
    fun clear(context: Context) {
        val prefs = p(context)
        val urls = prefs.all.keys.toList()
        MediaCache.forget(context, urls)
        prefs.edit().clear().apply()
    }
}
