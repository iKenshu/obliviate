package io.github.ttvclient.app.ui

import io.github.ttvclient.app.R
import io.github.ttvclient.app.t
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Text
import io.github.ttvclient.app.auth.LoginState
import io.github.ttvclient.app.auth.LoginViewModel
import kotlinx.coroutines.delay

@Composable
fun LoginScreen(vm: LoginViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    Box(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .padding(horizontal = 48.dp, vertical = 27.dp), // overscan-safe
    ) {
        Caps(t(R.string.login_tagline), Ink, 22.sp, Modifier.align(Alignment.TopStart))
        Box(Modifier.align(Alignment.BottomStart).padding(bottom = 32.dp)) {
            when (val s = state) {
                LoginState.Loading, LoginState.Done -> LoginSkeleton()
                is LoginState.Error -> LoginError(s.message, vm::start)
                is LoginState.Code -> CodePanel(s)
            }
        }
    }
}

@Composable
private fun CodePanel(s: LoginState.Code) {
    val secondsLeft by produceState((s.expiresAtMs - System.currentTimeMillis()) / 1000, s) {
        while (value > 0) {
            delay(1_000)
            value = ((s.expiresAtMs - System.currentTimeMillis()) / 1000).coerceAtLeast(0)
        }
    }
    Row(verticalAlignment = Alignment.Bottom) {
        Column {
            Caps(t(R.string.login_title), Ink, 40.sp)
            Spacer(Modifier.height(6.dp))
            Text(
                buildAnnotatedString {
                    val parts = t(R.string.login_open, "\u0000").split('\u0000')
                    append(parts[0])
                    withStyle(SpanStyle(color = Ink, fontWeight = FontWeight.Bold)) { append("twitch.tv/activate") }
                    append(parts.getOrElse(1) { "" })
                },
                color = Muted, fontSize = 18.sp,
            )
            Spacer(Modifier.height(20.dp))
            Row(Modifier.height(IntrinsicSize.Min)) {
                Column(
                    Modifier.background(Panel).padding(horizontal = 28.dp, vertical = 16.dp),
                ) {
                    Caps(t(R.string.login_code), Muted, 14.sp)
                    Text(
                        s.userCode.chunked(4).joinToString(" "),
                        color = Ink, fontSize = 72.sp, fontWeight = FontWeight.Bold,
                        fontFamily = Display, letterSpacing = 8.sp,
                    )
                }
                Column(
                    Modifier.fillMaxHeight().background(PanelRaised).padding(horizontal = 24.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Caps(t(R.string.login_expires), Muted, 14.sp)
                    Text(
                        "%d:%02d".format(secondsLeft / 60, secondsLeft % 60),
                        color = Ink, fontSize = 40.sp, fontFamily = Display,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(t(R.string.login_auto_advance), color = Muted, fontSize = 15.sp)
        }
        Spacer(Modifier.width(48.dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            QrCode(s.verificationUri, Modifier.width(220.dp))
            Spacer(Modifier.height(10.dp))
            Caps(t(R.string.login_or_scan), Muted, 14.sp)
        }
    }
}

@Composable
private fun LoginError(message: String, onRetry: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column {
        Caps(t(R.string.login_failed), Ink, 32.sp)
        Spacer(Modifier.height(6.dp))
        Text(message, color = Muted, fontSize = 16.sp)
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onRetry,
            modifier = Modifier.focusRequester(focus),
            shape = ButtonDefaults.shape(RoundedCornerShape(4.dp)),
            colors = ButtonDefaults.colors(
                containerColor = Panel, contentColor = Ink,
                focusedContainerColor = Focus, focusedContentColor = Bg,
            ),
        ) { Caps(t(R.string.retry), Color.Unspecified, 16.sp) }
    }
}
