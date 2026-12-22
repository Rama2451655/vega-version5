package com.vega.assistant.ui

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.vega.assistant.voice.SoundEnhancer
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** One screen to hear the difference: the same sound with Vega's effects off (Normal) or on (Vega). */
class SoundCompareActivity : ComponentActivity() {
    private var track: AudioTrack? = null
    private var session = 0
    private var vegaOn by mutableStateOf(true)
    private var playing by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        vegaOn = SoundEnhancer.mode(this) != SoundEnhancer.Mode.OFF
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.fillMaxSize().padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(if (vegaOn) "VEGA SOUND" else "NORMAL SOUND", style = MaterialTheme.typography.headlineMedium)
                        Text(
                            "Play the test beat or your own song, then switch between the two. Vega sound comes back when you close this screen.",
                            textAlign = TextAlign.Center
                        )
                        Choice("Normal sound", !vegaOn) { choose(false) }
                        Choice("Vega sound", vegaOn) { choose(true) }
                        OutlinedButton(onClick = { if (playing) stopBeat() else startBeat() }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (playing) "Stop test beat" else "Play test beat")
                        }
                    }
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
        Button(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth().height(72.dp),
            colors = if (selected) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors()
        ) { Text(if (selected) "$label  ✓" else label) }
    }

    private fun choose(vega: Boolean) {
        vegaOn = vega
        if (vega) SoundEnhancer.setMode(this, SoundEnhancer.Mode.AUTO) else SoundEnhancer.previewNormal(this)
    }

    /** A two-second loop (kick, soft chord, light hi-hat) on its own audio session, so the effects reliably reach it. */
    private fun startBeat() {
        runCatching {
            val rate = 44100
            val frames = rate * 2
            val noise = Random(7)
            val pcm = ShortArray(frames) { i ->
                val t = i.toDouble() / rate
                val k = t % 0.5
                val kick = sin(2 * PI * (55 * k + 3.0 * (1 - exp(-k * 25)))) * exp(-k * 9) * minOf(1.0, k / 0.004)
                val h = (t + 0.25) % 0.5
                val hat = (noise.nextDouble() * 2 - 1) * exp(-h * 60) * 0.08
                val chord = (sin(2 * PI * 220 * t) + sin(2 * PI * 277 * t) + sin(2 * PI * 330 * t)) * 0.04
                ((kick * 0.45 + hat + chord).coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()
            }
            val am = getSystemService(AUDIO_SERVICE) as AudioManager
            session = am.generateAudioSessionId()
            val t = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(frames * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setSessionId(session)
                .build()
            track = t
            t.write(pcm, 0, frames)
            t.setLoopPoints(0, frames, -1)
            SoundEnhancer.attachSession(this, session)
            t.play()
            playing = true
        }.onFailure { stopBeat() }
    }

    private fun stopBeat() {
        runCatching { track?.stop() }
        runCatching { track?.release() }
        track = null
        if (session > 0) SoundEnhancer.detachSession(session)
        session = 0
        playing = false
    }

    override fun onDestroy() {
        if (isFinishing) SoundEnhancer.endPreview(this)
        super.onDestroy()
    }

    override fun onStop() {
        stopBeat()
        super.onStop()
    }
}
