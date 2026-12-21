package com.creatix.chatapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.creatix.chatapp.R
import com.creatix.chatapp.ui.theme.AccentGreen
import com.creatix.chatapp.ui.theme.OnAccent
import com.creatix.chatapp.i18n.I18n

/**
 * شاشة تأكيد قبل إرسال أي ملف: كارت الملف (النوع والاسم والحجم وعدد الصفحات لو PDF)،
 * وخانة شرح في شريط عريض تحت، وجنبها زرار الإرسال الأخضر دايرة لوحده — بنفس هوامش
 * شريط كتابة الشات، وفوق الكيبورد وفوق شريط النظام.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileSendPreviewScreen(
    fileName: String,
    sizeBytes: Long,
    pageCount: Int,
    onBack: () -> Unit,
    onSend: (String) -> Unit
) {
    var caption by remember { mutableStateOf("") }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = {
                    com.creatix.chatapp.ui.components.TipIconButton(
                        R.drawable.ic_app_back, I18n.s(R.string.back), onBack, tint = MaterialTheme.colorScheme.onBackground
                    )
                },
                title = {
                    Text(I18n.s(R.string.send_file), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground)
                }
            )
        },
        bottomBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    // الكيبورد وشريط التنقل والكاميرا الجانبية بيتحسبوا صريح:
                    // الشريط بيفضل فوقهم ومش بيتخفي على أي مقاس شاشة
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                    .imePadding()
                    .padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = caption,
                    onValueChange = { caption = it },
                    placeholder = { Text(I18n.s(R.string.add_caption_2)) },
                    shape = RoundedCornerShape(22.dp),
                    maxLines = 4,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier.size(46.dp).clip(CircleShape).background(AccentGreen)
                        .clickable { onSend(caption.trim()) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painterResource(R.drawable.ic_app_send),
                        contentDescription = I18n.s(R.string.send),
                        tint = OnAccent,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).padding(16.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(46.dp).clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surface),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painterResource(if (fileName.endsWith(".pdf", true)) R.drawable.ic_app_folder else R.drawable.ic_app_folder),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        fileName.ifBlank { I18n.s(R.string.file) },
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        buildString {
                            append(com.creatix.chatapp.util.DeviceMedia.sizeLabel(sizeBytes))
                            if (pageCount > 0) append(if (isEmpty()) "PDF" else I18n.s(R.string.pdf_page_s, pageCount))
                        },
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
