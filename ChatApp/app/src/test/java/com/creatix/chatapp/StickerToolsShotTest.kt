package com.creatix.chatapp

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.creatix.chatapp.ui.screens.StickerToolsRow
import com.creatix.chatapp.ui.theme.ChatAppTheme
import org.junit.Rule
import org.junit.Test

/**
 * أدوات الملصق: قص الخلفية، والتعديل بمحرر الصور، واسترجاع الأصل.
 * بتترسم على شاشة ضيقة (٣٦٠ نقطة) عشان نتأكد إن الأزرار ما بتتقصش.
 */
class StickerToolsShotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(locale = shotLocale()),
        showSystemUi = false
    )

    @Test
    fun stickerToolsDark() = shot("sticker-tools-dark", dark = true)

    @Test
    fun stickerToolsLight() = shot("sticker-tools-light", dark = false)

    private fun shot(name: String, dark: Boolean) {
        paparazzi.snapshot(name = name) {
            ChatAppTheme(darkTheme = dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Panel()
                }
            }
        }
    }

    @Composable
    private fun Panel() {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Text("ملصق جديد", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(10.dp))
            Surface(
                modifier = Modifier.fillMaxWidth().height(220.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
            ) {}
            Spacer(Modifier.height(10.dp))
            StickerToolsRow(
                enabled = true,
                canRestore = true,
                onCutout = {},
                onEdit = {},
                onRestore = {}
            )
            Spacer(Modifier.height(10.dp))
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
                Text("الأزرار: قص الخلفية، كتابة / رسم / قص، استرجاع الأصل", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
