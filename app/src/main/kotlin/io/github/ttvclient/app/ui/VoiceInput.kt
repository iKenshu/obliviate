package io.github.ttvclient.app.ui

import io.github.ttvclient.app.R
import io.github.ttvclient.app.t
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import io.github.ttvclient.app.AppText
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import io.github.ttvclient.app.image.AnimationBudget
import io.github.ttvclient.app.image.EmoteImage
import io.github.ttvclient.emotes.Emote
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.tv.material3.Text

/** Dictation for the chat box: Idle -> Listening -> Confirm (OK sends, Back cancels). */
internal sealed interface VoiceState {
    data object Idle : VoiceState
    data class Listening(val partial: String) : VoiceState
    data class Confirm(val text: String) : VoiceState
    data class Error(val message: String) : VoiceState
}

internal class VoiceInput(private val context: Context, private val askPermission: () -> Unit) {
    var state: VoiceState by mutableStateOf(VoiceState.Idle)
        internal set
    var sel by mutableIntStateOf(0)
    private var recognizer: SpeechRecognizer? = null

    fun start() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            askPermission()
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            state = VoiceState.Error(t(R.string.voice_unavailable))
            return
        }
        recognizer?.destroy()
        state = VoiceState.Listening("")
        sel = 0
        recognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onPartialResults(b: Bundle?) { first(b)?.let { state = VoiceState.Listening(it) } }
                override fun onResults(b: Bundle?) {
                    val heard = first(b)
                    state = if (heard.isNullOrBlank()) VoiceState.Error(t(R.string.voice_not_understood)) else VoiceState.Confirm(heard.trim())
                }
                override fun onError(error: Int) {
                    // After Back/cancel the recognizer reports an error; don't resurrect the overlay.
                    if (state is VoiceState.Listening) state = VoiceState.Error(if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) t(R.string.voice_not_understood) else t(R.string.voice_error, error))
                }
                override fun onReadyForSpeech(p: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
                private fun first(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            })
            startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, AppText.locale.toLanguageTag())
            })
        }
    }

    fun stopListening() { recognizer?.stopListening() }

    fun cancel() {
        state = VoiceState.Idle
        sel = 0
        recognizer?.cancel()
    }

    fun release() { recognizer?.destroy(); recognizer = null }
}

@Composable
internal fun rememberVoiceInput(): VoiceInput {
    val context = LocalContext.current
    lateinit var voice: VoiceInput
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) voice.start() }
    voice = remember { VoiceInput(context) { launcher.launch(Manifest.permission.RECORD_AUDIO) } }
    DisposableEffect(voice) { onDispose { voice.release() } }
    return voice
}

/** An emote that could replace the dictated word at [wordIndex] (Chatterino-style completion). */
internal data class Suggestion(val wordIndex: Int, val emote: Emote)

internal fun suggest(text: String, emotes: List<Emote>): List<Suggestion> =
    text.split(' ').withIndex().flatMap { (i, w) ->
        val t = w.trim { !it.isLetterOrDigit() }
        if (t.length < 2 || emotes.any { it.code == w }) return@flatMap emptyList()
        val (exact, prefix) = emotes.filter { it.code.startsWith(t, ignoreCase = true) }.partition { it.code.equals(t, ignoreCase = true) }
        (exact + prefix.sortedBy { it.code.length }).take(3).map { Suggestion(i, it) }
    }.take(10)

internal fun VoiceInput.apply(s: Suggestion) {
    val c = state as? VoiceState.Confirm ?: return
    state = VoiceState.Confirm(c.text.split(' ').mapIndexed { i, w -> if (i == s.wordIndex) s.emote.code else w }.joinToString(" "))
}

/** The message being composed, with emote completions underneath; sits where the emote strip does. */
@Composable
internal fun VoiceComposer(state: VoiceState, suggestions: List<Suggestion>, sel: Int, budget: AnimationBudget, modifier: Modifier = Modifier) {
    val line = when (state) {
        VoiceState.Idle -> return
        is VoiceState.Listening -> "🎤 " + state.partial.ifEmpty { t(R.string.voice_listening) }
        is VoiceState.Confirm -> state.text
        is VoiceState.Error -> state.message
    }
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier.fillMaxWidth().background(Color(0xF2171524), shape).border(1.dp, Color(0x26FFFFFF), shape).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(line, color = Color.White, fontSize = 16.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
        if (state is VoiceState.Confirm) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Chip(sel == 0) { Text(t(R.string.send), color = Color.White, fontSize = 13.sp) }
                suggestions.forEachIndexed { i, s ->
                    Chip(sel == i + 1) {
                        EmoteImage(s.emote, minOf(24f, 32f / s.emote.aspectRatio.coerceAtLeast(0.1f)).dp, if (sel == i + 1) budget else null, animate = sel == i + 1)
                        Spacer(Modifier.width(4.dp))
                        Text(s.emote.code, color = Color.White, fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
            Text(t(R.string.voice_hint), color = Muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun Chip(on: Boolean, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier.background(if (on) Color(0x40FFFFFF) else Color(0x14FFFFFF), shape).border(if (on) 2.dp else 0.dp, if (on) Color.White else Color.Transparent, shape).padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}
