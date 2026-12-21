package com.creatix.chatapp

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.creatix.chatapp.call.CallLog
import com.creatix.chatapp.data.ChatGroup
import com.creatix.chatapp.data.ChatUser
import com.creatix.chatapp.ui.screens.AttachmentMenuContent
import com.creatix.chatapp.ui.screens.CallsContent
import com.creatix.chatapp.ui.screens.PeoplePickerContent
import com.creatix.chatapp.ui.screens.StickerTrayContent
import com.creatix.chatapp.ui.theme.ChatAppTheme
import org.junit.Rule
import org.junit.Test

/**
 * الشيتات اللي بتتفتح فوق الشات: قائمة الإرفاق، قايمة الأشخاص، قايمة المكالمات، صندوق الملصقات.
 * بتترسم في الثيمين لأن الشيت الأبيض هو أكتر حاجة الخطر فيها إن الكلام يبقى باهت.
 */
class SheetsShotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(locale = shotLocale()),
        showSystemUi = false
    )

    private val people = listOf(
        ChatUser(uid = "u1", displayName = "أحمد سيد", email = "ahmed@chat.com", username = "ahmed"),
        ChatUser(uid = "u2", displayName = "منة الله", email = "menna@chat.com", username = "menna"),
        ChatUser(uid = "u3", displayName = "Kareem Adel", email = "kareem@chat.com", username = "kareem")
    )
    private val groups = listOf(
        ChatGroup(id = "g1", name = "الشلة", memberIds = listOf("u1", "u2", "u3"))
    )
    private val calls = listOf(
        CallLog.Entry(peerName = "أحمد سيد", video = false, incoming = true, outcome = "missed", at = 1_800_000_000_000L, durationSec = 0),
        CallLog.Entry(peerName = "منة الله", video = true, incoming = false, outcome = "ended", at = 1_799_000_000_000L, durationSec = 183)
    )

    @Test
    fun attachmentLight() = shot("sheets-attachment-light", false) { AttachmentMenuContent {} }

    @Test
    fun attachmentDark() = shot("sheets-attachment-dark", true) { AttachmentMenuContent {} }

    @Test
    fun peopleLight() = shot("sheets-people-light", false) {
        PeoplePickerContent(
            title = com.creatix.chatapp.i18n.I18n.s(R.string.add_members),
            people = people,
            groups = groups,
            header = com.creatix.chatapp.i18n.I18n.s(R.string.pick_least_one_person),
            searchable = true,
            multiSelect = true,
            confirmLabel = com.creatix.chatapp.i18n.I18n.s(R.string.add),
            preselect = setOf("u2")
        )
    }

    @Test
    fun peopleDark() = shot("sheets-people-dark", true) {
        PeoplePickerContent(
            title = com.creatix.chatapp.i18n.I18n.s(R.string.add_members),
            people = people,
            groups = groups,
            header = com.creatix.chatapp.i18n.I18n.s(R.string.pick_least_one_person),
            searchable = true,
            multiSelect = true,
            confirmLabel = com.creatix.chatapp.i18n.I18n.s(R.string.add),
            preselect = setOf("u2")
        )
    }

    @Test
    fun callsLight() = shot("sheets-calls-light", false) {
        CallsContent(friends = people, recent = calls) { _, _ -> }
    }

    @Test
    fun callsDark() = shot("sheets-calls-dark", true) {
        CallsContent(friends = people, recent = calls) { _, _ -> }
    }

    @Test
    fun stickerTrayLight() = shot("sheets-sticker-light", false) {
        StickerTrayContent(stickers = emptyList(), favs = emptySet(), onPick = {}, onLongClick = {}, onOpenLibrary = {}, onNew = {}, onClose = {})
    }

    @Test
    fun stickerTrayDark() = shot("sheets-sticker-dark", true) {
        StickerTrayContent(stickers = emptyList(), favs = emptySet(), onPick = {}, onLongClick = {}, onOpenLibrary = {}, onNew = {}, onClose = {})
    }

    private fun shot(name: String, dark: Boolean, content: @Composable () -> Unit) {
        paparazzi.snapshot(name = name) {
            ChatAppTheme(darkTheme = dark) {
                Surface(Modifier.fillMaxSize().padding(0.dp), color = MaterialTheme.colorScheme.background) {
                    content()
                }
            }
        }
    }
}
