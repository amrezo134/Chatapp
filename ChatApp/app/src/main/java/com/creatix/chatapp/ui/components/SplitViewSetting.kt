package com.creatix.chatapp.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.creatix.chatapp.R
import com.creatix.chatapp.ui.theme.AccentGreen
import com.creatix.chatapp.ui.theme.OnAccent
import com.creatix.chatapp.ui.theme.chatSwitchColors

/**
 * إعداد الشاشة المقسومة: مفتاح تشغيل/إيقاف، واختيار الاتجاهات.
 * 0 = العرض بس، 1 = العرض والطول.
 */
@Composable
fun SplitViewSetting(
    splitOn: Boolean,
    orientation: Int,
    onToggleSplit: (Boolean) -> Unit,
    onOrientation: (Int) -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            stringResource(R.string.split_view_title),
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                stringResource(R.string.split_view_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Switch(
                colors = chatSwitchColors(),
                checked = splitOn,
                onCheckedChange = onToggleSplit
            )
        }
        if (splitOn) {
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.split_orientation_title),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                OrientationChip(
                    label = stringResource(R.string.split_orientation_landscape),
                    selected = orientation == 0,
                    onClick = { onOrientation(0) },
                    modifier = Modifier.weight(1f)
                )
                OrientationChip(
                    label = stringResource(R.string.split_orientation_both),
                    selected = orientation == 1,
                    onClick = { onOrientation(1) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun OrientationChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = if (selected) AccentGreen else androidx.compose.ui.graphics.Color.Transparent
    val fg = if (selected) OnAccent else MaterialTheme.colorScheme.onSurfaceVariant
    Text(
        label,
        color = fg,
        fontSize = MaterialTheme.typography.bodySmall.fontSize,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        maxLines = 2,
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp, horizontal = 6.dp)
    )
}
