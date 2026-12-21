package com.creatix.chatapp

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.creatix.chatapp.ui.screens.EMode
import com.creatix.chatapp.ui.screens.StatusEntryRow
import com.creatix.chatapp.ui.screens.VideoEditorChrome
import com.creatix.chatapp.ui.theme.ChatAppTheme
import com.creatix.chatapp.ui.theme.OnDark
import com.creatix.chatapp.ui.theme.OnDarkMuted
import com.creatix.chatapp.ui.theme.ScrimBlack
import org.junit.Rule
import org.junit.Test

/**
 * رندر محرر فيديو الحالة: شريط الأدوات، وشريط القص، وأدوات الرسم/النص، وحالة التجهيز.
 * المعاينة هنا صورة ثابتة (مش مشغل فيديو) عشان الرندر يشتغل من غير جهاز.
 */
class VideoStatusShotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(locale = shotLocale()),
        showSystemUi = false
    )

    @Test
    fun statusEntryButtons() = paparazzi.snapshot(name = "status-entry") {
        ChatAppTheme(darkTheme = false) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().padding(16.dp)) {
                    Text("الحالات", fontSize = 22.sp)
                    androidx.compose.foundation.layout.Spacer(Modifier.height(10.dp))
                    StatusEntryRow(enabled = true, onText = {}, onImage = {}, onVideo = {}, onRecord = {})
                    androidx.compose.foundation.layout.Spacer(Modifier.height(10.dp))
                    Text("الحالة بتختفي بعد 24 ساعة وأصحابك بس بيشوفوها.", fontSize = 12.sp)
                }
            }
        }
    }

    @Test
    fun videoEditorDrawMode() = shot("video-editor-draw")

    @Test
    fun videoEditorTextMode() = shot("video-editor-text", mode = EMode.TEXT)

    @Test
    fun videoEditorPreparing() = shot("video-editor-preparing", busy = true, error = "مش قادر أجهّز الفيديو. جرب فيديو أقصر.")

    private fun shot(name: String, mode: EMode = EMode.DRAW, busy: Boolean = false, error: String? = null) {
        paparazzi.snapshot(name = name) {
            ChatAppTheme(darkTheme = true) {
                Surface(Modifier.fillMaxSize(), color = ScrimBlack) {
                    VideoEditorChrome(
                        preview = { m ->
                            Box(m.clip(RoundedCornerShape(10.dp)).background(Color(0xFF232A31)), contentAlignment = Alignment.Center) {
                                Box(Modifier.width(160.dp).height(240.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF3A4550)))
                                // نص محروق على الفيديو زي ما بيتحرق فعلاً
                                Text("نص على الفيديو", color = OnDark, fontSize = 18.sp)
                            }
                        },
                        trimBar = { FakeTrimBar() },
                        mode = mode,
                        color = 0xFFE53935.toInt(),
                        thick = 0.012f,
                        canUndo = true,
                        busy = busy,
                        error = error,
                        clipLabel = "من 0:00 لـ 0:18 (0:18)",
                        onCancel = {},
                        onUndo = {},
                        onRedo = {},
                        onSave = {},
                        onDraw = {},
                        onText = {},
                        onClear = {},
                        onColor = {},
                        onThick = {}
                    )
                }
            }
        }
    }

    /** شريط القص بشكل تقريبي: لقطات + مقبضين، بدل ما نقرا فيديو حقيقي في الرندر */
    @Composable
    private fun FakeTrimBar() {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp).height(64.dp)
                .clip(RoundedCornerShape(8.dp)).background(Color.DarkGray)
        ) {
            repeat(8) { i ->
                Box(
                    Modifier.weight(1f).fillMaxHeight()
                        .background(if (i in 1..6) Color(0xFF3A4550) else Color(0xFF14181C))
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(4.dp).background(com.creatix.chatapp.ui.theme.AccentGreen))
            Text("مقبض القص", color = OnDarkMuted, fontSize = 10.sp)
        }
    }
}
