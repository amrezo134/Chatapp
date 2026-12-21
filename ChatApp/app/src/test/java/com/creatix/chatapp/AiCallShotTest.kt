package com.creatix.chatapp

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.creatix.chatapp.ui.screens.AiCallContent
import com.creatix.chatapp.ui.theme.ChatAppTheme
import org.junit.Rule
import org.junit.Test

/**
 * شاشة مكالمة المساعد الذكي: وضع الودن (الافتراضي) ووضع السماعة، في الداكن والفاتح.
 */
class AiCallShotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(locale = shotLocale()),
        showSystemUi = false
    )

    @Test
    fun callEarpieceDark() = shot("ai-call-earpiece-dark", speakerOn = false, dark = true)

    @Test
    fun callSpeakerDark() = shot("ai-call-speaker-dark", speakerOn = true, dark = true)

    @Test
    fun callEarpieceLight() = shot("ai-call-earpiece-light", speakerOn = false, dark = false)

    private fun shot(name: String, speakerOn: Boolean, dark: Boolean) {
        paparazzi.snapshot(name = name) {
            ChatAppTheme(darkTheme = dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    AiCallContent(
                        phase = "اتكلم... سامعك",
                        reply = "أهلاً يا عمرو، أنا سامعك كويس. تحب نكمل من امبارح؟",
                        problem = "",
                        speakerOn = speakerOn,
                        onToggleSpeaker = {},
                        onEnd = {}
                    )
                }
            }
        }
    }
}
