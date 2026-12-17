package com.creatix.chatapp.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.creatix.chatapp.R
import com.creatix.chatapp.ui.theme.AccentGreen
import com.creatix.chatapp.ui.theme.OnDark

/**
 * شريط محرر الصور العلوي: إلغاء، (مرة واحدة)، تراجع، إعادة، حفظ.
 *
 * كل الأيقونات هنا بلون صريح من الثيم الغامق، لأن المحرر بيترسم على خلفية غامقة ثابتة.
 * من غير اللون الصريح كانت الأيقونات بتطلع سودا على أسود.
 */
@Composable
fun EditorTopBar(
    onCancel: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSave: () -> Unit,
    allowOnce: Boolean = false,
    once: Boolean = false,
    onToggleOnce: () -> Unit = {}
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TipIconButton(R.drawable.ic_app_close, "إلغاء", onCancel, tint = OnDark)
        if (allowOnce) {
            FilterChip(
                selected = once,
                onClick = onToggleOnce,
                label = { Text(if (once) "مرة واحدة" else "عادي", fontSize = 11.sp) }
            )
        }
        androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
        TipIconButton(R.drawable.ic_app_undo, "تراجع", onUndo, tint = OnDark)
        TipIconButton(R.drawable.ic_app_redo, "إعادة", onRedo, tint = OnDark)
        TipIconButton(R.drawable.ic_app_check, "حفظ", onSave, tint = OnDark)
    }
}

/**
 * شريط ألوان النص: بيغيّر لون النص الجديد، ولو فيه نص مختار بيغيّر لونه هو كمان.
 * الألوان دي هي نفس بالِت الرسم، وفيها الأبيض والأسود عشان النص يبان على أي صورة.
 */
@Composable
fun TextColorRow(
    palette: List<Int>,
    selected: Int,
    onPick: (Int) -> Unit
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("لون النص", color = OnDark, fontSize = 12.sp)
        palette.forEach { c ->
            Box(
                Modifier.size(26.dp).clip(CircleShape).background(Color(c))
                    .border(
                        if (c == selected) 3.dp else 1.dp,
                        if (c == selected) AccentGreen else OnDark.copy(alpha = 0.45f),
                        CircleShape
                    )
                    .clickable { onPick(c) }
            )
        }
    }
}
