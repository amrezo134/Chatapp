package com.creatix.chatapp.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.creatix.chatapp.R
import com.creatix.chatapp.ui.theme.AccentGreen
import com.creatix.chatapp.ui.theme.CallBackground
import com.creatix.chatapp.ui.theme.ErrorRed
import com.creatix.chatapp.ui.theme.ErrorRedDark
import com.creatix.chatapp.ui.theme.OnAccent
import com.creatix.chatapp.ui.theme.OnDark
import com.creatix.chatapp.viewmodel.AiChatViewModel
import com.creatix.chatapp.voice.AiCallAudio
import com.creatix.chatapp.voice.AiSpeech
import com.creatix.chatapp.voice.VoiceRecorder
import kotlinx.coroutines.delay
import com.creatix.chatapp.i18n.I18n

/**
 * مكالمة صوت مع المساعد: بتتكلم، الكلام بيتحول نص، المساعد بيرد، والرد بيتقرا بصوت.
 * كل تير بيتحفظ في محادثة عادية، فبعد ما تقفل المكالمة بتلاقيها في السجل زي أي محادثة.
 *
 * الصوت بيشتغل زي مكالمة عادية: بيروح على الودن في الأول، وفيه مفتاح للسماعة،
 * والشاشة بتطفي لما تحط الموبايل على ودنك.
 */
@Composable
fun AiVoiceCallScreen(
    viewModel: AiChatViewModel,
    onEnd: () -> Unit
) {
    val context = LocalContext.current
    var active by remember { mutableStateOf(true) }
    var speakerOn by remember { mutableStateOf(false) }
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var phase by remember { mutableStateOf(I18n.s(R.string.starting)) }
    var heard by remember { mutableStateOf("") }
    var reply by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf("") }

    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { ok -> granted = ok }

    // وضع المكالمة: صوت على الودن، و focus على الصوت، وحساس القرب شغال
    DisposableEffect(Unit) {
        AiCallAudio.begin(context)
        AiCallAudio.setSpeaker(context, false)
        AiCallAudio.startProximity(context)
        onDispose {
            active = false
            AiSpeech.stop()
            AiCallAudio.end(context)
        }
    }

    LaunchedEffect(speakerOn) {
        AiCallAudio.setSpeaker(context, speakerOn)
        if (speakerOn) AiCallAudio.stopProximity() else AiCallAudio.startProximity(context)
    }

    LaunchedEffect(Unit) {
        if (!granted) micPermission.launch(Manifest.permission.RECORD_AUDIO)
        viewModel.startCallConversation()
    }

    LaunchedEffect(granted) {
        if (!granted) {
            phase = I18n.s(R.string.i_need_mic_permission_so_we_can_talk)
            return@LaunchedEffect
        }
        while (active) {
            problem = ""
            phase = I18n.s(R.string.talk_im_listening)
            val file = VoiceRecorder.recordUntilSilence(context)
            if (!active) break
            if (file == null) {
                phase = I18n.s(R.string.i_didnt_hear_anything_say_again)
                delay(500)
                continue
            }
            phase = I18n.s(R.string.thinking)
            val answer = viewModel.callTurn(file)
            if (!active) break
            if (answer.isNullOrBlank()) {
                phase = I18n.s(R.string.i_cant_hear_well_say_again)
                delay(400)
                continue
            }
            heard = ""
            reply = answer
            phase = I18n.s(R.string.replying)
            val err = AiSpeech.speakAwait(context, answer)
            if (err != null) {
                problem = err
                phase = I18n.s(R.string.sound_isnt_working_right_now)
                delay(1500)
            }
        }
    }

    fun endCall() {
        active = false
        AiSpeech.stop()
        AiCallAudio.end(context)
        onEnd()
    }

    AiCallContent(
        phase = phase,
        reply = reply,
        problem = problem,
        speakerOn = speakerOn,
        onToggleSpeaker = { speakerOn = !speakerOn },
        onEnd = { endCall() }
    )
}

/** شكل شاشة المكالمة نفسها، من غير أي منطق صوت، عشان تترسم وتتقارن لوحدها */
@Composable
fun AiCallContent(
    phase: String,
    reply: String,
    problem: String,
    speakerOn: Boolean,
    onToggleSpeaker: () -> Unit,
    onEnd: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CallBackground)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(120.dp)
                .clip(CircleShape)
                .background(OnDark.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painterResource(R.drawable.ic_app_mic),
                contentDescription = null,
                tint = OnDark,
                modifier = Modifier.size(48.dp)
            )
        }
        Spacer(Modifier.height(18.dp))
        Text(I18n.s(R.string.assistant), color = OnDark, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(phase, color = OnDark.copy(alpha = 0.8f), fontSize = 15.sp)
        Spacer(Modifier.height(18.dp))
        if (reply.isNotBlank()) {
            Text(
                reply,
                color = OnDark.copy(alpha = 0.9f),
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 320.dp)
            )
            Spacer(Modifier.height(12.dp))
        }
        if (problem.isNotBlank()) {
            Text(problem, color = ErrorRedDark, fontSize = 13.sp, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
            CallRoundButton(
                icon = if (speakerOn) R.drawable.ic_app_volume else R.drawable.ic_app_earpiece,
                label = if (speakerOn) I18n.s(R.string.speaker) else I18n.s(R.string.earpiece),
                description = if (speakerOn) I18n.s(R.string.switch_earpiece) else I18n.s(R.string.switch_speaker),
                container = if (speakerOn) AccentGreen else OnDark.copy(alpha = 0.10f),
                tint = if (speakerOn) OnAccent else OnDark,
                onClick = onToggleSpeaker
            )
            CallRoundButton(
                icon = R.drawable.ic_app_phone,
                label = I18n.s(R.string.end_call),
                description = I18n.s(R.string.end_call),
                container = ErrorRed,
                tint = OnDark,
                onClick = onEnd
            )
        }
    }
}

@Composable
private fun CallRoundButton(
    icon: Int,
    label: String,
    description: String,
    container: androidx.compose.ui.graphics.Color,
    tint: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(container)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painterResource(icon),
                contentDescription = description,
                tint = tint,
                modifier = Modifier.size(28.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            label,
            color = OnDark.copy(alpha = 0.7f),
            fontSize = 12.sp,
            style = MaterialTheme.typography.labelSmall
        )
    }
}
