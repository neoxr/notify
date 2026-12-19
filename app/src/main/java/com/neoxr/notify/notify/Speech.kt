package com.neoxr.notify.notify

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.neoxr.notify.data.AppSettings
import java.util.Locale

internal object Speech {
    private val main = Handler(Looper.getMainLooper())
    private var active: TextToSpeech? = null
    fun play(context: Context, s: AppSettings, words: String, failed: (() -> Unit)? = null) {
        if (words.isBlank()) return
        val app = context.applicationContext
        main.post {
            active?.shutdown()
            var engine: TextToSpeech? = null
            fun close() {
                main.post {
                    if (active === engine) active = null
                    engine?.shutdown()
                    engine = null
                }
            }
            engine = TextToSpeech(app) { result ->
                main.post start@{
                    val t = engine ?: return@start
                    if (t !== active) return@start
                    val locale = if (s.speechLang.isBlank()) Locale.getDefault() else Locale.forLanguageTag(s.speechLang)
                    val headphones = app.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                        .any { it.type in listOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_USB_HEADSET, 26, 27) }
                    if (result != TextToSpeech.SUCCESS || (s.headset && !headphones) || t.setLanguage(locale) < 0) {
                        failed?.invoke()
                        close()
                        return@start
                    }
                    t.voices?.firstOrNull { it.name == s.voice }?.let { t.voice = it }
                    t.setSpeechRate(s.speed.coerceIn(50,200)/100f)
                    t.setPitch(s.pitch.coerceIn(50,200)/100f)
                    t.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    t.setOnUtteranceProgressListener(object: UtteranceProgressListener() {
                        override fun onStart(id: String?) {}
                        override fun onDone(id: String?) = close()
                        override fun onError(id: String?) = close()
                    })
                    val args = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, s.volume.coerceIn(0,100)/100f) }
                    if (t.speak(words, TextToSpeech.QUEUE_FLUSH, args, "notify") == TextToSpeech.ERROR) {
                        failed?.invoke()
                        close()
                    }
                }
            }
            active = engine
            main.postDelayed({ if (engine != null) close() }, 120000)
        }
    }
}
