package com.creatix.chatapp

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.creatix.chatapp.ui.components.EditorTopBar
import com.creatix.chatapp.ui.components.TextColorRow
import com.creatix.chatapp.ui.theme.ChatAppTheme
import com.creatix.chatapp.ui.theme.ScrimBlack
import org.junit.Rule
import org.junit.Test

/**
 * شريط محرر الصور وألوان النص على خلفية المحرر الغامقة.
 * الغرض من الرندر ده إنه يثبت إن أيقونات تراجع/إعادة/حفظ بتبان على الخلفية الغامقة.
 */
class EditorChromeShotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(locale = shotLocale()),
        showSystemUi = false
    )

    private val palette = listOf(
        0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFFE53935.toInt(), 0xFFFFB300.toInt(),
        0xFF43A047.toInt(), 0xFF1E88E5.toInt(), 0xFF8E24AA.toInt()
    )

    @Test
    fun editorChromeDarkTheme() = shot("editor-chrome-dark")

    @Test
    fun editorChromeLightTheme() = shot("editor-chrome-light")

    private fun shot(name: String) {
        paparazzi.snapshot(name = name) {
            ChatAppTheme(darkTheme = true) {
                Surface(Modifier.fillMaxSize(), color = ScrimBlack) {
                    Panel()
                }
            }
        }
    }

    @Composable
    private fun Panel() {
        Column(Modifier.fillMaxSize().padding(6.dp)) {
            EditorTopBar(onCancel = {}, onUndo = {}, onRedo = {}, onSave = {})
            Spacer(Modifier.height(8.dp))
            EditorTopBar(onCancel = {}, onUndo = {}, onRedo = {}, onSave = {}, allowOnce = true, once = true)
            Spacer(Modifier.height(8.dp))
            TextColorRow(palette = palette, selected = 0xFFE53935.toInt(), onPick = {})
        }
    }
}
