package com.creatix.chatapp.call

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log

/**
 * رنة المكالمة الواردة الحقيقية: بتشتغل على ستريم الرنين وبتفضل دايرة لحد ما حد يرد أو يرفض
 * أو المكالمة تنتهي. بتحترم الوضع الصامت (مش بترن) والاهتزاز (بتهز بس).
 */
object CallRinger {

    private const val TAG = "CallRinger"
    private const val RING_TIMEOUT_MS = 60_000L

    private var player: MediaPlayer? = null
    /** هل الرنة شغالة دلوقتي؟ عشان ما نبدأش نسخة تانية فوقها */
    var isRinging: Boolean = false
        private set
    private var vibrator: Vibrator? = null
    private val handler = Handler(Looper.getMainLooper())
    private var timeout: Runnable? = null

    /** بيبدأ الرنة لو مش شغالة أصلاً (مش بيعمل نسخة تانية لو شغالة) */
    fun ensureStarted(context: Context) {
        if (isRinging) return
        start(context)
    }

    fun start(context: Context) {
        stop()
        isRinging = true
        val app = context.applicationContext
        val am = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return

        when (am.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> return // صامت: لا رنة ولا اهتزاز
            AudioManager.RINGER_MODE_VIBRATE -> {
                vibrate(app)
                scheduleTimeout(app)
                return
            }
        }

        try {
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(app, CallRingtoneStore.uri(app))
                isLooping = true
                prepare()
                start()
            }
        } catch (e: Exception) {
            Log.w(TAG, "ringtone failed: ${e.message}")
        }
        // اهتزاز مع الرنة زي أي مكالمة عادية
        vibrate(app)
        scheduleTimeout(app)
    }

    fun stop() {
        isRinging = false
        timeout?.let { handler.removeCallbacks(it) }
        timeout = null
        try {
            player?.let {
                if (it.isPlaying) it.stop()
                it.release()
            }
        } catch (e: Exception) {
            // مش مشكلة
        }
        player = null
        try {
            vibrator?.cancel()
        } catch (e: Exception) {
            // مش مشكلة
        }
        vibrator = null
    }

    private fun scheduleTimeout(app: Context) {
        val r = Runnable {
            stop()
            // لو محدش رد في المهلة، الإشعار بيتشال كأنها مكالمة فايتة
            CallNotifications.cancel(app)
        }
        timeout = r
        handler.postDelayed(r, RING_TIMEOUT_MS)
    }

    private fun vibrate(app: Context) {
        try {
            val v: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            vibrator = v
            val pattern = longArrayOf(0, 800, 600, 800, 600, 800)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v?.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                @Suppress("DEPRECATION")
                v?.vibrate(pattern, 0)
            }
        } catch (e: Exception) {
            Log.w(TAG, "vibrate failed: ${e.message}")
        }
    }
}
