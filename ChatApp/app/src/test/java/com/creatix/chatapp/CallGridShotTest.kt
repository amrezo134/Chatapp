package com.creatix.chatapp

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.creatix.chatapp.call.CallManager
import com.creatix.chatapp.ui.theme.ChatAppTheme
import org.junit.Rule
import org.junit.Test

/**
 * شاشة المكالمة الجماعية: شكل الشبكة مع ٢ و٥ و٦ مشاركين،
 * وشكل زرار "ضيف شخص" وسط الأزرار. الغرض إننا نتأكد إن ٦ بيتظبطوا على الشاشة.
 */
class CallGridShotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(locale = "ar-rEG"),
        showSystemUi = false
    )

    @Test
    fun twoPeople() = shot("call-grid-2", 2)

    @Test
    fun fivePeople() = shot("call-grid-5", 5)

    @Test
    fun sixPeople() = shot("call-grid-6", 6)

    private fun shot(name: String, people: Int) {
        val participants = (1 until people).associate { i ->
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
        paparazzi.snapshot(name = name) {
            ChatAppTheme(darkTheme = true) {
                com.creatix.chatapp.call.CallScreen(
                    state = state,
                    onAccept = {},
                    onDecline = {},
                    onToggleVideo = {},
                    onEnd = {},
                    onAddParticipant = {}
                )
            }
        }
    }
}
