package com.creatix.chatapp.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.creatix.chatapp.R

/**
 * صف تطبيق البريد في الإعدادات: بيقول حالته دلوقتي (متسطب ولا لأ) وبيدّي الإجراء المناسب.
 * ده المكان اللي المستخدم المسجل بيشوف منه إن التطبيق ناقص، لأن بوابة الكود مش بتظهر له
 * غير لما يكون مطلوب منه كود فعلاً.
 */
@Composable
fun MailAppSettingRow(
    installed: Boolean,
    onOpen: () -> Unit,
    onDownload: () -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.mail_app_row_title),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    if (installed) stringResource(R.string.mail_app_installed)
                    else stringResource(R.string.mail_app_missing),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (installed) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.error
                )
            }
            TextButton(onClick = { if (installed) onOpen() else onDownload() }) {
                Text(
                    if (installed) stringResource(R.string.mail_app_open)
                    else stringResource(R.string.mail_app_download)
                )
            }
        }
        Text(
            stringResource(R.string.mail_app_row_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
