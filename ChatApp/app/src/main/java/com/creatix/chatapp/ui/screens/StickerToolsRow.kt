package com.creatix.chatapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.creatix.chatapp.R
import com.creatix.chatapp.i18n.I18n

/**
 * أدوات الملصق بعد ما الصورة تتحط: قص الخلفية، والتحرير بمحرر الصور نفسه
 * (كتابة ورسم وقص)، واسترجاع الصورة الأصلية.
 *
 * تلات خلايا متساوية، كل واحدة أيقونة من مجموعة التطبيق وتحتها اسمها مكتوب،
 * عشان المستخدم يعرف كل أداة من غير ما يضغط مطوّل، والاسم ما بيتقصش على شاشة ٣٦٠ نقطة.
 */
@Composable
fun StickerToolsRow(
    enabled: Boolean,
    canRestore: Boolean,
    onCutout: () -> Unit,
    onEdit: () -> Unit,
    onRestore: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Top
    ) {
        StickerTool(
            icon = R.drawable.ic_app_crop,
            label = I18n.s(R.string.cut_background),
            enabled = enabled,
            onClick = onCutout,
            modifier = Modifier.weight(1f)
        )
        StickerTool(
            icon = R.drawable.ic_app_brush,
            label = I18n.s(R.string.edit),
            enabled = enabled,
            onClick = onEdit,
            modifier = Modifier.weight(1f)
        )
        StickerTool(
            icon = R.drawable.ic_app_undo,
            label = I18n.s(R.string.restore),
            enabled = enabled && canRestore,
            onClick = onRestore,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun StickerTool(
    icon: Int,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tint: Color = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painterResource(icon),
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.height(5.dp))
        Text(
            label,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            color = tint,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
