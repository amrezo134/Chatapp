package com.creatix.chatapp.ui.screens

import com.creatix.chatapp.ui.components.TipIconButton
import com.creatix.chatapp.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.creatix.chatapp.ui.theme.AccentGreen
import com.creatix.chatapp.viewmodel.AuthViewModel
import com.creatix.chatapp.viewmodel.ChatViewModel
import com.creatix.chatapp.i18n.I18n

/**
 * الحسابات الجديدة بتتعمل من رَسْل بريد بس، فالشاشة دي بتشرح الطريق وتفتح التطبيق.
 */
@Composable
fun RegisterScreen(
    viewModel: AuthViewModel,
    chatViewModel: ChatViewModel,
    onRegisterSuccess: () -> Unit,
    onGoToLogin: () -> Unit
) {
    val ctx = LocalContext.current

    // هل تطبيق البريد متسطب؟ لو مش موجود الزرار بينزّل آخر نسخة بدل ما يحاول يفتحه
    val mailInstalled = remember { com.creatix.chatapp.util.MailApp.isInstalled(ctx) }

    // بيفتح تطبيق البريد لو متسطب، ولو مش موجود بيفتح صفحة آخر نسخة (وفيه زرار تنزيل في الشاشة)
    fun openCreatixMail() = com.creatix.chatapp.util.MailApp.open(ctx)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 22.dp)
    ) {
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TipIconButton(R.drawable.ic_app_back, I18n.s(R.string.back), onGoToLogin)
            Spacer(Modifier.width(6.dp))
            Text(
                I18n.s(R.string.new_account),
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        Spacer(Modifier.weight(1f))

        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = androidx.compose.ui.res.painterResource(R.drawable.ic_app_user),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(28.dp)
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            I18n.s(R.string.accounts_created_in_rasl_mail),
            fontSize = 19.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(8.dp))
        Text(
            I18n.s(R.string.open_rasl_mail_create_new_email_name_birth),
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 20.sp
        )

        Spacer(Modifier.height(22.dp))

        Button(
            onClick = { openCreatixMail() },
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = com.creatix.chatapp.ui.theme.OnAccent),
            modifier = Modifier.fillMaxWidth().height(50.dp)
        ) {
            Text(
                if (mailInstalled) I18n.s(R.string.open_rasl_mail) else I18n.s(R.string.download_rasl_mail),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = onGoToLogin,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().height(50.dp)
        ) {
            Text(I18n.s(R.string.i_have_account_sign_in), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
        }

        Spacer(Modifier.weight(1.2f))
    }
}
