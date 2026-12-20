package com.creatix.chatapp.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.creatix.chatapp.R
import com.creatix.chatapp.i18n.I18n

/**
 * الشاشة المقسومة (زي واتساب): القايمة في ناحية والمحادثة في الناحية التانية،
 * بفاصل واحد رفيع بينهم. كل ناحية فيها شريطها بتاعها، فمفيش أي شريط مكرر.
 */
@Composable
fun SplitChatLayout(
    listPane: @Composable () -> Unit,
    chatPane: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(modifier.fillMaxSize()) {
        Box(
            Modifier
                .weight(0.42f)
                .fillMaxHeight()
                .widthIn(min = 300.dp, max = 430.dp)
        ) { listPane() }
        Box(
            Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        )
        Box(Modifier.weight(0.58f).fillMaxHeight()) { chatPane() }
    }
}

/** اللي بيظهر في ناحية المحادثة قبل ما يختار حاجة */
@Composable
fun SplitChatEmptyPane(modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            painterResource(R.drawable.ic_app_chat),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier.size(56.dp)
        )
        Text(
            I18n.s(R.string.pick_chat_list),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 12.dp)
        )
    }
}
