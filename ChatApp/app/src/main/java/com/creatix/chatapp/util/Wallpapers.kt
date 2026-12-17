package com.creatix.chatapp.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import java.io.File

/**
 * خلفيات الشات: صورة من معرض المستخدم، لكل شات لوحده أو كإعداد عام.
 * مفيش صورة = النمط المرسوم الافتراضي (أو لون من الألوان القديمة).
 *
 * لكل شات:
 *  - مفيش قيمة            = بيمشي على الإعداد العام
 *  - "none"               = النمط الافتراضي مهما كان الإعداد العام
 *  - اسم ملف              = صورة خاصة بالشات
 */
object Wallpapers {

    private const val PREFS = "wallpapers"
    private const val GLOBAL = "global"
    private const val NONE = "none"

    /** بيتزود مع كل تغيير عشان الشاشات اللي فاتحة تترسم تاني */
    var version by mutableIntStateOf(0)
        private set

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun dir(c: Context): File = File(c.filesDir, "wallpapers").apply { if (!exists()) mkdirs() }

    /** الصورة اللي المفروض تتعرض للشات ده، أو null يعني نمط/لون */
    fun fileFor(c: Context, chatKey: String?): File? {
        if (chatKey != null) {
            val per = prefs(c).getString("k:$chatKey", null)
            if (per == NONE) return null
            if (per != null) {
                val f = File(dir(c), per)
                if (f.exists()) return f
            }
        }
        val g = prefs(c).getString(GLOBAL, null) ?: return null
        val f = File(dir(c), g)
        return if (f.exists()) f else null
    }

    fun hasGlobal(c: Context): Boolean {
        val g = prefs(c).getString(GLOBAL, null) ?: return false
        return File(dir(c), g).exists()
    }

    fun chatMode(c: Context, chatKey: String): String =
        prefs(c).getString("k:$chatKey", null) ?: "inherit"

    fun setGlobal(c: Context, uri: Uri): Boolean = save(c, GLOBAL, uri)

    /** رجّع الإعداد العام للنمط الافتراضي */
    fun clearGlobal(c: Context) {
        prefs(c).edit().remove(GLOBAL).apply()
        version++
    }

    fun setChat(c: Context, chatKey: String, uri: Uri): Boolean = save(c, "k:$chatKey", uri)

    /** الشات يمشي على الإعداد العام */
    fun followGlobal(c: Context, chatKey: String) {
        prefs(c).edit().remove("k:$chatKey").apply()
        version++
    }

    /** الشات يبقى على النمط الافتراضي مهما كان الإعداد العام */
    fun chatDefaultPattern(c: Context, chatKey: String) {
        prefs(c).edit().putString("k:$chatKey", NONE).apply()
        version++
    }

    private fun save(c: Context, key: String, uri: Uri): Boolean {
        return try {
        val input = c.contentResolver.openInputStream(uri) ?: return false
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        input.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1440) sample *= 2
        val bmp = c.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return false
        val name = "wp_" + System.currentTimeMillis() + ".jpg"
        val out = File(dir(c), name)
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        val old = prefs(c).getString(key, null)
        prefs(c).edit().putString(key, name).apply()
        // امسح الصورة القديمة بتاعة نفس المفتاح لو مفيش حد تاني بيستخدمها
        if (old != null && old != NONE && old != name) {
            val usedElsewhere = prefs(c).all.values.any { it == old }
            if (!usedElsewhere) File(dir(c), old).delete()
        }
        version++
        true
    } catch (e: Exception) {
        false
    }
    }
}
