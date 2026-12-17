package com.creatix.chatapp.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.creatix.chatapp.R

/**
 * شاشة "الجديد": بتظهر أول مرة بس بعد التحديث ده، وبعد كده مابترجعش تاني
 * (علم واحد محفوظ على الجهاز، مش لكل إصدار).
 * مفيش زرار: أي دوسة في أي مكان، أو سحبة لتحت، أو زرار الرجوع بيقفلها.
 */
@Composable
fun WhatsNewOverlay(onDismiss: () -> Unit) {
    BackHandler { onDismiss() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f))
            .clickable { onDismiss() }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragEnd = { onDismiss() },
                    onVerticalDrag = { _, _ -> }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(modifier = Modifier.padding(22.dp)) {
                Text(
                    "الواجهة اتغيرت",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "نفس التطبيق، بس أبسط وأسهل في الاستخدام.",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(18.dp))
                WhatsNewRow(R.drawable.ic_app_sparkle, "شكل جديد أهدى، والأخضر بقى لون واحد في التطبيق كله")
                WhatsNewRow(R.drawable.ic_app_grid, "أيقونات مرسومة واضحة بدل الرموز والإيموجي")
                WhatsNewRow(R.drawable.ic_app_bell, "اضغط مطوّل على أي أيقونة، اسم وظيفتها يظهر تحت منها")
                WhatsNewRow(R.drawable.ic_app_moon, "وضع فاتح ووضع داكن، وكل واحد مظبوط لوحده")
                Spacer(Modifier.height(14.dp))
                Text(
                    "دوس في أي مكان عشان تقفل",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun WhatsNewRow(icon: Int, text: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(21.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = text,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
