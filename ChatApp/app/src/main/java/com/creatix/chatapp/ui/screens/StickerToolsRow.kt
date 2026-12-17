package com.creatix.chatapp.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.creatix.chatapp.R
import com.creatix.chatapp.ui.components.TipIconButton

/**
 * أدوات الملصق بعد ما الصورة تتحط: قص الخلفية، والتعديل بمحرر الصور نفسه
 * (كتابة ورسم وقص)، واسترجاع الصورة الأصلية.
 *
 * أيقونات من نفس مجموعة التطبيق المرسومة، والاسم بيظهر بالضغط المطوّل زي باقي الأدوات،
 * عشان الأزرار الثلاثة تبان كاملة على أي شاشة ضيقة من غير ما تتقص.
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
        verticalAlignment = Alignment.CenterVertically
    ) {
        TipIconButton(R.drawable.ic_app_crop, "قص الخلفية", onCutout, enabled = enabled)
        TipIconButton(R.drawable.ic_app_brush, "كتابة / رسم / قص", onEdit, enabled = enabled)
        TipIconButton(R.drawable.ic_app_undo, "استرجاع الأصل", onRestore, enabled = enabled && canRestore)
    }
}
