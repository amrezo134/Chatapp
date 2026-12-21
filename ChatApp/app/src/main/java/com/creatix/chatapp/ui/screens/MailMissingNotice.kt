package com.creatix.chatapp.ui.screens

import com.creatix.chatapp.i18n.I18n
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.creatix.chatapp.R
import com.creatix.chatapp.util.MailApp

/**
 * تنبيه وزرار تنزيل تطبيق البريد، بيظهروا بس لو التطبيق مش متسطب على التليفون.
 * الزرار بيفتح صفحة آخر نسخة في المتصفح، مش تنزيل صامت.
 */
@Composable
fun MailMissingNotice(installed: Boolean) {
    if (installed) return
    val ctx = LocalContext.current
    Spacer(Modifier.height(10.dp))
    Text(
        I18n.s(R.string.mail_missing_notice),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error
    )
    TextButton(onClick = { MailApp.openDownloadPage(ctx) }) {
        Text(I18n.s(R.string.mail_download_button))
    }
}
