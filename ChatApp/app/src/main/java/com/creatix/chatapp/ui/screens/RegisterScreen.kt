package com.creatix.chatapp.ui.screens

import com.creatix.chatapp.ui.components.TipIconButton
import com.creatix.chatapp.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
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

/**
 * الحسابات الجديدة بتتعمل من Creatix Mail بس، فالشاشة دي بتشرح الطريق وتفتح التطبيق.
 */
@Composable
fun RegisterScreen(
    viewModel: AuthViewModel,
    chatViewModel: ChatViewModel,
    onRegisterSuccess: () -> Unit,
    onGoToLogin: () -> Unit
) {
    val ctx = LocalContext.current

    fun openCreatixMail() {
        val pm = ctx.packageManager
        val launch = pm.getLaunchIntentForPackage("com.creatix.chatmail")
        try {
            ctx.startActivity(
                launch ?: android.content.Intent(
                    android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse("https://github.com/amrezo134/Creatix-Mail/releases/latest")
                )
            )
        } catch (_: Exception) { }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 22.dp)
    ) {
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TipIconButton(R.drawable.ic_app_back, "رجوع", onGoToLogin)
            Spacer(Modifier.width(6.dp))
            Text(
                "حساب جديد",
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
            "الحساب بيتعمل من Creatix Mail",
            fontSize = 19.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "افتح Creatix Mail، اعمل إيميل جديد باسمك وتاريخ ميلادك، وبعدين ارجع هنا وادخل بنفس الإيميل والباسورد.",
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
            Text("افتح Creatix Mail", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = onGoToLogin,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().height(50.dp)
        ) {
            Text("عندي حساب، دخول", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
        }

        Spacer(Modifier.weight(1.2f))
    }
}
