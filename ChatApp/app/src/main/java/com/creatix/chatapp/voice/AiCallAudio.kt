package com.creatix.chatapp.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import android.util.Log

/**
 * إعدادات صوت مكالمة المساعد الذكي: المكالمة بتشتغل في وضع المكالمات، والصوت بيروح على
 * ودن الموبايل افتراضي (زي مكالمة عادية) وفيه مفتاح للسماعة.
 *
 * - التبديل بين الودن والسماعة بيحصل والمكالمة شغالة، من غير ما الجلسة تتقطع.
 * - لما المكالمة تخلص، وضع الصوت بيرجع زي ما كان والـ focus بيترجع.
 * - لو الصوت على الودن، حساس القرب بيطفي الشاشة لما تحط الموبايل على ودنك.
 */
object AiCallAudio {

    private const val TAG = "AiCallAudio"
    private const val WAKE_TAG = "rasl:aicall"

    private var focusRequest: AudioFocusRequest? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private fun audio(context: Context): AudioManager =
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    /** تبدأ المكالمة: وضع مكالمة + الصوت على الودن */
    fun begin(context: Context) {
        val am = audio(context)
        try {
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            requestFocus(am)
            routeToEarpiece(am)
        } catch (e: Exception) {
            Log.w(TAG, "begin failed: ${e.message}")
        }
    }

    /** مفتاح السماعة */
    fun setSpeaker(context: Context, on: Boolean) {
        val am = audio(context)
        try {
            if (on) routeToSpeaker(am) else routeToEarpiece(am)
        } catch (e: Exception) {
            Log.w(TAG, "setSpeaker($on) failed: ${e.message}")
        }
    }

    /** نهاية المكالمة: نرجّع كل حاجة زي ما كانت */
    fun end(context: Context) {
        val am = audio(context)
        stopProximity()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                am.clearCommunicationDevice()
            }
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = false
            am.mode = AudioManager.MODE_NORMAL
        } catch (e: Exception) {
            Log.w(TAG, "end failed: ${e.message}")
        }
        abandonFocus(am)
    }

    /** الشاشة تطفي لما تقرّب الموبايل من ودنك (وضع الودن بس) */
    fun startProximity(context: Context) {
        if (wakeLock?.isHeld == true) return
        try {
            val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager
            if (!pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) return
            val wl = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, WAKE_TAG)
            wl.setReferenceCounted(false)
            wl.acquire()
            wakeLock = wl
        } catch (e: Exception) {
            Log.w(TAG, "proximity failed: ${e.message}")
        }
    }

    fun stopProximity() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (e: Exception) {
            Log.w(TAG, "proximity release failed: ${e.message}")
        }
        wakeLock = null
    }

    private fun routeToSpeaker(am: AudioManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val dev = am.availableCommunicationDevices
                .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            if (dev != null && am.setCommunicationDevice(dev)) return
        }
        @Suppress("DEPRECATION")
        am.isSpeakerphoneOn = true
    }

    private fun routeToEarpiece(am: AudioManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val dev = am.availableCommunicationDevices
                .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
            if (dev != null && am.setCommunicationDevice(dev)) return
        }
        @Suppress("DEPRECATION")
        am.isSpeakerphoneOn = false
    }

    private fun requestFocus(am: AudioManager) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(null, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN)
            return
        }
        if (focusRequest != null) return
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener { }
            .build()
        am.requestAudioFocus(req)
        focusRequest = req
    }

    private fun abandonFocus(am: AudioManager) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            @Suppress("DEPRECATION")
            am.abandonAudioFocus(null)
            return
        }
        focusRequest?.let { am.abandonAudioFocusRequest(it) }
        focusRequest = null
    }
}
