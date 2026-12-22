package com.vega.assistant.service

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.vega.assistant.ai.RingingCallVoice

/** Hears "answer" / "reject" / "silent" while the phone rings, even if the app's screen was never opened. Main thread only. */
object RingListener {
    private val main = Handler(Looper.getMainLooper())
    private var rec: SpeechRecognizer? = null
    private var until = 0L
    private var app: Context? = null
    private val again = Runnable { listen() }

    /** Words people add around the command ("Vega answer the call", "ok reject it"). */
    private val FILLER = Regex("^((hey|ok|okay|yes|hi|vega|please)\\s+)+|(\\s+(vega|now))+$")

    fun start(context: Context, forMs: Long) {
        app = context.applicationContext
        until = System.currentTimeMillis() + forMs
        main.removeCallbacks(again)
        listen()
    }

    fun stop() {
        until = 0L
        main.removeCallbacks(again)
        close()
    }

    private fun close() {
        runCatching { rec?.cancel() }
        runCatching { rec?.destroy() }
        rec = null
    }

    private fun retry() {
        close()
        if (System.currentTimeMillis() < until) main.postDelayed(again, 250L)
    }

    /** Looks at every guess the recogniser offers; true once a command was carried out. */
    private fun act(results: Bundle?): Boolean {
        val c = app ?: return false
        val guesses = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return false
        val action = guesses.firstNotNullOfOrNull { g ->
            RingingCallVoice.match(g.lowercase().trim().replace(FILLER, ""))
        } ?: return false
        stop()
        when (action) {
            "answer" -> {
                CallVoice.stop()
                val ok = VegaInCallService.instance?.answerRingingCallNow() == true || CallActions.answer(c)
                if (!ok) CallVoice.say(c, "I could not answer. Please allow phone permission.")
            }
            "reject" -> {
                CallVoice.stop()
                val ok = VegaInCallService.instance?.rejectRingingCallNow() == true || CallActions.hangUp(c)
                if (!ok) CallVoice.say(c, "I could not reject. Please allow phone permission.")
            }
            else -> {
                CallVoice.stop()
                runCatching {
                    val am = c.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
                    am.setStreamVolume(android.media.AudioManager.STREAM_RING, 0, 0)
                }
                start(c, 30_000L)   // still ringing quietly: keep hearing "answer" or "reject"
            }
        }
        return true
    }

    private fun listen() {
        val c = app ?: return
        if (System.currentTimeMillis() >= until || !SpeechRecognizer.isRecognitionAvailable(c)) return
        close()
        WakeBridge.pauseWakeListening()
        val r = runCatching { SpeechRecognizer.createSpeechRecognizer(c) }.getOrNull() ?: return
        rec = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onPartialResults(partialResults: Bundle?) { if (rec === r) act(partialResults) }
            override fun onResults(results: Bundle?) { if (rec === r && !act(results)) retry() }
            override fun onError(error: Int) { if (rec === r) retry() }
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            .putExtra("android.speech.extra.ADDITIONAL_LANGUAGES", arrayOf("te-IN", "hi-IN"))
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, c.packageName)
        runCatching { r.startListening(intent) }.onFailure { retry() }
    }
}
