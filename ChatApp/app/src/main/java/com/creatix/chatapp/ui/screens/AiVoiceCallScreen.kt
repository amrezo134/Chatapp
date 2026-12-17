package com.creatix.chatapp.ui.screens

import com.creatix.chatapp.ui.components.TipIconButton
import com.creatix.chatapp.R
import androidx.compose.ui.res.painterResource
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.creatix.chatapp.viewmodel.AiChatViewModel
import com.creatix.chatapp.voice.AiSpeech
import com.creatix.chatapp.voice.VoiceRecorder
import kotlinx.coroutines.delay

/**
 * مكالمة صوت مع المساعد: بتتكلم، الكلام بيتحول نص، المساعد بيرد، والرد بيتقرا بصوت.
 * كل تير بيتحفظ في محادثة عادية، فبعد ما تقفل المكالمة بتلاقيها في السجل زي أي محادثة.
 */
@Composable
fun AiVoiceCallScreen(
    viewModel: AiChatViewModel,
    onEnd: () -> Unit
) {
    val context = LocalContext.current
    var active by remember { mutableStateOf(true) }
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var phase by remember { mutableStateOf("لسه ببدأ...") }
    var heard by remember { mutableStateOf("") }
    var reply by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf("") }

    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { ok -> granted = ok }

    LaunchedEffect(Unit) {
        if (!granted) micPermission.launch(Manifest.permission.RECORD_AUDIO)
        viewModel.startCallConversation()
    }

    LaunchedEffect(granted) {
        if (!granted) {
            phase = "محتاج إذن الميكروفون عشان نكلم بعض"
            return@LaunchedEffect
        }
        while (active) {
            problem = ""
            phase = "اتكلم... سامعك"
            val file = VoiceRecorder.recordUntilSilence(context)
            if (!active) break
            if (file == null) {
                phase = "مسمعتش حاجة، قول تاني"
                delay(500)
                continue
            }
            phase = "بفكر..."
            val answer = viewModel.callTurn(file)
            if (!active) break
            if (answer.isNullOrBlank()) {
                phase = "مش سامعك كويس، قول تاني"
                delay(400)
                continue
            }
            heard = ""
            reply = answer
            phase = "برد عليك..."
            val err = AiSpeech.speakAwait(context, answer)
            if (err != null) {
                problem = err
                phase = "الصوت مش شغال دلوقتي"
                delay(1500)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            active = false
            AiSpeech.stop()
        }
    }

    fun endCall() {
        active = false
        AiSpeech.stop()
        onEnd()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(com.creatix.chatapp.ui.theme.CallBackground)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(120.dp)
                .clip(CircleShape)
                .background(com.creatix.chatapp.ui.theme.OnDark.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(painterResource(R.drawable.ic_app_mic),
                contentDescription = null,
                tint = com.creatix.chatapp.ui.theme.OnDark,
                modifier = Modifier.size(48.dp)
            )
        }
        Spacer(Modifier.height(18.dp))
        Text("المساعد الذكي", color = com.creatix.chatapp.ui.theme.OnDark, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(phase, color = com.creatix.chatapp.ui.theme.OnDark.copy(alpha = 0.8f), fontSize = 15.sp)
        Spacer(Modifier.height(18.dp))
        if (reply.isNotBlank()) {
            Text(
                reply,
                color = com.creatix.chatapp.ui.theme.OnDark.copy(alpha = 0.9f),
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 320.dp)
            )
            Spacer(Modifier.height(12.dp))
        }
        if (problem.isNotBlank()) {
            Text(problem, color = com.creatix.chatapp.ui.theme.ErrorRedDark, fontSize = 13.sp, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(24.dp))
        FilledIconButton(
            onClick = { endCall() },
            modifier = Modifier.size(64.dp),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = com.creatix.chatapp.ui.theme.ErrorRed)
        ) {
            Icon(androidx.compose.ui.res.painterResource(com.creatix.chatapp.R.drawable.ic_app_phone), contentDescription = "إنهاء المكالمة", tint = com.creatix.chatapp.ui.theme.OnDark)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "إنهاء المكالمة",
            color = com.creatix.chatapp.ui.theme.OnDark.copy(alpha = 0.7f),
            fontSize = 12.sp,
            style = MaterialTheme.typography.labelSmall
        )
    }
}
