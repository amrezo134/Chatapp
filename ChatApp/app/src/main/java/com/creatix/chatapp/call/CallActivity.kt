package com.creatix.chatapp.call

import com.creatix.chatapp.R
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.creatix.chatapp.ui.theme.ChatAppTheme
import kotlinx.coroutines.delay

/**
 * شاشة المكالمة: واردة أو صادرة، صوت أو فيديو.
 */
class CallActivity : ComponentActivity() {

    private var permissionLauncher: (() -> Unit)? = null

    private val requestPermissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result.values.all { it }) permissionLauncher?.invoke()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_INCOMING
        if (mode == MODE_OUTGOING) {
            CallManager.startOutgoing(
                context = this,
                peerUid = intent.getStringExtra(EXTRA_PEER_UID).orEmpty(),
                peerName = intent.getStringExtra(EXTRA_PEER_NAME).orEmpty(),
                peerToken = intent.getStringExtra(EXTRA_PEER_TOKEN).orEmpty(),
                video = intent.getBooleanExtra(EXTRA_VIDEO, false)
            )
        } else {
            // شاشة المكالمة الواردة: بنشيل الإشعار بس، والرنة لازم تفضل شغالة —
            // ولو الشاشة فتحت بعد ما التطبيق كان مقفول، بنتأكد إنها بدأت (من غير نسخة تانية)
            CallNotifications.cancelNotificationOnly(this)
            CallRinger.ensureStarted(this)
        }

        setContent {
            ChatAppTheme {
                val state by CallManager.state.collectAsState()
                var askVideoConsent by remember { mutableStateOf(false) }
                // زر "رد" في الإشعار بيفتح الشاشة دي ويرد فورًا
                val autoAccept = intent.getBooleanExtra(EXTRA_AUTO_ACCEPT, false)
                LaunchedEffect(Unit) {
                    if (autoAccept && state.phase == CallManager.Phase.RINGING) {
                        requestPermissionsAndAccept(state.video)
                    }
                }
                if (askVideoConsent) {
                    AlertDialog(
                        onDismissRequest = { askVideoConsent = false },
                        title = { Text("تشغيل الكاميرا؟") },
                        text = {
                            Text("لو وافقت، كل اللي في المكالمة هيشوفوك بالكاميرا. تقدر تقفلها في أي وقت من زرار الكاميرا.")
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                askVideoConsent = false
                                requestCameraThenEnable()
                            }) { Text("أيوة، شغّلها") }
                        },
                        dismissButton = {
                            TextButton(onClick = { askVideoConsent = false }) { Text("لأ") }
                        }
                    )
                }
                val myUid = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
                val myName = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.displayName.orEmpty()
                val friends by remember(myUid) {
                    if (myUid.isBlank()) kotlinx.coroutines.flow.flowOf(emptyList<com.creatix.chatapp.data.ChatUser>())
                    else com.creatix.chatapp.repository.SocialRepository().observeFriends(myUid)
                }.collectAsState(initial = emptyList())
                var showPicker by remember { mutableStateOf(false) }
                // الإضافة شغالة في الفردية والجماعية: الفردية بتتحول جماعية على نفس القناة
                val inCallCount = if (state.group) state.participants.size + 1 else 2
                val canAdd = state.phase == CallManager.Phase.CONNECTED &&
                    inCallCount < com.creatix.chatapp.call.GroupCall.MAX_PARTICIPANTS
                if (showPicker) {
                    val inCall = state.participants.keys + myUid
                    val candidates = friends.filter { it.uid !in inCall }
                    com.creatix.chatapp.ui.screens.PeoplePickerSheet(
                        title = "ضيف للمكالمة",
                        people = candidates,
                        header = "المكالمة بتاخد ${com.creatix.chatapp.call.GroupCall.MAX_PARTICIPANTS} أشخاص بالكتير معاك",
                        searchable = true,
                        multiSelect = true,
                        confirmLabel = "ضيف",
                        onConfirm = { ids ->
                            showPicker = false
                            val names = candidates.filter { it.uid in ids }.associate { it.uid to (it.displayName.ifBlank { it.username.ifBlank { it.email } }) }
                            CallManager.addParticipants(this@CallActivity, ids, names, myName) { msg ->
                                android.widget.Toast.makeText(this@CallActivity, msg, android.widget.Toast.LENGTH_SHORT).show()
                            }
                        },
                        onClose = { showPicker = false }
                    )
                }
                CallScreen(
                    state = state,
                    onAddParticipant = if (canAdd) ({
                        if (state.group) {
                            showPicker = true
                        } else {
                            // مكالمة فردية: بنحوّلها جماعية الأول، وبعدين نختار مين نضيف
                            CallManager.upgradeToGroup(this@CallActivity) { err ->
                                if (err == null) showPicker = true
                                else android.widget.Toast.makeText(this@CallActivity, err, android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                    }) else null,
                    onAccept = { requestPermissionsAndAccept(state.video) },
                    onDecline = {
                        CallManager.decline(this)
                        CallNotifications.cancel(this)
                        finish()
                    },
                    onToggleVideo = {
                        if (state.group) {
                            if (state.myVideoOn) CallManager.disableMyVideo() else askVideoConsent = true
                        } else {
                            CallManager.toggleCamera()
                        }
                    },
                    onEnd = {
                        CallManager.hangup(this)
                        finish()
                    }
                )

                LaunchedEffect(state.phase) {
                    when (state.phase) {
                        CallManager.Phase.CONNECTED -> CallService.start(this@CallActivity)
                        CallManager.Phase.ENDED -> {
                            CallService.stop(this@CallActivity)
                            delay(1400)
                            finish()
                        }
                        CallManager.Phase.IDLE -> finish()
                        else -> {}
                    }
                }
            }
        }
    }

    private fun requestPermissionsAndAccept(video: Boolean) {
        val needed = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (video) add(Manifest.permission.CAMERA)
        }
        val missing = needed.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            CallManager.accept(this)
        } else {
            permissionLauncher = { CallManager.accept(this) }
            requestPermissions.launch(missing.toTypedArray())
        }
    }

    private fun requestCameraThenEnable() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            CallManager.enableMyVideo()
        } else {
            permissionLauncher = { CallManager.enableMyVideo() }
            requestPermissions.launch(arrayOf(Manifest.permission.CAMERA))
        }
    }

    /**
     * لو المستخدم ساب شاشة الرنة (رجوع أو خروج) والمكالمة لسه بترن، الرنة تقف فورًا.
     * الإشعار بيفضل موجود عشان تبان في الشريط كأنها مكالمة جاية.
     */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && CallManager.state.value.phase == CallManager.Phase.RINGING) {
            CallRinger.stop()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        val phase = CallManager.state.value.phase
        if (isFinishing && (phase == CallManager.Phase.RINGING ||
                phase == CallManager.Phase.CONNECTING ||
                phase == CallManager.Phase.CONNECTED)
        ) {
            CallManager.hangup(this)
        }
        CallNotifications.cancel(this)
        // لو الشاشة بتتعاد بسبب دوران الشاشة، المكالمة لازم تفضل شغالة
        if (isFinishing) CallManager.reset()
    }

    companion object {
        private const val EXTRA_MODE = "mode"
        private const val MODE_INCOMING = "incoming"
        private const val MODE_OUTGOING = "outgoing"
        private const val EXTRA_PEER_UID = "peerUid"
        private const val EXTRA_PEER_NAME = "peerName"
        private const val EXTRA_PEER_TOKEN = "peerToken"
        private const val EXTRA_VIDEO = "video"
        private const val EXTRA_AUTO_ACCEPT = "autoAccept"

        fun outgoingIntent(
            context: Context,
            peerUid: String,
            peerName: String,
            peerToken: String,
            video: Boolean
        ): Intent = Intent(context, CallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_MODE, MODE_OUTGOING)
            putExtra(EXTRA_PEER_UID, peerUid)
            putExtra(EXTRA_PEER_NAME, peerName)
            putExtra(EXTRA_PEER_TOKEN, peerToken)
            putExtra(EXTRA_VIDEO, video)
        }

        fun incomingIntent(context: Context, autoAccept: Boolean = false): Intent = Intent(context, CallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_MODE, MODE_INCOMING)
            // لو جاي من زر "رد" في الإشعار: نرد على طول من غير ما يحتاج يضغط تاني
            putExtra(EXTRA_AUTO_ACCEPT, autoAccept)
        }
    }
}

@Composable
internal fun CallScreen(
    state: CallManager.CallState,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onToggleVideo: () -> Unit,
    onEnd: () -> Unit,
    onAddParticipant: (() -> Unit)? = null
) {
    var elapsed by remember { mutableStateOf(0L) }

    LaunchedEffect(state.phase, state.startedAt) {
        if (state.phase == CallManager.Phase.CONNECTED && state.startedAt > 0) {
            while (true) {
                elapsed = (System.currentTimeMillis() - state.startedAt) / 1000
                delay(500)
            }
        } else {
            elapsed = 0
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(com.creatix.chatapp.ui.theme.CallBackground)) {
        val showRemoteVideo = state.video && state.phase == CallManager.Phase.CONNECTED

        if (state.group && state.participants.isNotEmpty()) {
            // مكالمة جماعية: شبكة مشاركين، كل واحد بمشهده واسمه وأيقونة الكتم، وأنا كمان فيها
            // عشان ستة أشخاص يبقوا ستة مربعات على الشاشة
            val meTile = CallManager.Participant(uid = "me", name = "أنت", muted = state.muted, videoOn = state.myVideoOn)
            val list = listOf(meTile) + state.participants.values.toList()
            val cols = if (list.size <= 2) 1 else 2
            Column(
                modifier = Modifier.fillMaxSize().padding(top = 44.dp, bottom = 130.dp, start = 8.dp, end = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                list.chunked(cols).forEach { rowItems ->
                    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowItems.forEach { p ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(com.creatix.chatapp.ui.theme.CallSurface)
                                    .clickable { CallManager.muteParticipant(p.uid, !p.muted) },
                                contentAlignment = Alignment.Center
                            ) {
                                val uidInt = p.uid.toIntOrNull()
                                if (p.videoOn && uidInt != null) {
                                    AndroidView(
                                        factory = { ctx -> SurfaceView(ctx).also { CallManager.attachRemoteView(uidInt, it) } },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Text(
                                        p.name.ifBlank { "?" },
                                        color = com.creatix.chatapp.ui.theme.OnDark,
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Icon(
                                    painter = androidx.compose.ui.res.painterResource(
                                        if (p.muted) R.drawable.ic_app_mute else R.drawable.ic_app_mic
                                    ),
                                    contentDescription = if (p.muted) "مكتوم" else "صوته شغال",
                                    tint = com.creatix.chatapp.ui.theme.OnDark.copy(alpha = 0.7f),
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(10.dp)
                                        .size(16.dp)
                                )
                                Text(
                                    p.name,
                                    color = com.creatix.chatapp.ui.theme.OnDark.copy(alpha = 0.8f),
                                    fontSize = 11.sp,
                                    modifier = Modifier.align(Alignment.BottomStart).padding(10.dp)
                                )
                            }
                        }
                        if (rowItems.size < cols) Spacer(Modifier.weight(1f))
                    }
                }
            }
        } else if (showRemoteVideo) {
            AndroidView(
                factory = { ctx -> SurfaceView(ctx).also { CallManager.attachRemoteView(it) } },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(104.dp)
                        .clip(CircleShape)
                        .background(com.creatix.chatapp.ui.theme.OnDark.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        (state.peerName.firstOrNull() ?: '?').toString(),
                        color = com.creatix.chatapp.ui.theme.OnDark,
                        fontSize = 42.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(Modifier.height(18.dp))
                Text(
                    state.peerName.ifBlank { "مكالمة" },
                    color = com.creatix.chatapp.ui.theme.OnDark,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    statusText(state, elapsed),
                    color = com.creatix.chatapp.ui.theme.OnDark.copy(alpha = 0.8f),
                    fontSize = 15.sp
                )
            }
        }

        if (state.myVideoOn && state.phase != CallManager.Phase.IDLE &&
            state.phase != CallManager.Phase.ENDED
        ) {
            AndroidView(
                factory = { ctx -> SurfaceView(ctx).also { CallManager.attachLocalView(it) } },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 48.dp, end = 16.dp)
                    .width(104.dp)
                    .height(150.dp)
                    .clip(RoundedCornerShape(14.dp))
            )
        }

        if (showRemoteVideo) {
            Text(
                statusText(state, elapsed),
                color = com.creatix.chatapp.ui.theme.OnDark.copy(alpha = 0.9f),
                fontSize = 15.sp,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 56.dp)
            )
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(bottom = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (state.incoming && state.phase == CallManager.Phase.RINGING) {
                CallButton(
                    modifier = Modifier.weight(1f),
                    icon = R.drawable.ic_app_phone,
                    label = "رد",
                    background = com.creatix.chatapp.ui.theme.AccentGreen,
                    onClick = onAccept
                )
                CallButton(
                    modifier = Modifier.weight(1f),
                    icon = R.drawable.ic_app_phone,
                    label = "رفض",
                    background = com.creatix.chatapp.ui.theme.ErrorRed,
                    onClick = onDecline
                )
            } else {
                CallButton(
                    modifier = Modifier.weight(1f),
                    icon = if (state.muted) R.drawable.ic_app_mute else R.drawable.ic_app_mic,
                    label = if (state.muted) "إلغاء الكتم" else "كتم",
                    background = if (state.muted) com.creatix.chatapp.ui.theme.CallSurface else com.creatix.chatapp.ui.theme.OnDark.copy(alpha = 0.16f),
                    onClick = { CallManager.toggleMute() }
                )
                CallButton(
                    modifier = Modifier.weight(1f),
                    icon = R.drawable.ic_app_volume,
                    label = "السماعة",
                    background = if (state.speaker) com.creatix.chatapp.ui.theme.AccentGreen else com.creatix.chatapp.ui.theme.OnDark.copy(alpha = 0.16f),
                    onClick = { CallManager.toggleSpeaker() }
                )
                if (state.group || state.video) {
                    val camOn = if (state.group) state.myVideoOn else state.cameraOn
                    CallButton(
                        modifier = Modifier.weight(1f),
                        icon = R.drawable.ic_app_video,
                        label = "الكاميرا",
                        background = if (camOn) com.creatix.chatapp.ui.theme.OnDark.copy(alpha = 0.16f) else com.creatix.chatapp.ui.theme.CallSurface,
                        onClick = onToggleVideo
                    )
                    if (!state.group) {
                        CallButton(
                            modifier = Modifier.weight(1f),
                            icon = R.drawable.ic_app_switchcam,
                            label = "تبديل",
                            background = com.creatix.chatapp.ui.theme.OnDark.copy(alpha = 0.16f),
                            onClick = { CallManager.switchCamera() }
                        )
                    }
                }
                if (onAddParticipant != null) {
                    CallButton(
                        modifier = Modifier.weight(1f),
                        icon = R.drawable.ic_app_user,
                        label = "ضيف شخص",
                        background = com.creatix.chatapp.ui.theme.OnDark.copy(alpha = 0.16f),
                        onClick = onAddParticipant
                    )
                }
                CallButton(
                    modifier = Modifier.weight(1f),
                    icon = R.drawable.ic_app_phone,
                    label = "إنهاء",
                    background = com.creatix.chatapp.ui.theme.OnDark,
                    tint = com.creatix.chatapp.ui.theme.CallBackground,
                    onClick = onEnd
                )
            }
        }
    }
}

@Composable
private fun CallButton(
    @androidx.annotation.DrawableRes icon: Int,
    label: String,
    background: Color,
    modifier: Modifier = Modifier,
    tint: Color = com.creatix.chatapp.ui.theme.OnDark,
    onClick: () -> Unit
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        FilledIconButton(
            onClick = onClick,
            modifier = Modifier.size(56.dp),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = background)
        ) {
            Icon(
                painter = androidx.compose.ui.res.painterResource(icon),
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(label, color = com.creatix.chatapp.ui.theme.OnDark.copy(alpha = 0.85f), fontSize = 12.sp)
    }
}

private fun statusText(state: CallManager.CallState, elapsed: Long): String = when (state.phase) {
    CallManager.Phase.RINGING ->
        if (state.group) (if (state.incoming) "مكالمة جماعية واردة" else "بترن على الجروب...")
        else if (state.incoming) (if (state.video) "مكالمة فيديو واردة" else "مكالمة صوتية واردة") else "بيتصل..."
    CallManager.Phase.CONNECTING -> "جاري الاتصال..."
    CallManager.Phase.CONNECTED -> {
        val m = elapsed / 60
        val s = elapsed % 60
        String.format("%02d:%02d", m, s)
    }
    CallManager.Phase.ENDED -> state.message.ifBlank { "انتهت المكالمة" }
    else -> ""
}
