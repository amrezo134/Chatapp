package com.creatix.chatapp.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * أدوات الملصق بعد ما الصورة تتحط: قص الخلفية، والتعديل بمحرر الصور نفسه
 * (كتابة ورسم وقص)، واسترجاع الصورة الأصلية.
 *
 * الصف بيتزحلق أفقيًا عشان الأزرار ما تتقصش على الشاشات الضيقة.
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
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedButton(enabled = enabled, onClick = onCutout) { Text("قص الخلفية") }
        OutlinedButton(enabled = enabled, onClick = onEdit) { Text("كتابة / رسم / قص") }
        OutlinedButton(enabled = enabled && canRestore, onClick = onRestore) { Text("استرجاع الأصل") }
    }
}
