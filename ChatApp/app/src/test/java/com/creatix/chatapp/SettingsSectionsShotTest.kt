package com.creatix.chatapp

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.creatix.chatapp.ui.screens.AppearanceCard
import com.creatix.chatapp.ui.screens.NotificationSwitchRows
import com.creatix.chatapp.ui.screens.ProfileAccountRows
import com.creatix.chatapp.ui.theme.ChatAppTheme
import org.junit.Rule
import org.junit.Test

/**
 * الإعدادات بعد ما الشكل اتفصل عن الإشعارات: قسم المظهر لوحده، والإشعارات من غير أي حاجة عن الشكل،
 * وصفوف الحساب اللي فيها صف المظهر. بتترسم في الثيمين.
 */
class SettingsSectionsShotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(locale = "ar-rEG"),
        showSystemUi = false
    )

    @Test
    fun appearanceLight() = shot("settings-appearance-light", false) { AppearanceCard() }

    @Test
    fun appearanceDark() = shot("settings-appearance-dark", true) { AppearanceCard() }

    @Test
    fun notificationsLight() = shot("settings-notifications-light", false) { Switches() }

    @Test
    fun notificationsDark() = shot("settings-notifications-dark", true) { Switches() }

    @Test
    fun accountRowsLight() = shot("settings-account-rows-light", false) {
        ProfileAccountRows(themeLabel = "داكن", onRow = {})
    }

    @Test
    fun accountRowsDark() = shot("settings-account-rows-dark", true) {
        ProfileAccountRows(themeLabel = "داكن", onRow = {})
    }

    @Composable
    private fun Switches() {
        NotificationSwitchRows(
            msgOn = true, onMsg = {},
            grpOn = true, onGrp = {},
            hide = false, onHide = {}
        )
    }

    private fun shot(name: String, dark: Boolean, content: @Composable () -> Unit) {
        paparazzi.snapshot(name = name) {
            ChatAppTheme(darkTheme = dark) {
                Surface(Modifier.fillMaxSize().padding(12.dp), color = MaterialTheme.colorScheme.background) {
                    Column { content() }
                }
            }
        }
    }
}
