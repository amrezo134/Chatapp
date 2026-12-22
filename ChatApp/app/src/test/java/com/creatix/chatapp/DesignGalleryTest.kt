package com.creatix.chatapp

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.creatix.chatapp.ui.screens.WhatsNewOverlay
import com.creatix.chatapp.ui.theme.AccentGreen
import com.creatix.chatapp.ui.theme.ChatAppSentBubbleGradient
import com.creatix.chatapp.ui.theme.ChatAppTheme
import com.creatix.chatapp.ui.theme.OnAccent
import com.creatix.chatapp.ui.theme.bubbleReceived
import com.creatix.chatapp.ui.theme.onReceivedBubble
import com.creatix.chatapp.ui.theme.onSentBubble
import org.junit.Rule
import org.junit.Test

/**
 * صور للتصميم من غير تليفون: بترسم مكونات التطبيق الحقيقية (نفس التوكنز والأشكال)
 * في الوضعين الفاتح والداكن.
 */
class DesignGalleryTest {

    @get:Rule
    // لغة عربية عشان الرسم يطلع من اليمين للشمال زي التطبيق بالظبط
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(locale = shotLocale()),
        showSystemUi = false
    )

    private val icons = listOf(
        R.drawable.ic_app_arrow, R.drawable.ic_app_attach, R.drawable.ic_app_back, R.drawable.ic_app_bell,
        R.drawable.ic_app_bell_off, R.drawable.ic_app_brush, R.drawable.ic_app_camera, R.drawable.ic_app_chat,
        R.drawable.ic_app_check, R.drawable.ic_app_close, R.drawable.ic_app_clock, R.drawable.ic_app_copy,
        R.drawable.ic_app_crop, R.drawable.ic_app_download, R.drawable.ic_app_emoji, R.drawable.ic_app_folder,
        R.drawable.ic_app_fwd, R.drawable.ic_app_grid, R.drawable.ic_app_hourglass, R.drawable.ic_app_image,
        R.drawable.ic_app_lock, R.drawable.ic_app_mic, R.drawable.ic_app_moon, R.drawable.ic_app_more,
        R.drawable.ic_app_mute, R.drawable.ic_app_pause, R.drawable.ic_app_pencil, R.drawable.ic_app_phone,
        R.drawable.ic_app_pin, R.drawable.ic_app_play, R.drawable.ic_app_plus, R.drawable.ic_app_reply,
        R.drawable.ic_app_rotate, R.drawable.ic_app_search, R.drawable.ic_app_send, R.drawable.ic_app_settings,
        R.drawable.ic_app_shield, R.drawable.ic_app_sliders, R.drawable.ic_app_sparkle, R.drawable.ic_app_star,
        R.drawable.ic_app_stop, R.drawable.ic_app_switchcam, R.drawable.ic_app_text, R.drawable.ic_app_trash,
        R.drawable.ic_app_undo, R.drawable.ic_app_user, R.drawable.ic_app_video, R.drawable.ic_app_volume
    )

    @Test
    fun whatsNewLight() = render(false, "whats-new-light") {
        WhatsNewOverlay(onDismiss = {})
    }

    @Test
    fun whatsNewDark() = render(true, "whats-new-dark") {
        WhatsNewOverlay(onDismiss = {})
    }

    @Test
    fun wallpaperLight() = render(false, "wallpaper-light") { WallpaperPreview(false) }

    @Test
    fun wallpaperDark() = render(true, "wallpaper-dark") { WallpaperPreview(true) }

    @Test
    fun editorChromeDark() = render(true, "editor-chrome-dark") { EditorChromePreview() }

    /** خلفية الشات بالنمط ومعاها فقاعات عشان نشوف القراية واضحة ولا لأ */
    @Composable
    private fun WallpaperPreview(dark: Boolean) {
        Box(Modifier.fillMaxSize()) {
            com.creatix.chatapp.ui.theme.ChatPatternLayer(Modifier.fillMaxSize(), dark = dark)
            Column(
                modifier = Modifier.fillMaxSize().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier.width(210.dp).clip(RoundedCornerShape(16.dp, 16.dp, 16.dp, 6.dp))
                        .background(MaterialTheme.colorScheme.bubbleReceived).padding(10.dp)
                ) {
                    Text("رسالة واردة على الخلفية بالنمط، لازم تفضل واضحة",
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
                }
                Box(
                    modifier = Modifier.width(190.dp).align(Alignment.End)
                        .clip(RoundedCornerShape(16.dp, 16.dp, 6.dp, 16.dp))
                        .background(ChatAppSentBubbleGradient).padding(10.dp)
                ) {
                    Text("ورسالة مني كمان", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSentBubble)
                }
            }
        }
    }

    /** شريط أدوات المحرر زي الموكاب: شريط علوي + صورة + شريط الأدوات + شريط الكتابة */
    @Composable
    private fun EditorChromePreview() {
        Surface(modifier = Modifier.fillMaxSize(), color = com.creatix.chatapp.ui.theme.ScrimBlack) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    com.creatix.chatapp.ui.components.TipIconButton(R.drawable.ic_app_close, "إلغاء", {})
                    Spacer(Modifier.weight(1f))
                    com.creatix.chatapp.ui.components.TipIconButton(R.drawable.ic_app_undo, "تراجع", {})
                    com.creatix.chatapp.ui.components.TipIconButton(R.drawable.ic_app_redo, "إعادة", {})
                    com.creatix.chatapp.ui.components.TipIconButton(R.drawable.ic_app_check, "حفظ", {})
                }
                Box(
                    Modifier.weight(1f).fillMaxWidth().padding(16.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(painterResource(R.drawable.ic_app_image), contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                        modifier = Modifier.size(42.dp))
                }
                com.creatix.chatapp.ui.screens.EditorToolStrip(
                    mode = com.creatix.chatapp.ui.screens.EMode.DRAW,
                    onCrop = {}, onRotate = {}, onAdjust = {}, onDraw = {},
                    onText = {}, onArrow = {}, onEmoji = {}, onSticker = {}
                )
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(painterResource(R.drawable.ic_app_plus), contentDescription = null,
                        tint = com.creatix.chatapp.ui.theme.OnDark, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier.weight(1f).height(46.dp).clip(RoundedCornerShape(23.dp))
                            .background(com.creatix.chatapp.ui.theme.OnDark.copy(alpha = 0.08f))
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text("اكتب تعليق على الصورة...",
                            color = com.creatix.chatapp.ui.theme.OnDark.copy(alpha = 0.55f), fontSize = 14.sp)
                    }
                    Spacer(Modifier.width(10.dp))
                    Box(
                        modifier = Modifier.size(46.dp).clip(RoundedCornerShape(23.dp))
                            .background(AccentGreen),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(painterResource(R.drawable.ic_app_send), contentDescription = null,
                            tint = OnAccent, modifier = Modifier.size(22.dp))
                    }
                }
            }
        }
    }

    @Test
    fun bubblesLight() = render(false, "bubbles-light") { BubbleMatrix() }

    @Test
    fun bubblesDark() = render(true, "bubbles-dark") { BubbleMatrix() }

    /** كل تركيبة فقاعة: واردة/صادرة، عادية/مقتبسة، ومعاها الوقت وحالة القراءة */
    @Composable
    private fun BubbleMatrix() {
        Column(
            modifier = Modifier.fillMaxSize().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("فقاعات الرسايل", fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground)
            BubbleSample("واردة عادية", mine = false, quoted = false)
            BubbleSample("واردة مقتبسة", mine = false, quoted = true)
            BubbleSample("صادرة عادية", mine = true, quoted = false)
            BubbleSample("صادرة مقتبسة", mine = true, quoted = true)
        }
    }

    @Composable
    private fun BubbleSample(label: String, mine: Boolean, quoted: Boolean) {
        val bg = if (mine) ChatAppSentBubbleGradient else SolidColor(MaterialTheme.colorScheme.bubbleReceived)
        val ink = if (mine) MaterialTheme.colorScheme.onSentBubble else MaterialTheme.colorScheme.onReceivedBubble
        val sub = if (mine) MaterialTheme.colorScheme.onSentBubble.copy(alpha = 0.8f)
        else MaterialTheme.colorScheme.onReceivedBubble.copy(alpha = 0.8f)
        val shape = if (mine) RoundedCornerShape(16.dp, 16.dp, 16.dp, 6.dp)
        else RoundedCornerShape(16.dp, 16.dp, 6.dp, 16.dp)
        Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
            Text(label, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(3.dp))
            Column(Modifier.width(250.dp).clip(shape).background(bg).padding(10.dp)) {
                if (quoted) {
                    Box(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                            .background(if (mine) MaterialTheme.colorScheme.onSentBubble.copy(alpha = 0.10f)
                            else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Text("الرسالة اللي بترد عليها", fontSize = 11.sp,
                            color = if (mine) ink.copy(alpha = 0.85f) else MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.height(5.dp))
                }
                Text("ده نص الرسالة، لازم يبان واضح على الفقاعة في الوضعين",
                    fontSize = 13.sp, color = ink)
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("١٢:٤٥", fontSize = 10.sp, color = sub)
                    if (mine) {
                        Spacer(Modifier.width(4.dp))
                        Icon(painterResource(R.drawable.ic_app_check), contentDescription = null,
                            tint = sub, modifier = Modifier.size(12.dp))
                    }
                }
            }
        }
    }

    @Test
    fun profileDark() = render(true, "profile-dark") { ProfilePreview() }

    @Test
    fun profileLight() = render(false, "profile-light") { ProfilePreview() }

    /** حسابي زي الموكاب: شريط علوي + صورة واسم ورقم + بطاقة الصفوف */
    @Composable
    private fun ProfilePreview() {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                com.creatix.chatapp.ui.components.TipIconButton(R.drawable.ic_app_back, "رجوع", {})
                Text("حسابي", fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(start = 8.dp))
                Spacer(Modifier.weight(1f))
                com.creatix.chatapp.ui.components.TipIconButton(R.drawable.ic_app_pencil, "تعديل الملف", {})
            }
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
                com.creatix.chatapp.ui.screens.ProfileIdentity(
                    name = "عمرو مصطفى",
                    phone = "+20 127 494 3513",
                    username = "amro",
                    avatar = {
                        Box(
                            Modifier.size(92.dp).clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("ع", fontSize = 30.sp, fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                )
                Spacer(Modifier.height(18.dp))
                com.creatix.chatapp.ui.screens.ProfileAccountRows(
                    themeLabel = if (com.creatix.chatapp.ui.theme.appIsDark()) "داكن" else "فاتح",
                    onRow = {}
                )
            }
        }
    }

    @Test
    fun galleryLight() = render(false, "components-light") { Gallery() }

    @Test
    fun galleryDark() = render(true, "components-dark") { Gallery() }

    private fun render(dark: Boolean, name: String, content: @Composable () -> Unit) {
        paparazzi.snapshot(name = name) {
            ChatAppTheme(darkTheme = dark) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    content()
                }
            }
        }
    }

    @Composable
    private fun Gallery() {
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("أيقونات مرسومة", fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                icons.chunked(8).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { ic ->
                            Box(
                                modifier = Modifier.size(34.dp).clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(painterResource(ic), contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            Text("فقاعات الرسايل", fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier.width(180.dp).clip(RoundedCornerShape(16.dp, 16.dp, 6.dp, 16.dp))
                        .background(ChatAppSentBubbleGradient).padding(10.dp)
                ) {
                    Text("رسالة مني، أخضر هادي في الفاتح وغامق في الداكن",
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSentBubble)
                }
                Box(
                    modifier = Modifier.width(150.dp).clip(RoundedCornerShape(16.dp, 16.dp, 16.dp, 6.dp))
                        .background(MaterialTheme.colorScheme.bubbleReceived).padding(10.dp)
                ) {
                    Text("ورد الطرف التاني", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
                }
            }

            Text("أزرار وشارات", fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = {},
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = OnAccent)
                ) { Text("زرار أساسي", fontSize = 13.sp) }
                OutlinedButton(onClick = {}, shape = RoundedCornerShape(14.dp)) {
                    Text("زرار تاني", fontSize = 13.sp)
                }
                Box(
                    modifier = Modifier.size(26.dp).clip(RoundedCornerShape(13.dp)).background(AccentGreen),
                    contentAlignment = Alignment.Center
                ) { Text("3", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = OnAccent) }
            }

            Text("مربعات محايدة", fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("أ", "م", "س").forEach { letter ->
                    Box(
                        modifier = Modifier.size(46.dp).clip(RoundedCornerShape(23.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(letter, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.width(4.dp))
                Box(
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                )
            }
        }
    }
}
