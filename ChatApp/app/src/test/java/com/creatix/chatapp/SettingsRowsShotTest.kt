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
import com.creatix.chatapp.ui.components.MailAppSettingRow
import com.creatix.chatapp.ui.components.SplitViewSetting
import com.creatix.chatapp.ui.components.AppCard
import com.creatix.chatapp.ui.theme.ChatAppTheme
import org.junit.Rule
import org.junit.Test

/**
 * إعدادات الإصدار الجديدة: الشاشة المقسومة (العرض بس / العرض والطول)، وصف تطبيق البريد
 * بحالتيه. بتترسم في الثيمين عشان نتأكد إن الكلام مقروء ومافيش حاجة بتتقص.
 */
class SettingsRowsShotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(locale = shotLocale()),
        showSystemUi = false
    )

    @Test
    fun settingsDark() = shot("settings-rows-dark", dark = true)

    @Test
    fun settingsLight() = shot("settings-rows-light", dark = false)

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
            AppCard {
                Column(Modifier.padding(16.dp)) {
                    SplitViewSetting(
                        splitOn = true,
                        orientation = 0,
                        onToggleSplit = {},
                        onOrientation = {}
                    )
                    Spacer(Modifier.height(14.dp))
                    MailAppSettingRow(installed = true, onOpen = {}, onDownload = {})
                    Spacer(Modifier.height(14.dp))
                    MailAppSettingRow(installed = false, onOpen = {}, onDownload = {})
                }
            }
            Spacer(Modifier.height(12.dp))
            AppCard {
                Column(Modifier.padding(16.dp)) {
                    SplitViewSetting(
                        splitOn = true,
                        orientation = 1,
                        onToggleSplit = {},
                        onOrientation = {}
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            AppCard {
                Column(Modifier.padding(16.dp)) {
                    com.creatix.chatapp.ui.components.FullScreenCallSettingRow(
                        supported = true, allowed = false, onOpenSettings = {}
                    )
                    Spacer(Modifier.height(10.dp))
                    com.creatix.chatapp.ui.components.FullScreenCallSettingRow(
                        supported = true, allowed = true, onOpenSettings = {}
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            AppCard {
                Column(Modifier.padding(16.dp)) {
                    SplitViewSetting(
                        splitOn = false,
                        orientation = 1,
                        onToggleSplit = {},
                        onOrientation = {}
                    )
                }
            }
        }
    }
}
