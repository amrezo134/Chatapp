package com.creatix.chatapp

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.creatix.chatapp.call.CallManager
import com.creatix.chatapp.ui.theme.ChatAppTheme
import org.junit.Rule
import org.junit.Test

/**
 * شاشة المكالمة الجماعية: صورة بفيها مكان (الزرار ظاهر) وصورة كاملة (الزرار مخفي)،
 * عشان نتأكد إن السقف ٦ بيتطبق في الشكل نفسه، وإن الأزرار ما بتلمسش آخر مربع.
 */
class CallGridShotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(locale = "ar-rEG"),
        showSystemUi = false
    )

    @Test
    fun roomForOneMore() = shot("call-grid-room", 4)

    @Test
    fun callIsFull() = shot("call-grid-full", 5)

    private fun shot(name: String, others: Int) {
        val participants = (1..others).associate { i ->
            "u$i" to CallManager.Participant(uid = "u$i", name = "عضو $i", muted = i == 2)
        }
        val state = CallManager.CallState(
            phase = CallManager.Phase.CONNECTED,
            channel = "call_test",
            callId = "gtest",
            group = true,
            video = true,
            incoming = false,
            speaker = true,
            participants = participants,
            startedAt = System.currentTimeMillis() - 90_000
        )
        // نفس القرار اللي الشاشة بتاخده، مش قرار مكتوب في الاختبار
        val canAdd = CallManager.canAddParticipant(state)
        paparazzi.snapshot(name = name) {
            ChatAppTheme(darkTheme = true) {
                com.creatix.chatapp.call.CallScreen(
                    state = state,
                    onAccept = {},
                    onDecline = {},
                    onToggleVideo = {},
                    onEnd = {},
                    onAddParticipant = if (canAdd) ({}) else null
                )
            }
        }
    }
}
