package com.creatix.chatapp

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.creatix.chatapp.data.ChatUser
import com.creatix.chatapp.ui.screens.ChatHeaderTitle
import com.creatix.chatapp.ui.screens.ContactProfileContent
import com.creatix.chatapp.ui.screens.MediaEntry
import com.creatix.chatapp.ui.theme.ChatAppTheme
import org.junit.Rule
import org.junit.Test

/**
 * هيدر المحادثة (اسم بس، وسطر "بيكتب دلوقتي" وقت الكتابة فقط) وبروفايل جهة الاتصال.
 * المستخدم في الرندر عنده بايو مكتوب، عشان يبان إن البايو مابقاش في الهيدر.
 */
class ChatHeaderShotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(locale = shotLocale()),
        showSystemUi = false
    )

    private val user = ChatUser(
        uid = "u1",
        displayName = "أحمد سمير",
        bio = "بشتغل في التصميم، ومش برد على طول",
        online = true,
        lastSeen = System.currentTimeMillis() - 3_600_000L
    )

    @Test
    fun headerDark() = shot("chat-header-dark", dark = true) { HeaderBlock() }

    @Test
    fun headerLight() = shot("chat-header-light", dark = false) { HeaderBlock() }

    @Test
    fun profileDark() = shot("contact-profile-dark", dark = true) {
        ContactProfileContent(
            user = user,
            lastSeenText = "متصل الآن",
            media = listOf(
                MediaEntry("image", "", "a.jpg", ""),
                MediaEntry("image", "", "b.jpg", ""),
                MediaEntry("video", "", "c.mp4", "")
            ),
            muted = false,
            onToggleMute = {},
            onOpenAllMedia = {},
            onMessage = {},
            onCall = {},
            onVideoCall = {},
            onSearch = {},
            onClearChat = {},
            onBlock = {},
            onReport = {},
            onBack = {}
        )
    }

    @Test
    fun profileLight() = shot("contact-profile-light", dark = false) {
        ContactProfileContent(
            user = user,
            lastSeenText = "متصل الآن",
            media = listOf(
                MediaEntry("image", "", "a.jpg", ""),
                MediaEntry("image", "", "b.jpg", ""),
                MediaEntry("video", "", "c.mp4", "")
            ),
            muted = false,
            onToggleMute = {},
            onOpenAllMedia = {},
            onMessage = {},
            onCall = {},
            onVideoCall = {},
            onSearch = {},
            onClearChat = {},
            onBlock = {},
            onReport = {},
            onBack = {}
        )
    }

    @Composable
    private fun HeaderBlock() {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            ChatHeaderTitle(user = user, typing = false, lastSeenText = "متصل الآن", onOpenProfile = {}, onOpenPhoto = {})
            Spacer(Modifier.height(14.dp))
            ChatHeaderTitle(user = user, typing = true, lastSeenText = "متصل الآن", onOpenProfile = {}, onOpenPhoto = {})
        }
    }

    private fun shot(name: String, dark: Boolean, content: @Composable () -> Unit) {
        paparazzi.snapshot(name = name) {
            ChatAppTheme(darkTheme = dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    content()
                }
            }
        }
    }
}
