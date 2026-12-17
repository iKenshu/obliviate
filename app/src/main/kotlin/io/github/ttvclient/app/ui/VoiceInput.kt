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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import io.github.ttvclient.app.image.AnimationBudget
import io.github.ttvclient.app.image.EmoteImage
import io.github.ttvclient.emotes.Emote
import io.github.ttvclient.emotes.VoiceDraft
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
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

/**
 * Design D: the dictated message with emotes inline. A word that names an emote shows as it; a word
 * that only matches some is underlined, and its list opens above Send with the total.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VoiceComposer(state: VoiceState, draft: VoiceDraft?, budget: AnimationBudget, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier.fillMaxWidth().background(Color(0xF2171524), shape).border(1.dp, Color(0x26FFFFFF), shape).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        when (state) {
            VoiceState.Idle -> return@Column
            is VoiceState.Listening -> Text("🎤 " + state.partial.ifEmpty { t(R.string.voice_listening) }, color = Color.White, fontSize = 16.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
            is VoiceState.Error -> Text(state.message, color = Color.White, fontSize = 16.sp)
            is VoiceState.Confirm -> if (draft != null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    draft.words.forEachIndexed { i, w ->
                        val on = i == draft.focus
                        Chip(on, underline = w.emote == null && w.alts.isNotEmpty()) {
                            w.emote?.let { EmoteImage(it, emoteSize(it, 22f), if (on) budget else null, animate = on); Spacer(Modifier.width(4.dp)) }
                            Text(w.emote?.code ?: w.text, color = if (w.emote != null) Muted else Color.White, fontSize = if (w.emote != null) 12.sp else 16.sp, maxLines = 1)
                        }
                    }
                }
                val open = draft.focused?.takeIf { draft.alt != null }
                if (open != null) Alternatives(open.text, open.alts, draft.alt!!, budget)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Chip(draft.onSend) { Text(t(R.string.send), color = Color.White, fontSize = 13.sp) }
                    Text(t(if (open != null) R.string.voice_hint_list else R.string.voice_hint), color = Muted, fontSize = 11.sp)
                }
            }
        }
    }
}

/** One page of the focused word's emotes, then "keep as text" as the last stop. */
@Composable
private fun Alternatives(word: String, alts: List<Emote>, alt: Int, budget: AnimationBudget) {
    val from = alt.coerceAtMost(alts.lastIndex) / VoiceDraft.PAGE * VoiceDraft.PAGE
    val page = alts.drop(from).take(VoiceDraft.PAGE)
    Column(Modifier.background(Color(0x14FFFFFF), RoundedCornerShape(8.dp)).padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(t(R.string.voice_alts, word, alts.size, from + 1, from + page.size), color = Muted, fontSize = 11.sp, maxLines = 1)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            page.forEachIndexed { j, a ->
                val on = from + j == alt
                Chip(on) {
                    EmoteImage(a, emoteSize(a, 24f), if (on) budget else null, animate = on)
                    Spacer(Modifier.width(4.dp))
                    Text(a.code, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 96.dp))
                }
            }
        }
        Chip(alt == alts.size) { Text(t(R.string.voice_keep_text, word), color = Color.White, fontSize = 12.sp) }
    }
}

private fun emoteSize(e: Emote, h: Float) = minOf(h, h * 4 / 3 / e.aspectRatio.coerceAtLeast(0.1f)).dp

@Composable
private fun Chip(on: Boolean, underline: Boolean = false, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier
            .background(if (on) Color(0x40FFFFFF) else Color(0x14FFFFFF), shape)
            .border(if (on) 2.dp else if (underline) 1.dp else 0.dp, if (on) Focus else if (underline) Color(0x66B8A8FF) else Color.Transparent, shape)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}
