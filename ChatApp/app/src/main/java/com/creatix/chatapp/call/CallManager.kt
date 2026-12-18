package com.creatix.chatapp.call

import com.creatix.chatapp.services.PushHttpException

import android.content.Context
import android.util.Log
import android.view.SurfaceView
import com.creatix.chatapp.config.AppConfig
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import io.agora.rtc2.ChannelMediaOptions
import io.agora.rtc2.Constants
import io.agora.rtc2.IRtcEngineEventHandler
import io.agora.rtc2.RtcEngine
import io.agora.rtc2.RtcEngineConfig
import io.agora.rtc2.video.VideoCanvas
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * محرك المكالمات (صوت وفيديو) على Agora.
 *
 * الفكرة:
 * - التوكن بيجي من الـ Worker (مفتاح Agora السري مش موجود في التطبيق خالص).
 * - مفيش أي سيرفر إشارات: الرن والرفض والإنهاء كلهم رسايل FCM بين الجهازين،
 *   ونفس اسم القناة عند الطرفين بيتحسب من الـ uid بتاعهم في الـ Worker.
 * - المكالمة 1:1 بس في النسخة دي.
 */
object CallManager {

    private const val TAG = "CallManager"
    private const val RING_TIMEOUT_MS = 45_000L

    /** مفتاح المكالمة الحالية: عشان مايتسجلش نفس الفائتة مرتين (التطبيق + شبكة أمان وقت الرنة) */
    private var currentCallId: String = ""

    enum class Phase { IDLE, RINGING, CONNECTING, CONNECTED, ENDED }

    /** مشارك في مكالمة جماعية */
    data class Participant(
        val uid: String,
        val name: String,
        val muted: Boolean = false,
        val videoOn: Boolean = false,
        /** رقم أجورا بتاع المشارك ده، وهو اللي بيتكتم بيه */
        val agoraUid: Int = 0
    )

    data class CallState(
        val phase: Phase = Phase.IDLE,
        val channel: String = "",
        val peerUid: String = "",
        val peerName: String = "",
        val video: Boolean = false,
        val incoming: Boolean = false,
        val muted: Boolean = false,
        val speaker: Boolean = true,
        val cameraOn: Boolean = true,
        /** كاميرتي أنا شغالة فعلًا (بعد موافقتي) */
        val myVideoOn: Boolean = false,
        val remoteVideoOn: Boolean = false,
        val message: String = "",
        val startedAt: Long = 0L,
        val callId: String = "",
        val group: Boolean = false,
        val participants: Map<String, Participant> = emptyMap()
    )

    private val _state = MutableStateFlow(CallState())
    val state: StateFlow<CallState> = _state

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * حارس الرنة: أي خروج من حالة الرنة (رد، رفض، قفل من الطرف التاني، مهلة، خطأ)
     * بيوقف الرنة ويسيب تركيز الصوت، مهما كان المسار اللي خرج منها.
     */
    private val ringerGuard = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
        var last = _state.value.phase
        _state.collect { st ->
            if (last == Phase.RINGING && st.phase != Phase.RINGING) {
                CallRinger.stop()
            }
            last = st.phase
        }
    }

    private var engine: RtcEngine? = null
    private var appContext: Context? = null
    private var localView: SurfaceView? = null
    private var remoteView: SurfaceView? = null
    private var remoteUid = 0
    /** رقم أجورا ← حساب Firebase للمكالمة الحالية، عشان الأسماء والكتم يبقوا على الشخص الصح */
    private val seatByAgora = java.util.concurrent.ConcurrentHashMap<Int, String>()

    // الدعوات اللي اتبعتت ومستنيين رد: وقت الإرسال والاسم، عشان نفضّي المكان لو محدش رد
    private val invitedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val knownNames = java.util.concurrent.ConcurrentHashMap<String, String>()
    private var inviteCleanup: kotlinx.coroutines.Job? = null
    /** مشهد كل مشارك على حدة (مكالمة جماعية) */
    private val remoteViews = mutableMapOf<Int, SurfaceView>()
    private var ringTimeout: Job? = null
    private var declinedByMe = false

    private val handler = object : IRtcEngineEventHandler() {
        override fun onJoinChannelSuccess(channel: String?, uid: Int, elapsed: Int) {
            Log.d(TAG, "joined $channel as $uid")
        }

        override fun onUserJoined(uid: Int, elapsed: Int) {
            remoteUid = uid
            ringTimeout?.cancel()
            // بنجهز التحديث بره بلوك الحالة: البلوك ممكن يتنفذ أكتر من مرة لو الحالة اتغيرت
            var needSeats = false
            _state.update { st ->
                // مين صاحب الرقم ده: بنحوله لحساب Firebase من كشف المقاعد
                val account = com.creatix.chatapp.call.CallSeats.participantUid(uid, seatByAgora)
                val p = st.participants.toMutableMap()
                val existing = p[account]
                p[account] = (existing ?: Participant(
                    uid = account,
                    name = knownNames[account].orEmpty().ifBlank { knownNames[uid.toString()].orEmpty().ifBlank { "مشارك" } }
                )).copy(agoraUid = uid)
                invitedAt.remove(account)
                invitedAt.remove(uid.toString())
                // رقم مش معروف: محتاجين نجيب الكشف من جديد عشان الاسم والكتم يظبطوا
                if (!seatByAgora.containsKey(uid)) needSeats = true
                st.copy(
                    phase = Phase.CONNECTED,
                    startedAt = if (st.startedAt > 0) st.startedAt else System.currentTimeMillis(),
                    participants = p
                )
            }
            if (needSeats) refreshSeats()
            bindRemoteVideo()
            remoteViews[uid]?.let { bindRemoteVideoFor(uid, it) }
        }

        override fun onUserOffline(uid: Int, reason: Int) {
            remoteViews.remove(uid)
            val st = _state.value
            if (st.group) {
                val account = com.creatix.chatapp.call.CallSeats.participantUid(uid, seatByAgora)
                _state.update { s2 -> s2.copy(participants = s2.participants - account - uid.toString()) }
                return
            }
            if (uid != remoteUid) return
            _state.update { it.copy(message = "الطرف التاني قفل المكالمة") }
            endInternal(sendPush = false)
        }

        /** الفيديو بتاع مشارك بدأ أو وقف — ده اللي بيخلي مشهده يظهر في الشبكة */
        override fun onRemoteVideoStateChanged(uid: Int, state: Int, reason: Int, elapsed: Int) {
            val on = state == Constants.REMOTE_VIDEO_STATE_STARTING ||
                state == Constants.REMOTE_VIDEO_STATE_DECODING ||
                state == Constants.REMOTE_VIDEO_STATE_FROZEN
            _state.update { st ->
                val account = com.creatix.chatapp.call.CallSeats.participantUid(uid, seatByAgora)
                val existing = st.participants[account] ?: st.participants[uid.toString()] ?: return@update st
                val p = st.participants.toMutableMap()
                p[existing.uid] = existing.copy(videoOn = on)
                st.copy(participants = p, remoteVideoOn = if (on) true else st.remoteVideoOn)
            }
            if (on) remoteViews[uid]?.let { bindRemoteVideoFor(uid, it) }
        }

        override fun onError(err: Int) {
            Log.e(TAG, "agora error $err")
            _state.update { it.copy(message = "حصل خطأ في المكالمة ($err)") }
            endInternal(sendPush = false)
        }
    }

    // ---------------- بدء مكالمة ----------------

    /** المتصل: يطلب توكن من الـ Worker، يدخل القناة، ويبعت رنة للطرف التاني */
    fun startOutgoing(
        context: Context,
        peerUid: String,
        peerName: String,
        peerToken: String,
        video: Boolean
    ) {
        if (_state.value.phase != Phase.IDLE && _state.value.phase != Phase.ENDED) return
        appContext = context.applicationContext
        _state.value = CallState(
            phase = Phase.RINGING,
            peerUid = peerUid,
            peerName = peerName,
            video = video,
            incoming = false,
            speaker = video
        )

        scope.launch {
            try {
                val creds = fetchToken(context, peerUid)
                joinChannel(context, creds, video)
                // الرنة بعد ما ندخل القناة، عشان لو الطرف التاني رد بسرعة نلاقيه.
                // لو الرنة نفسها فشلت (توكن إشعارات الطرف التاني مش شغال مثلًا) لازم نقول السبب الحقيقي
                // بدل ما نقول "اتأكد من النت" — النت سليم، اللي فشل هو الوصول للطرف التاني.
                // بنجيب توكن إشعارات الطرف التاني من Firestore لحظة الرنة، مش من نسخة محفوظة في الواجهة:
                // لو عمل تسجيل خروج ودخول أو التوكن بتاعه اتغير، القديم بيرجع "غير متاح" وهو موجود.
                val freshToken = try {
                    FirebaseFirestore.getInstance().collection("users").document(peerUid)
                        .get().await().getString("fcmToken").orEmpty()
                } catch (e: Exception) { "" }
                val ringToken = freshToken.ifBlank { peerToken }
                if (ringToken.isBlank()) {
                    Log.e(TAG, "no fcmToken for peer")
                    _state.update { it.copy(message = "الطرف التاني مش متاح للمكالمات دلوقتي (لازم يفتح التطبيق مرة)", phase = Phase.ENDED) }
                    endInternal(sendPush = false)
                    return@launch
                }
                try {
                    CallPush.send(
                        context, ringToken, mapOf(
                            "type" to CallPush.TYPE_CALL,
                            "channel" to creds.channel,
                            // مفتاح "from" محجوز في FCM وبيرفض الرسالة كلها، فبنستخدم "callFrom"
                            "callFrom" to myUid(),
                            "fromName" to myName(),
                            "video" to if (video) "1" else "0"
                        )
                    )
                } catch (e: PushHttpException) {
                    Log.e(TAG, "ring push failed: ${e.code} ${e.detail}")
                    _state.update { it.copy(message = friendlyError(CallRingError(e.code, e.detail)), phase = Phase.ENDED) }
                    endInternal(sendPush = false)
                    return@launch
                }
                startRingTimeout()
            } catch (e: Exception) {
                Log.e(TAG, "startOutgoing failed: ${e.message}")
                _state.update { it.copy(message = friendlyError(e), phase = Phase.ENDED) }
                endInternal(sendPush = false)
            }
        }
    }

    /** المستقبل: بيتنادى من رسالة FCM قبل ما شاشة المكالمة تفتح */
    fun prepareIncoming(
        context: Context,
        channel: String,
        fromUid: String,
        fromName: String,
        video: Boolean
    ) {
        appContext = context.applicationContext
        _state.value = CallState(
            phase = Phase.RINGING,
            channel = channel,
            peerUid = fromUid,
            peerName = fromName,
            video = video,
            incoming = true,
            speaker = video
        )
        currentCallId = "$fromUid@" + System.currentTimeMillis()
        RingSafety.schedule(context, currentCallId, fromUid, fromName, RING_TIMEOUT_MS)
        startRingTimeout()
    }

    /** المستقبل وافق: توكن + دخول القناة */
    fun accept(context: Context) {
        val st = _state.value
        if (!st.incoming || st.channel.isBlank()) return
        // الرنة لازم تقف أول ما يرد — قبل أي حاجة تانية
        CallRinger.stop()
        CallNotifications.cancel(context)
        _state.update { it.copy(phase = Phase.CONNECTING) }
        scope.launch {
            try {
                // المكالمة الجماعية: بنثبت المقعد الأول، وبعد كده نطلب التوكن.
                // لو الدعوة انتهت أو المقعد اتفرغ، مش بنكمل ومفيش دخول.
                if (st.group && st.callId.isNotBlank()) {
                    val admitted = com.creatix.chatapp.call.GroupCall.admit(context, st.callId)
                    if (!admitted) {
                        _state.update { it.copy(message = "الدعوة دي انتهت", phase = Phase.ENDED) }
                        endInternal(sendPush = false)
                        return@launch
                    }
                }
                val creds = fetchToken(context, st.peerUid, st.channel, st.callId)
                joinChannel(context, creds, st.video)
            } catch (e: Exception) {
                Log.e(TAG, "accept failed: ${e.message}")
                _state.update { it.copy(message = friendlyError(e), phase = Phase.ENDED) }
                endInternal(sendPush = false)
            }
        }
    }

    /** المستقبل رفض */
    fun decline(context: Context) {
        declinedByMe = true
        val st = _state.value
        scope.launch {
            sendToPeer(context, st.peerUid, mapOf("type" to CallPush.TYPE_DECLINE, "channel" to st.channel, "from" to myUid()))
        }
        endInternal(sendPush = false)
    }

    /** أي طرف بيقفل المكالمة */
    fun hangup(context: Context) {
        val stNow = _state.value
        if (stNow.group && stNow.callId.isNotBlank()) {
            // المقعد ما بيتفرغش من التطبيق: الـWorker بيشيل إذن أجورا الأول وبعدها بيفرغه
            scope.launch { com.creatix.chatapp.call.GroupCall.requestLeave(stNow.callId) }
        }
        val st = _state.value
        if (st.peerUid.isNotBlank()) {
            scope.launch {
                sendToPeer(
                    context, st.peerUid,
                    mapOf("type" to CallPush.TYPE_END, "channel" to st.channel)
                )
            }
        }
        endInternal(sendPush = false)
    }

    /** الطرف التاني مشغول في مكالمة: بلّغ المتصل إنه يوقف */
    fun sendBusy(context: Context, peerUid: String, channel: String) {
        scope.launch {
            sendToPeer(context, peerUid, mapOf("type" to CallPush.TYPE_DECLINE, "channel" to channel, "from" to myUid()))
        }
    }

    /** رسالة FCM جاية من الطرف التاني */
    fun onPeerEvent(context: Context, type: String, channel: String, fromUid: String = "") {
        val st = _state.value
        if (st.phase == Phase.IDLE || st.phase == Phase.ENDED) return
        if (channel.isNotBlank() && st.channel.isNotBlank() && channel != st.channel) return
        when (type) {
            CallPush.TYPE_DECLINE -> {
                // في مكالمة جماعية: اللي رفض أو كان مشغول بيتشال هو بس ويفضّي مكانه، والمكالمة تكمل
                if (st.group && fromUid.isNotBlank() && fromUid != myUid()) {
                    val wasInvited = invitedAt.remove(fromUid) != null
                    _state.update { s -> s.copy(participants = s.participants - fromUid) }
                    if (wasInvited || fromUid !in st.participants.keys) {
                        scope.launch { com.creatix.chatapp.call.GroupCall.releaseMembers(st.callId, listOf(fromUid)) }
                        return
                    }
                }
                _state.update { it.copy(message = "الطرف التاني رفض المكالمة") }
                endInternal(sendPush = false)
            }
            CallPush.TYPE_END, CallPush.TYPE_CANCEL -> {
                _state.update { it.copy(message = "المكالمة انتهت") }
                endInternal(sendPush = false)
            }
        }
    }

    // ---------------- تحكم في المكالمة ----------------

    fun toggleMute() {
        val e = engine ?: return
        val muted = !_state.value.muted
        e.muteLocalAudioStream(muted)
        _state.update { it.copy(muted = muted) }
    }

    fun toggleSpeaker() {
        val e = engine ?: return
        val speaker = !_state.value.speaker
        e.setEnableSpeakerphone(speaker)
        _state.update { it.copy(speaker = speaker) }
    }

    fun toggleCamera() {
        val e = engine ?: return
        val on = !_state.value.cameraOn
        e.muteLocalVideoStream(!on)
        _state.update { it.copy(cameraOn = on) }
    }

    fun switchCamera() {
        engine?.switchCamera()
    }

    fun attachLocalView(view: SurfaceView) {
        localView = view
        val e = engine ?: return
        e.setupLocalVideo(VideoCanvas(view, Constants.RENDER_MODE_HIDDEN, 0))
        if (!_state.value.myVideoOn) e.enableLocalVideo(false)
    }

    /**
     * تشغيل الكاميرا بتاعتي أنا — بعد موافقتي بس.
     * لحد ما أضغط وأوافق، الكاميرا مقفولة ومفيش فيديو بيتنشر من عندي.
     */
    fun enableMyVideo() {
        val e = engine ?: return
        try {
            e.enableVideo()
            e.startPreview()
            localView?.let { e.setupLocalVideo(VideoCanvas(it, Constants.RENDER_MODE_HIDDEN, 0)) }
            e.muteLocalVideoStream(false)
            val options = ChannelMediaOptions().apply {
                channelProfile = Constants.CHANNEL_PROFILE_COMMUNICATION
                clientRoleType = Constants.CLIENT_ROLE_BROADCASTER
                publishMicrophoneTrack = true
                publishCameraTrack = true
                autoSubscribeAudio = true
                autoSubscribeVideo = true
            }
            e.updateChannelMediaOptions(options)
            _state.update { it.copy(myVideoOn = true, cameraOn = true, speaker = true) }
            e.setEnableSpeakerphone(true)
        } catch (ex: Exception) {
            Log.w(TAG, "enableMyVideo failed: ${ex.message}")
            _state.update { it.copy(message = "مش قادر أشغّل الكاميرا") }
        }
    }

    /** قفل الكاميرا بتاعتي: مش هيرجع يبعت فيديو لحد */
    fun disableMyVideo() {
        val e = engine ?: return
        try {
            e.muteLocalVideoStream(true)
            e.stopPreview()
        } catch (ex: Exception) {
            Log.w(TAG, "disableMyVideo failed: ${ex.message}")
        }
        _state.update { it.copy(myVideoOn = false, cameraOn = false) }
    }

    fun attachRemoteView(view: SurfaceView) {
        remoteView = view
        bindRemoteVideo()
    }

    /** مكالمة جماعية: كل مشارك ليه مشهده */
    fun attachRemoteView(uid: Int, view: SurfaceView) {
        remoteViews[uid] = view
        bindRemoteVideoFor(uid, view)
    }

    private fun bindRemoteVideoFor(uid: Int, view: SurfaceView) {
        val e = engine ?: return
        try {
            e.setupRemoteVideo(VideoCanvas(view, Constants.RENDER_MODE_HIDDEN, uid))
        } catch (ex: Exception) {
            Log.w(TAG, "bind remote $uid failed: ${ex.message}")
        }
    }

    /** كتم/فك كتم مشارك معين في مكالمة جماعية */
    fun muteParticipant(uid: String, muted: Boolean) {
        val e = engine ?: return
        val id = _state.value.participants[uid]?.agoraUid?.takeIf { it != 0 } ?: uid.toIntOrNull() ?: return
        try {
            e.muteRemoteAudioStream(id, muted)
        } catch (ex: Exception) {
            Log.w(TAG, "mute participant failed: ${ex.message}")
        }
        _state.update { st ->
            val p = st.participants.toMutableMap()
            p[uid]?.let { p[uid] = it.copy(muted = muted) }
            st.copy(participants = p)
        }
    }

    /** بدء مكالمة جماعية: المتصل بينشئ المستند ويرن على الأعضاء، وبعدها يدخل القناة */
    fun startGroup(
        context: Context,
        callId: String,
        channel: String,
        video: Boolean,
        names: Map<String, String> = emptyMap()
    ) {
        if (_state.value.phase != Phase.IDLE && _state.value.phase != Phase.ENDED) return
        appContext = context.applicationContext
        _state.value = CallState(
            phase = Phase.CONNECTING,
            channel = channel,
            callId = callId,
            group = true,
            // المكالمة الجماعية بتدعم الفيديو دايمًا، بس الكاميرا بتفتح بموافقة كل واحد
            video = true,
            incoming = false,
            speaker = video,
            participants = names.mapValues { (uid, n) -> Participant(uid = uid, name = n) }
        )
        names.forEach { (uid, n) -> if (uid != myUid()) { knownNames[uid] = n; invitedAt[uid] = System.currentTimeMillis() } }
        startInviteCleanup()
        scope.launch {
            try {
                val creds = fetchToken(context, "", channel, callId)
                // بندخل صوت بس، والفيديو بييجي بموافقة صاحبه
                joinChannel(context, creds, video = false, subscribeVideo = true)
            } catch (e: Exception) {
                Log.e(TAG, "startGroup failed: ${e.message}")
                _state.update { it.copy(message = friendlyError(e), phase = Phase.ENDED) }
                endInternal(sendPush = false)
            }
        }
    }

    /** رنة مكالمة جماعية وصلت (من رسالة call_group) */
    fun prepareIncomingGroup(
        context: Context,
        callId: String,
        channel: String,
        fromUid: String,
        fromName: String,
        video: Boolean
    ) {
        // لو فيه مكالمة شغالة أو بترن، ما بنلمسش حالتها: الرد مشغول ومفيش تحويل صامت
        val phase = _state.value.phase
        if (phase == Phase.RINGING || phase == Phase.CONNECTING || phase == Phase.CONNECTED) {
            sendBusy(context, fromUid, channel)
            return
        }
        appContext = context.applicationContext
        _state.value = CallState(
            phase = Phase.RINGING,
            channel = channel,
            callId = callId,
            group = true,
            peerUid = fromUid,
            peerName = fromName,
            video = true,
            incoming = true,
            speaker = video,
            participants = mapOf(fromUid to Participant(uid = fromUid, name = fromName))
        )
        startRingTimeout()
    }

    /**
     * تحديث كشف المقاعد من الـWorker: بيتنادى لما حد جديد يدخل القناة،
     * أو بعد إضافة أشخاص، أو بعد تحويل مكالمة فردية لجماعية.
     * مش لقطة وقت الدخول بس: أي عضو جديد بياخد اسمه ومفتاح كتمه الصح.
     */
    private fun refreshSeats() {
        val st = _state.value
        if (!st.group || st.callId.isBlank()) return
        val callId = st.callId
        scope.launch {
            com.creatix.chatapp.call.GroupCall.fetchSeats(callId).onSuccess { seats ->
                if (seats.isEmpty() || _state.value.callId != callId) return@onSuccess
                seatByAgora.putAll(seats)
                _state.update { s ->
                    val keys = s.participants.mapValues { (_, p) -> p.agoraUid }
                    val mapped = com.creatix.chatapp.call.CallSeats.rekey(keys, seatByAgora)
                    val out = mutableMapOf<String, Participant>()
                    for ((key, p) in s.participants) {
                        val account = mapped[key] ?: key
                        out[account] = p.copy(uid = account)
                    }
                    s.copy(participants = out)
                }
            }
        }
    }

    /** هل ينفع نضيف حد دلوقتي؟ مكان واحد بيقرر، والشاشة والاختبارات بيقروا منه */
    fun canAddParticipant(state: CallState): Boolean {
        if (state.phase != Phase.CONNECTED) return false
        val inCall = if (state.group) state.participants.size + 1 else 2
        return inCall < com.creatix.chatapp.call.CallSeats.MAX
    }

    /**
     * مكالمة فردية + شخص تالت: بنحوّلها لمكالمة جماعية على نفس القناة،
     * وبنبلّغ الطرف التاني عشان يتحول معانا، وبعدها الإضافة بتشتغل عادي.
     */
    fun upgradeToGroup(context: Context, onReady: (String?) -> Unit) {
        val st = _state.value
        if (st.group) { onReady(null); return }
        if (st.channel.isBlank() || st.peerUid.isBlank()) { onReady("مش قادر أضيف في المكالمة دي"); return }
        if (st.phase != Phase.CONNECTED && st.phase != Phase.CONNECTING) { onReady("المكالمة مش شغالة"); return }
        appContext = context.applicationContext
        scope.launch {
            val name = myName()
            val res = com.creatix.chatapp.call.GroupCall.promoteToOne(
                context = context,
                channel = st.channel,
                peerUid = st.peerUid,
                peerName = st.peerName,
                myName = name,
                video = st.video
            )
            res.onSuccess { callId ->
                _state.update { s ->
                    s.copy(
                        group = true,
                        callId = callId,
                        participants = s.participants + (s.peerUid to Participant(uid = s.peerUid, name = s.peerName))
                    )
                }
                refreshSeats()
                sendToPeer(
                    context,
                    st.peerUid,
                    mapOf(
                        "type" to "call_upgraded",
                        "channel" to st.channel,
                        "callId" to callId,
                        "from" to myUid()
                    )
                )
                onReady(null)
            }.onFailure { onReady(it.message ?: "مقدرتش أحوّلها لمكالمة جماعية") }
        }
    }

    /** الطرف التاني حوّل المكالمة لمكالمة جماعية: بنتحول معاه من غير ما نقطع المكالمة */
    fun onCallUpgraded(context: Context, callId: String, channel: String) {
        val st = _state.value
        if (callId.isBlank() || channel.isBlank()) return
        if (st.channel.isBlank() || st.channel != channel) return
        if (st.phase != Phase.CONNECTED && st.phase != Phase.CONNECTING) return
        _state.update { s ->
            s.copy(
                group = true,
                callId = callId,
                participants = if (s.participants.isEmpty() && s.peerUid.isNotBlank())
                    mapOf(s.peerUid to Participant(uid = s.peerUid, name = s.peerName)) else s.participants
            )
        }
        // المكالمة بقت جماعية: بنجيب كشف المقاعد عشان أي حد جديد يبقى باسمه
        refreshSeats()
    }

    /**
     * إضافة أشخاص لمكالمة جماعية شغالة، بحد أقصى ٦ معايا.
     * اللي بيتضاف بيوصله رنة ولازم يقبل بنفسه: مفيش دخول تلقائي، ولو كان في مكالمة بيترد عليه مشغول.
     */
    fun addParticipants(
        context: Context,
        uids: List<String>,
        names: Map<String, String> = emptyMap(),
        myName: String = "",
        onResult: (String) -> Unit
    ) {
        val st = _state.value
        if (!st.group || st.callId.isBlank() || st.channel.isBlank()) {
            onResult("إضافة أشخاص متاحة في المكالمة الجماعية بس")
            return
        }
        if (st.phase != Phase.CONNECTED && st.phase != Phase.CONNECTING) {
            onResult("المكالمة مش شغالة")
            return
        }
        val already = st.participants.keys + myUid()
        val fresh = uids.filter { it.isNotBlank() && it !in already }
        if (fresh.isEmpty()) {
            onResult("الناس دي معاك في المكالمة")
            return
        }
        val room = com.creatix.chatapp.call.CallSeats.MAX - (st.participants.size + 1)
        if (room <= 0) {
            onResult("المكالمة كاملة (${com.creatix.chatapp.call.CallSeats.MAX})")
            return
        }
        appContext = context.applicationContext
        scope.launch {
            val res = com.creatix.chatapp.call.GroupCall.addParticipants(
                context = context,
                callId = st.callId,
                channel = st.channel,
                video = st.video,
                fromName = myName,
                uids = fresh
            )
            res.onSuccess { added ->
                // المضاف مش "في المكالمة" غير لما يدخل فعلاً؛ لحد ساعتها بنحسبه دعوة مفتوحة
                val now = System.currentTimeMillis()
                added.forEach { u ->
                    invitedAt[u] = now
                    names[u]?.let { knownNames[u] = it }
                }
                startInviteCleanup()
                refreshSeats()
                onResult(
                    when {
                        added.size == 1 -> "اتبعتت الدعوة، مستنيين يقبل"
                        else -> "اتبعتت ${added.size} دعوات، مستنيين يقبلوا"
                    }
                )
            }.onFailure { onResult(it.message ?: "مقدرتش أضيف") }
        }
    }

    /**
     * الدعوات اللي محدش رد عليها في ٤٥ ثانية بتتفضّى من المستند، عشان المكان ما يبقاش محجوز على الفاضي.
     * اللي بيتشال ومحاولش يدخل بعد كده مش هيلاقي توكن، فمفيش قبول متأخر.
     */
    private fun startInviteCleanup() {
        if (inviteCleanup?.isActive == true) return
        inviteCleanup = scope.launch {
            while (true) {
                kotlinx.coroutines.delay(10_000)
                val st = _state.value
                if (!st.group || (st.phase != Phase.CONNECTED && st.phase != Phase.CONNECTING && st.phase != Phase.RINGING)) break
                val now = System.currentTimeMillis()
                val expired = invitedAt.filter { (uid, at) ->
                    now - at > 45_000 && uid !in st.participants.keys
                }.keys.toList()
                if (expired.isNotEmpty()) {
                    expired.forEach { invitedAt.remove(it); knownNames.remove(it) }
                    com.creatix.chatapp.call.GroupCall.releaseMembers(st.callId, expired)
                }
            }
        }
    }

    fun detachViews() {
        localView = null
        remoteView = null
    }

    // ---------------- داخلي ----------------

    private fun bindRemoteVideo() {
        val e = engine ?: return
        val view = remoteView ?: return
        if (remoteUid == 0) return
        e.setupRemoteVideo(VideoCanvas(view, Constants.RENDER_MODE_HIDDEN, remoteUid))
        _state.update { it.copy(remoteVideoOn = true) }
    }

    private fun joinChannel(
        context: Context,
        creds: CallCredentials,
        video: Boolean,
        subscribeVideo: Boolean = video
    ) {
        val e = ensureEngine(context, creds.appId)
        _state.update { it.copy(channel = creds.channel) }
        if (video || subscribeVideo) {
            e.enableVideo()
            if (video) {
                e.startPreview()
                localView?.let { e.setupLocalVideo(VideoCanvas(it, Constants.RENDER_MODE_HIDDEN, 0)) }
            }
        } else {
            e.disableVideo()
        }
        e.setEnableSpeakerphone(video)
        val options = ChannelMediaOptions().apply {
            channelProfile = Constants.CHANNEL_PROFILE_COMMUNICATION
            clientRoleType = Constants.CLIENT_ROLE_BROADCASTER
            publishMicrophoneTrack = true
            publishCameraTrack = video
            autoSubscribeAudio = true
            autoSubscribeVideo = subscribeVideo
        }
        seatByAgora.clear()
        seatByAgora.putAll(creds.seats)
        val joinResult = e.joinChannel(creds.token, creds.channel, creds.uid, options)
        if (joinResult != 0) {
            Log.e(TAG, "joinChannel returned $joinResult")
            throw CallJoinError(joinResult)
        }
    }

    private fun ensureEngine(context: Context, appId: String): RtcEngine {
        engine?.let { return it }
        val config = RtcEngineConfig().apply {
            mContext = context.applicationContext
            mAppId = appId
            mEventHandler = handler
        }
        val e = RtcEngine.create(config)
        e.setChannelProfile(Constants.CHANNEL_PROFILE_COMMUNICATION)
        e.setClientRole(Constants.CLIENT_ROLE_BROADCASTER)
        e.enableAudio()
        engine = e
        return e
    }

    private fun startRingTimeout() {
        ringTimeout?.cancel()
        ringTimeout = scope.launch {
            delay(RING_TIMEOUT_MS)
            if (_state.value.phase != Phase.CONNECTED) {
                val st = _state.value
                if (st.incoming) {
                    // المستقبل مردش
                    endInternal(sendPush = false)
                } else {
                    sendToPeer(appContext ?: return@launch, st.peerUid, mapOf("type" to CallPush.TYPE_CANCEL, "channel" to st.channel))
                    _state.update { it.copy(message = "مفيش رد") }
                    endInternal(sendPush = false)
                }
            }
        }
    }

    private fun endInternal(sendPush: Boolean) {
        ringTimeout?.cancel()
        ringTimeout = null
        try {
            engine?.let {
                it.stopPreview()
                it.leaveChannel()
            }
        } catch (e: Exception) {
            Log.e(TAG, "leave failed: ${e.message}")
        }
        remoteUid = 0
        val before = _state.value
        val hadCall = before.phase != Phase.IDLE
        if (before.phase == Phase.RINGING || before.phase == Phase.CONNECTING || before.phase == Phase.CONNECTED) {
            try {
                val connected = before.phase == Phase.CONNECTED
                val now = System.currentTimeMillis()
                val dur = if (connected && before.startedAt > 0) (now - before.startedAt) / 1000 else 0L
                val outcome = when {
                    connected -> "done"
                    before.incoming && declinedByMe -> "declined"
                    before.incoming -> "missed"
                    else -> "unanswered"
                }
                appContext?.let { app ->
                    // مرة واحدة بس لكل مكالمة: التطبيق وشبكة أمان وقت الرنة بيسجلوا نفس المكالمة
                    if (CallOutcomeGuard.claim(app, currentCallId)) {
                        CallLog.add(app, CallLog.Entry(before.peerName, before.video, before.incoming, outcome, now, dur, before.peerUid))
                        // المكالمة الفائتة بتسيب إشعار بعدّاد لكل محادثة
                        if (outcome == "missed" && before.peerUid.isNotBlank()) {
                            MissedCallNotifier.show(app, before.peerUid, before.peerName)
                        }
                    }
                }
            } catch (e: Exception) { Log.e(TAG, "call log failed: ${e.message}") }
        }
        declinedByMe = false
        _state.update {
            it.copy(
                phase = if (hadCall) Phase.ENDED else Phase.IDLE,
                remoteVideoOn = false,
                startedAt = 0L
            )
        }
        appContext?.let { app ->
            CallService.stop(app)
            RingSafety.cancel(app)
        }
        currentCallId = ""
        // ضمان إضافي: أي نهاية مكالمة (رد/رفض/إنهاء/مهلة) بتوقف الرنة
        CallRinger.stop()
    }

    /** بعد ما الشاشة تتقفل، بنرجّع الحالة لـ IDLE عشان مكالمة جديدة تبدأ */
    fun reset() {
        if (_state.value.phase == Phase.ENDED) _state.value = CallState()
        detachViews()
    }

    private suspend fun sendToPeer(context: Context, peerUid: String, data: Map<String, String>) {
        try {
            val token = FirebaseFirestore.getInstance().collection("users").document(peerUid)
                .get().await().getString("fcmToken").orEmpty()
            if (token.isNotBlank()) CallPush.send(context, token, data)
        } catch (e: Exception) {
            Log.e(TAG, "sendToPeer failed: ${e.message}")
        }
    }

    private fun myUid(): String = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()

    private suspend fun myName(): String {
        val uid = myUid()
        if (uid.isBlank()) return ""
        return try {
            FirebaseFirestore.getInstance().collection("users").document(uid).get().await()
                .getString("displayName").orEmpty()
        } catch (e: Exception) {
            ""
        }
    }

    /** أخطاء المكالمة بأنواع واضحة، عشان كل سبب يطلع برسالته الحقيقية بدل "اتأكد من النت" */
    private class CallTokenError(val httpCode: Int) : Exception("token HTTP $httpCode")
    private class CallRingError(val httpCode: Int, val detail: String = "") : Exception("ring HTTP $httpCode")
    private class CallJoinError(val code: Int) : Exception("join code $code")

    private fun friendlyError(e: Exception): String = when (e) {
        is CallTokenError -> when (e.httpCode) {
            401, 403 -> "مش قادر أتحقق من حسابك، جرّب تقفل التطبيق وتفتحه"
            500 -> "المكالمات لسه مش متظبطة على السيرفر"
            else -> "خدمة المكالمات مش متاحة دلوقتي، جرب تاني"
        }
        is CallRingError -> when (e.httpCode) {
            404, 410 -> "الطرف التاني مش متاح للمكالمات دلوقتي (لازم يفتح التطبيق مرة)" +
                if (e.detail.isBlank()) "" else " (سبب: " + e.detail + ")"
            429 -> "بعّتت إشعارات كتير، استنى شوية وجرب تاني"
            401, 403 -> "مش قادر أتحقق من حسابك، جرّب تقفل التطبيق وتفتحه"
            else -> "مش عارف أوصل للطرف التاني، جرب تاني"
        }
        is CallJoinError -> "مش قدرنا ندخل المكالمة، جرب تاني"
        is PushHttpException -> "مش عارف أوصل للطرف التاني، جرب تاني"
        else -> "حصلت مشكلة في المكالمة، جرب تاني"
    }

    private data class CallCredentials(
        val appId: String,
        val channel: String,
        val uid: Int,
        val token: String,
        /** رقم أجورا ← حساب Firebase، من كشف المقاعد اللي بييجي مع التوكن */
        val seats: Map<Int, String> = emptyMap()
    )

    /** توكن المكالمة من الـ Worker (Bearer = توكن الدخول بتاع Firebase) */
    private suspend fun fetchToken(
        context: Context,
        peerUid: String,
        channel: String = "",
        callId: String = ""
    ): CallCredentials = withContext(Dispatchers.IO) {
        val user = FirebaseAuth.getInstance().currentUser
            ?: throw IllegalStateException("مش مسجل دخول")
        val idToken = user.getIdToken(false).await().token
            ?: throw IllegalStateException("توكن الدخول مش متاح")

        val conn = (URL("${AppConfig.WORKER_BASE_URL}/call/token").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Authorization", "Bearer $idToken")
        }
        val body = if (callId.isNotBlank()) JSONObject().put("callId", callId).toString()
                   else JSONObject().put("to", peerUid).toString()
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        conn.disconnect()
        if (code !in 200..299) throw CallTokenError(code)

        val j = JSONObject(text)
        val serverChannel = j.optString("channel")
        val seats = mutableMapOf<Int, String>()
        j.optJSONArray("seats")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val account = o.optString("uid")
                val agora = o.optInt("agora", 0)
                if (account.isNotBlank() && agora != 0) seats[agora] = account
            }
        }
        CallCredentials(
            appId = j.getString("appId"),
            channel = if (channel.isNotBlank()) channel else serverChannel,
            uid = j.getInt("uid"),
            token = j.getString("token"),
            seats = seats
        )
    }
}
