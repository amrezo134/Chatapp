package com.creatix.chatapp.ui.components

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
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
 * صف "إشعار المكالمات بملء الشاشة".
 *
 * من أندرويد ١٤ النظام بيمنع الإشعار إنه يفتح الشاشة على طول لو الإذن ده مش ممنوح،
 * وساعتها المكالمة بتنزل كإشعار عادي فوق الشاشة. الصف ده بيقول الحالة وبيودّي على
 * شاشة النظام اللي المستخدم يفعّل منها الإذن.
 */
object FullScreenIntentAccess {
    fun isSupported(): Boolean = Build.VERSION.SDK_INT >= 34

    fun isAllowed(context: Context): Boolean = try {
        if (Build.VERSION.SDK_INT >= 34) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.canUseFullScreenIntent()
        } else {
            true
        }
    } catch (e: Exception) {
        true
    }

    fun openSettings(context: Context) {
        try {
            val intent = if (Build.VERSION.SDK_INT >= 34) {
                Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:" + context.packageName))
            } else {
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) { }
    }
}

@Composable
fun FullScreenCallSettingRow(
    supported: Boolean,
    allowed: Boolean,
    onOpenSettings: () -> Unit
) {
    if (!supported) return
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.call_fullscreen_title),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    if (allowed) stringResource(R.string.call_fullscreen_allowed)
                    else stringResource(R.string.call_fullscreen_blocked),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (allowed) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.error
                )
            }
            TextButton(onClick = onOpenSettings) {
                Text(stringResource(R.string.call_fullscreen_open))
            }
        }
        Text(
            stringResource(R.string.call_fullscreen_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
