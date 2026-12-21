package com.creatix.chatapp

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.creatix.chatapp.ui.components.SplitChatEmptyPane
import com.creatix.chatapp.ui.components.SplitChatLayout
import com.creatix.chatapp.ui.components.TipIconButton
import com.creatix.chatapp.ui.theme.AccentGreen
import com.creatix.chatapp.ui.theme.ChatAppSentBubbleGradient
import com.creatix.chatapp.ui.theme.ChatAppTheme
import com.creatix.chatapp.ui.theme.OnAccent
import com.creatix.chatapp.ui.theme.OnDark
import com.creatix.chatapp.ui.theme.OnDarkMuted
import com.creatix.chatapp.ui.theme.ScrimBlack
import com.creatix.chatapp.ui.theme.bubbleReceived
import com.creatix.chatapp.ui.theme.onSentBubble
import org.junit.Rule
import org.junit.Test

/**
 * الشاشة المقسومة على شاشة عريضة (تابلت): القايمة في ناحية والمحادثة في التانية.
 * الناحيتين مبنيين من نفس التوكنز والأشكال اللي الشاشات بتستخدمها.
 */
class SplitChatShotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.NEXUS_10.copy(locale = shotLocale()),
        showSystemUi = false
    )

    @Test
    fun splitEmpty() = shot("split-empty", withChat = false)

    @Test
    fun splitChat() = shot("split-chat", withChat = true)

    @Test
    fun splitChatLight() = shot("split-chat-light", withChat = true, dark = false)

    private fun shot(name: String, withChat: Boolean, dark: Boolean = true) {
        paparazzi.snapshot(name = name) {
            ChatAppTheme(darkTheme = dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    SplitChatLayout(
                        listPane = { ListPanePreview() },
                        chatPane = { if (withChat) ChatPanePreview() else SplitChatEmptyPane() }
                    )
                }
            }
        }
    }

    @Composable
    private fun ListPanePreview() {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("الشات", fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                TipIconButton(R.drawable.ic_app_search, "بحث", {})
                TipIconButton(R.drawable.ic_app_plus, "جديد", {})
                TipIconButton(R.drawable.ic_app_more, "خيارات", {})
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp).height(40.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(painterResource(R.drawable.ic_app_search), contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text("ابحث", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(6.dp))
            ListRowPreview("سارة أحمد", "تمام، نتقابل بكرة الصبح", "١٠:٢٤", 2)
            ListRowPreview("محمد سمير", "بعتلك الملف على الميل", "٩:٠٥", 0)
            ListRowPreview("شغل", "اجتماع الفريق اتأجل للساعة ٣", "أمبارح", 5)
        }
    }

    @Composable
    private fun ListRowPreview(name: String, preview: String, time: String, unread: Int) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(46.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Text(name.take(1), fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface)
                Text(preview, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(time, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (unread > 0) {
                    Spacer(Modifier.height(4.dp))
                    Box(
                        Modifier.size(20.dp).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.onSurface),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("$unread", fontSize = 11.sp, fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.surface)
                    }
                }
            }
        }
    }

    @Composable
    private fun ChatPanePreview() {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(38.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Text("س", fontSize = 14.sp, fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("سارة أحمد", fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface)
                    Text("متصل دلوقتي", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.primary)
                }
                TipIconButton(R.drawable.ic_app_phone, "اتصال", {})
                TipIconButton(R.drawable.ic_app_video, "فيديو", {})
                TipIconButton(R.drawable.ic_app_more, "خيارات", {})
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                com.creatix.chatapp.ui.theme.ChatPatternLayer(Modifier.fillMaxSize(), dark = true)
                Column(
                    Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                        Box(
                            Modifier.width(230.dp)
                                .clip(RoundedCornerShape(16.dp, 16.dp, 6.dp, 16.dp))
                                .background(MaterialTheme.colorScheme.bubbleReceived)
                                .padding(10.dp)
                        ) {
                            Text("تمام، نتقابل بكرة الصبح في نفس المكان",
                                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Box(
                            Modifier.width(200.dp)
                                .clip(RoundedCornerShape(16.dp, 16.dp, 16.dp, 6.dp))
                                .background(ChatAppSentBubbleGradient)
                                .padding(10.dp)
                        ) {
                            Text("ماشي، هبقى هناك ٩ بالظبط",
                                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSentBubble)
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(painterResource(R.drawable.ic_app_plus), contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(22.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text("اكتب رسالة", fontSize = 13.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier.size(44.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurface),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(painterResource(R.drawable.ic_app_send), contentDescription = null,
                        tint = MaterialTheme.colorScheme.surface, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}
