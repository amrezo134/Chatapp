package com.creatix.chatapp.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import com.creatix.chatapp.R
import com.creatix.chatapp.util.LookPrefs

/**
 * خلفية الشات: لون الخلفية المختار، وفوقه النمط المرسوم لو الاختيار هو "نمط" (الافتراضي).
 * النمط من أيقونات التطبيق نفسها، بلون خفيف جدًا عشان الفقاعات تفضل واضحة.
 */
@Composable
fun ChatWallpaper(modifier: Modifier = Modifier, chatKey: String? = null) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // بنقرا النسخة عشان أي تغيير في الخلفية يرسم الشاشة تاني
    val v = com.creatix.chatapp.util.Wallpapers.version
    val img = androidx.compose.runtime.remember(chatKey, v) { com.creatix.chatapp.util.Wallpapers.fileFor(ctx, chatKey) }
    val base = chatWallpaperColor(MaterialTheme.colorScheme.background)
    Box(modifier.fillMaxSize().background(base)) {
        if (img != null) {
            coil.compose.AsyncImage(
                model = img,
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            // طبقة خفيفة فوق الصورة عشان الفقاعات تفضل مقروءة
            Box(Modifier.fillMaxSize().background(base.copy(alpha = if (appIsDark()) 0.18f else 0.12f)))
        } else if (LookPrefs.wallpaper == 0) {
            ChatPatternLayer(Modifier.fillMaxSize())
        }
    }
}

/** أيقونات النمط، من مجموعة الأيقونات المرسومة بتاعتنا */
private val GLYPH_IDS = intArrayOf(
    R.drawable.ic_app_chat, R.drawable.ic_app_send, R.drawable.ic_app_star, R.drawable.ic_app_sparkle,
    R.drawable.ic_app_phone, R.drawable.ic_app_camera, R.drawable.ic_app_pin, R.drawable.ic_app_clock,
    R.drawable.ic_app_emoji, R.drawable.ic_app_image, R.drawable.ic_app_mic, R.drawable.ic_app_play,
    R.drawable.ic_app_moon, R.drawable.ic_app_shield, R.drawable.ic_app_user, R.drawable.ic_app_folder,
    R.drawable.ic_app_pencil, R.drawable.ic_app_bell
)

private class Glyph(val icon: Int, val x: Float, val y: Float, val size: Float, val rot: Float)

/**
 * أماكن ثابتة مش عشوائية: صفوف مائلة بخفة، والأحجام بتتبدل كبير/صغير،
 * عشان الشكل يبان مقصود وهادي مش رشة عشوائية.
 */
private val PLACEMENTS = listOf(
    Glyph(0, 0.12f, 0.055f, 0.105f, -12f),
    Glyph(2, 0.45f, 0.045f, 0.070f, 18f),
    Glyph(1, 0.79f, 0.065f, 0.120f, 8f),
    Glyph(6, 0.27f, 0.175f, 0.080f, -22f),
    Glyph(4, 0.62f, 0.165f, 0.090f, 14f),
    Glyph(3, 0.90f, 0.185f, 0.060f, -8f),
    Glyph(5, 0.08f, 0.295f, 0.070f, 25f),
    Glyph(0, 0.41f, 0.285f, 0.110f, -15f),
    Glyph(7, 0.73f, 0.305f, 0.080f, 10f),
    Glyph(8, 0.22f, 0.415f, 0.090f, 6f),
    Glyph(9, 0.56f, 0.405f, 0.070f, -20f),
    Glyph(10, 0.87f, 0.425f, 0.080f, 16f),
    Glyph(11, 0.10f, 0.535f, 0.090f, -10f),
    Glyph(12, 0.45f, 0.525f, 0.070f, 20f),
    Glyph(13, 0.77f, 0.545f, 0.080f, -6f),
    Glyph(14, 0.28f, 0.655f, 0.080f, 12f),
    Glyph(15, 0.61f, 0.645f, 0.090f, -18f),
    Glyph(16, 0.90f, 0.665f, 0.070f, 8f),
    Glyph(17, 0.14f, 0.775f, 0.080f, -14f),
    Glyph(1, 0.48f, 0.765f, 0.100f, 22f),
    Glyph(2, 0.80f, 0.785f, 0.070f, -10f),
    Glyph(0, 0.32f, 0.895f, 0.090f, 16f),
    Glyph(3, 0.68f, 0.885f, 0.080f, -12f)
)

@Composable
fun ChatPatternLayer(modifier: Modifier = Modifier, dark: Boolean = appIsDark()) {
    val tint = if (dark) Color.White else Color.Black
    val ink = if (dark) 0.055f else 0.040f
    val painters = ArrayList<Painter>(GLYPH_IDS.size)
    for (id in GLYPH_IDS) painters.add(rememberVectorPainter(id))
    Canvas(modifier) {
        val w = size.width
        for (g in PLACEMENTS) {
            val painter = painters.getOrNull(g.icon) ?: continue
            val s = w * g.size
            val left = g.x * w - s / 2f
            val top = g.y * size.height - s / 2f
            withTransform({
                translate(left, top)
                rotate(g.rot, Offset(s / 2f, s / 2f))
            }) {
                with(painter) {
                    draw(Size(s, s), alpha = ink, colorFilter = ColorFilter.tint(tint))
                }
            }
        }
    }
}
