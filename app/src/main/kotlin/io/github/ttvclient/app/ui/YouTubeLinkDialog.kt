package io.github.ttvclient.app.ui

import io.github.ttvclient.app.R
import io.github.ttvclient.app.t
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Text

/** Asks which YouTube channel's chat goes with this one. The keyboard's Done saves; Back cancels. */
@Composable
internal fun YouTubeLinkDialog(initial: String, onDismiss: () -> Unit, onLink: (String) -> Unit) {
    var value by remember { mutableStateOf(initial) }
    val field = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismiss) {
        LaunchedEffect(Unit) {
            withFrameNanos { }
            runCatching { field.requestFocus() }
        }
        Column(Modifier.width(520.dp).background(Panel, RoundedCornerShape(8.dp)).padding(24.dp)) {
            Text(t(R.string.youtube_channel), color = Ink, fontSize = 22.sp)
            Text(t(R.string.youtube_channel_detail), color = Muted, fontSize = 15.sp)
            Spacer(Modifier.height(16.dp))
            SearchField(
                value, { value = it }, Modifier.fillMaxWidth().focusRequester(field),
                placeholder = "@canal", imeAction = ImeAction.Done, onSubmit = { onLink(value) },
            )
        }
    }
}
