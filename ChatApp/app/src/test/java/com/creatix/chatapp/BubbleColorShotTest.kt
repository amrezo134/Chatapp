package com.creatix.chatapp

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.creatix.chatapp.ui.theme.ChatAppTheme
import com.creatix.chatapp.ui.theme.bubbleReceived
import com.creatix.chatapp.ui.theme.bubbleSent
import com.creatix.chatapp.ui.theme.onReceivedBubble
import com.creatix.chatapp.ui.theme.onSentBubble
import org.junit.Rule
import org.junit.Test

/**
 * ألوان فقاعة الرسايل: الافتراضي + بمبي + أزرق + أخضر، في الوضعين.
 * كل صورة فيها فقاعة واردة محايدة وفقاعة صادرة بلونها، بوقتها وعلامة القراءة،
 * عشان نتأكد إن الكلام والوقت والعلامة باينين على كل لون.
 */
class BubbleColorShotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(locale = shotLocale()),
        showSystemUi = false
    )

    @Test
    fun defaultLight() = shot("bubble-default-light", 0, false)

    @Test
    fun defaultDark() = shot("bubble-default-dark", 0, true)

    @Test
    fun pinkLight() = shot("bubble-pink-light", 1, false)

    @Test
    fun pinkDark() = shot("bubble-pink-dark", 1, true)

    @Test
    fun blueLight() = shot("bubble-blue-light", 2, false)

    @Test
    fun blueDark() = shot("bubble-blue-dark", 2, true)

    @Test
    fun greenLight() = shot("bubble-green-light", 3, false)

    @Test
    fun greenDark() = shot("bubble-green-dark", 3, true)

    private fun shot(name: String, option: Int, dark: Boolean) {
        com.creatix.chatapp.util.BubblePrefs.setInMemory(option)
        paparazzi.snapshot(name = name) {
            ChatAppTheme(darkTheme = dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(
                        Modifier.fillMaxSize().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Bubble(mine = false)
                        Bubble(mine = true)
                    }
                }
            }
        }
    }

    @Composable
    private fun Bubble(mine: Boolean) {
        val bg = if (mine) SolidColor(bubbleSent) else SolidColor(MaterialTheme.colorScheme.bubbleReceived)
        val ink = if (mine) MaterialTheme.colorScheme.onSentBubble else MaterialTheme.colorScheme.onReceivedBubble
        val sub = if (mine) MaterialTheme.colorScheme.onSentBubble.copy(alpha = 0.8f)
        else MaterialTheme.colorScheme.onReceivedBubble.copy(alpha = 0.8f)
        val shape = if (mine) RoundedCornerShape(16.dp, 16.dp, 16.dp, 6.dp)
        else RoundedCornerShape(16.dp, 16.dp, 6.dp, 16.dp)
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = if (mine) Alignment.End else Alignment.Start
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 280.dp)
                    .clip(shape)
                    .background(bg)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(
                    if (mine) "تمام، هبعتلك الملف بعد شوية." else "ابعتلي الملف لما تفضى.",
                    color = ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Normal
                )
                Spacer(Modifier.size(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("10:42", color = sub, fontSize = 11.sp)
                    if (mine) {
                        Spacer(Modifier.size(3.dp))
                        Icon(
                            painter = androidx.compose.ui.res.painterResource(com.creatix.chatapp.R.drawable.ic_app_check),
                            contentDescription = null,
                            tint = sub,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }
        }
    }
}
