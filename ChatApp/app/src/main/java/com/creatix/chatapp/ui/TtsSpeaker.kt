package com.creatix.chatapp.ui

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/**
 * قراءة رد الـ AI بصوت عالي بالـ TextToSpeech اللي في التليفون نفسه:
 * مجاني ومن غير حد ومن غير إنترنت. الصوت العربي بيعتمد على صوت Google/الشركة المنزّل على التليفون.
 */
object TtsSpeaker {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: (() -> Unit)? = null

    /** id الرسالة اللي بتتقري دلوقتي (null = مفيش قراءة) */
    var speakingId by mutableStateOf<String?>(null)
        private set

    /** شيل علامات الماركداون والكود قبل القراءة */
    fun clean(text: String): String = text
        .replace(Regex("```[\\s\\S]*?```"), " ")
        .replace(Regex("`([^`]*)`"), "$1")
        .replace(Regex("\\[([^\\]]*)]\\([^)]*\\)"), "$1")
        .replace(Regex("(?m)^\\s{0,3}#{1,6}\\s*"), "")
        .replace(Regex("(?m)^\\s*[-*+]\\s+"), "")
        .replace(Regex("[*_~>|]+"), "")
        .replace(Regex("\\s+"), " ")
        .trim()

    fun toggle(context: Context, id: String, rawText: String) {
        if (speakingId == id) { stop(); return }
        val text = clean(rawText)
        if (text.isEmpty()) return
        val app = context.applicationContext
        val go = { speak(app, id, text) }
        if (tts == null) {
            pending = go
            tts = TextToSpeech(app) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    ready = true
                    pending?.invoke()
                } else {
                    Toast.makeText(app, "القراءة بالصوت مش شغالة على التليفون ده", Toast.LENGTH_LONG).show()
                    tts = null
                }
                pending = null
            }
        } else if (ready) go()
    }

    private fun speak(app: Context, id: String, text: String) {
        val t = tts ?: return
        val arabic = text.count { it in '\u0600'..'\u06FF' } > text.length / 4
        val locale = if (arabic) Locale("ar") else Locale.getDefault()
        val r = t.setLanguage(locale)
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            Toast.makeText(
                app,
                if (arabic) "نزّل صوت عربي من إعدادات التليفون (إعدادات اللغة > تحويل النص إلى كلام)" else "اللغة دي مش متاحة في صوت التليفون",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { if (utteranceId?.startsWith("$id#last") == true) speakingId = null }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { speakingId = null }
            override fun onStop(utteranceId: String?, interrupted: Boolean) {}
        })
        t.stop()
        speakingId = id
        val max = TextToSpeech.getMaxSpeechInputLength().coerceAtMost(3000)
        val chunks = text.chunked(max)
        chunks.forEachIndexed { i, c ->
            val uid = if (i == chunks.lastIndex) "$id#last" else "$id#$i"
            t.speak(c, TextToSpeech.QUEUE_ADD, null, uid)
        }
    }

    fun stop() {
        tts?.stop()
        speakingId = null
    }
}
