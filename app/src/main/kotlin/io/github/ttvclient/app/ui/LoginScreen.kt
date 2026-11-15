package io.github.ttvclient.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.Text
import io.github.ttvclient.app.auth.LoginState
import io.github.ttvclient.app.auth.LoginViewModel
import kotlinx.coroutines.delay

internal val TwitchPurple = Color(0xFFBF94FF)

/** Device-code sign-in: the code to type at twitch.tv/activate, and a QR that pre-fills it. */
@Composable
fun LoginScreen(vm: LoginViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    Box(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .padding(horizontal = 48.dp, vertical = 27.dp), // overscan-safe
        contentAlignment = Alignment.Center,
    ) {
        when (val s = state) {
            LoginState.Loading, LoginState.Done -> Text("Obteniendo código…", color = Muted, fontSize = 20.sp)
            is LoginState.Error -> LoginError(s.message, vm::start)
            is LoginState.Code -> CodePanel(s)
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
    Row(horizontalArrangement = Arrangement.spacedBy(64.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.widthIn(max = 560.dp)) {
            Text("Inicia sesión con Twitch", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(28.dp))
            Text(
                buildAnnotatedString {
                    append("1. En tu teléfono o computadora, abre ")
                    withStyle(SpanStyle(color = TwitchPurple, fontWeight = FontWeight.Bold)) { append("twitch.tv/activate") }
                },
                color = Color.White, fontSize = 20.sp,
            )
            Spacer(Modifier.height(10.dp))
            Text("2. Introduce este código:", color = Color.White, fontSize = 20.sp)
            Spacer(Modifier.height(16.dp))
            Text(
                s.userCode.chunked(4).joinToString(" "),
                Modifier.background(Panel, RoundedCornerShape(10.dp)).padding(horizontal = 28.dp, vertical = 14.dp),
                color = Color.White, fontSize = 56.sp, fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace, letterSpacing = 6.sp,
            )
            Spacer(Modifier.height(20.dp))
            Text(
                "El código caduca en %d:%02d. Esta pantalla avanza sola cuando lo apruebes.".format(secondsLeft / 60, secondsLeft % 60),
                color = Muted, fontSize = 16.sp,
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            QrCode(s.verificationUri, Modifier.width(240.dp))
            Spacer(Modifier.height(12.dp))
            Text("O escanea con tu teléfono", color = Muted, fontSize = 16.sp)
        }
    }
}

@Composable
private fun LoginError(message: String, onRetry: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("No se pudo obtener un código de Twitch", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(message, color = Muted, fontSize = 16.sp)
        Spacer(Modifier.height(24.dp))
        Button(onClick = onRetry, modifier = Modifier.focusRequester(focus)) { Text("Reintentar") }
    }
}
