package io.github.ttvclient.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RadialGradientShader
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import kotlinx.coroutines.delay
import kotlin.random.Random

/** Home background in season: a wine glow behind the title that fades to [Bg] by the right edge. One shader, built once per size. */
val FestiveBackground = object : ShaderBrush() {
    override fun createShader(size: Size): Shader = RadialGradientShader(
        center = Offset(size.width * 0.08f, 0f),
        radius = size.width * 0.9f,
        colors = listOf(Color(0xFF2C1325), Color(0xFF1A0F1E), Bg),
        colorStops = listOf(0f, 0.4f, 0.8f),
    )
}

/** Frame interval of the effect. Snow at the display rate cost ~45% of a core on the TV; 12 fps is enough for slow flakes. */
private const val TICK_MS = 83L

/** Falling snow over [content] on a wine background. One canvas, redrawn at [TICK_MS]; no layout cost. */
@Composable
fun Festive(content: @Composable () -> Unit) {
    val flakes = remember { List(30) { Triple(Random.nextFloat(), 0.02f + Random.nextFloat() * 0.04f, 1.5f + Random.nextFloat() * 2.5f) } }
    var ms by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        val start = System.nanoTime()
        while (true) {
            delay(TICK_MS)
            ms = (System.nanoTime() - start) / 1_000_000
        }
    }
    Box(Modifier.fillMaxSize()) {
        content()
        // `ms` is read only inside the draw lambda, so a tick redraws this canvas and recomposes nothing.
        Canvas(Modifier.fillMaxSize()) {
            val s = ms / 1000f
            flakes.forEachIndexed { i, (x, v, r) ->
                val y = (s * v + i * 0.137f) % 1f
                drawCircle(Ink.copy(alpha = 0.7f), r, Offset(x * size.width, y * size.height))
            }
        }
    }
}
