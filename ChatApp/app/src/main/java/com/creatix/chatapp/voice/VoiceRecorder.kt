package com.creatix.chatapp.voice

import android.content.Context
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/** تسجيل لمكالمة المساعد: بيسجل لحد ما المتكلم يسكت، وبيرجع null لو مفيش كلام */
object VoiceRecorder {

    suspend fun recordUntilSilence(
        context: Context,
        maxMs: Long = 20_000,
        silenceMs: Long = 1_300,
        minMs: Long = 900
    ): File? = withContext(Dispatchers.IO) {
        val f = File(context.cacheDir, "ai_call_${System.currentTimeMillis()}.m4a")
        var rec: MediaRecorder? = null
        try {
            val r = MediaRecorder().apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(44100)
                setAudioEncodingBitRate(96000)
                setOutputFile(f.absolutePath)
                prepare()
                start()
            }
            rec = r
            var elapsed = 0L
            var silent = 0L
            var spoke = false
            while (elapsed < maxMs) {
                delay(120)
                elapsed += 120
                val amp = try { r.maxAmplitude } catch (e: Exception) { 0 }
                if (amp > 1800) {
                    spoke = true
                    silent = 0
                } else {
                    silent += 120
                }
                if (spoke && elapsed > minMs && silent >= silenceMs) break
            }
            try { r.stop() } catch (e: Exception) { return@withContext null }
            if (!spoke || f.length() < 2000L) {
                f.delete()
                null
            } else {
                f
            }
        } catch (e: Exception) {
            f.delete()
            null
        } finally {
            try { rec?.release() } catch (_: Exception) {}
        }
    }
}
