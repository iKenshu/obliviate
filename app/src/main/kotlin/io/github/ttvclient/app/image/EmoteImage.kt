package io.github.ttvclient.app.image

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import coil3.asDrawable
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import io.github.ttvclient.emotes.Emote
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicInteger

/**
 * Caps how many animated emotes play at once. Each animated emote on screen holds a slot while
 * it is composed; when none are free it is drawn from its static URL instead. Animated images
 * cost a decode per frame, which is what kills cheap TV SoCs.
 * [recent] is how many of the newest chat messages may animate at all: the eye follows the bottom
 * of the chat, so older lines would only burn slots.
 */
class AnimationBudget(@Volatile var max: Int, @Volatile var recent: Int = Int.MAX_VALUE) {
    private val inUse = AtomicInteger()
    val active: Int get() = inUse.get()

    fun tryAcquire(): Boolean {
        while (true) {
            val c = inUse.get()
            if (c >= max) return false
            if (inUse.compareAndSet(c, c + 1)) return true
        }
    }

    fun release() {
        inUse.decrementAndGet()
    }
}

private class AnimationSlot(private val budget: AnimationBudget?, wants: Boolean) : RememberObserver {
    val granted = wants && (budget?.tryAcquire() ?: true)
    override fun onRemembered() = Unit
    override fun onForgotten() = free()
    override fun onAbandoned() = free()
    private fun free() {
        if (granted) budget?.release()
    }
}

/**
 * Draws one emote at [height], decoding at exactly the on-screen pixel size, plus any zero-width
 * [overlays] centered on top of it.
 */
@Composable
fun EmoteImage(
    emote: Emote,
    height: Dp,
    budget: AnimationBudget?,
    modifier: Modifier = Modifier,
    overlays: List<Emote> = emptyList(),
    animate: Boolean = true,
) {
    val width = height * maxOf(emote.aspectRatio, overlays.maxOfOrNull { it.aspectRatio } ?: 0f)
    Box(modifier.size(width, height), contentAlignment = Alignment.Center) {
        SingleEmote(emote, height, budget, animate)
        overlays.forEach { SingleEmote(it, height, budget, animate) }
    }
}

@Composable
private fun SingleEmote(emote: Emote, height: Dp, budget: AnimationBudget?, allowed: Boolean) {
    val animate = remember(emote.id, budget, allowed) { AnimationSlot(budget, emote.animated && allowed) }.granted
    val density = LocalDensity.current
    val heightPx = with(density) { height.roundToPx() }.coerceAtLeast(1)
    val widthPx = (heightPx * emote.aspectRatio).toInt().coerceAtLeast(1)
    val url = emote.urlFor(heightPx / emote.height.coerceAtLeast(1).toFloat(), static = !animate)
    val ctx = LocalPlatformContext.current
    val request = remember(url, widthPx, heightPx) {
        ImageRequest.Builder(ctx)
            .data(url)
            .size(widthPx, heightPx)
            .build()
    }
    val modifier = Modifier.size(height * emote.aspectRatio, height)
    if (animate) {
        AnimatedEmote(request, widthPx, heightPx, emote.code, modifier)
    } else {
        AsyncImage(
            model = request,
            contentDescription = emote.code,
            contentScale = ContentScale.Fit,
            modifier = modifier,
        )
    }
}

/**
 * One clock for every animated emote on screen.
 *
 * Left alone, each animated drawable invalidates on its own frame schedule, and every
 * invalidation redraws the whole window (~5 ms UI + ~10 ms RenderThread on a Realtek TV SoC).
 * A handful of emotes with unaligned frame delays pushes that to 40–60 full redraws per second.
 * Ticking them together caps redraws at [fps] no matter how many emotes animate.
 */
object EmoteClock {
    @Volatile var fps: Int = 30
    internal val tick = mutableIntStateOf(0)
    private val subscribers = AtomicInteger()

    internal fun subscribe() = subscribers.incrementAndGet()
    internal fun unsubscribe() = subscribers.decrementAndGet()

    /** Run from the activity's composition; ticks only while some emote is animating. */
    suspend fun run() {
        while (true) {
            delay(1000L / fps.coerceIn(1, 60))
            if (subscribers.get() > 0) tick.intValue++
        }
    }
}

/**
 * Renders an animated drawable into a small software bitmap, one frame per [EmoteClock] tick.
 * The drawable's callback is cleared so it can never schedule redraws by itself, and drawing it
 * on a software canvas keeps HWUI from driving it on the RenderThread.
 */
private class FrameSource(private val drawable: Drawable, width: Int, height: Int) {
    private val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap)
    val image: ImageBitmap = bitmap.asImageBitmap()

    init {
        drawable.callback = null
        // Fit the drawable's intrinsic size inside the bitmap, centered.
        val iw = drawable.intrinsicWidth.takeIf { it > 0 } ?: width
        val ih = drawable.intrinsicHeight.takeIf { it > 0 } ?: height
        val scale = minOf(width / iw.toFloat(), height / ih.toFloat())
        val w = (iw * scale).toInt()
        val h = (ih * scale).toInt()
        val l = (width - w) / 2
        val t = (height - h) / 2
        drawable.setBounds(l, t, l + w, t + h)
    }

    val isAnimated: Boolean get() = drawable is Animatable

    fun start() = (drawable as? Animatable)?.start()
    fun stop() = (drawable as? Animatable)?.stop()

    private var lastTick = -1

    /** Renders at most once per [tick], so instances sharing this source cost one draw per tick. */
    fun render(tick: Int = -1): ImageBitmap {
        if (tick != -1 && tick == lastTick) return image
        lastTick = tick
        bitmap.eraseColor(0)
        drawable.draw(canvas)
        return image
    }
}

@Composable
private fun AnimatedEmote(request: ImageRequest, widthPx: Int, heightPx: Int, description: String, modifier: Modifier) {
    val ctx = LocalPlatformContext.current
    var frames by remember(request) { mutableStateOf<FrameSource?>(null) }
    val key = remember(request) { "${request.data}@${widthPx}x$heightPx" }
    LaunchedEffect(request) {
        // FrameSource draws on a software canvas, which throws on a HARDWARE bitmap. An "animated"
        // emote can still decode to a single still frame (a BitmapDrawable), so never allow those.
        val soft = request.newBuilder().allowHardware(false).build()
        SharedFrames.peek(key)?.let { frames = SharedFrames.acquire(key) { it }; return@LaunchedEffect }
        val image = (ctx.imageLoader.execute(soft) as? SuccessResult)?.image ?: return@LaunchedEffect
        val create = { FrameSource(image.asDrawable(ctx.resources), widthPx, heightPx) }
        frames = SharedFrames.acquire(key, create)
    }
    DisposableEffect(frames) {
        val f = frames
        if (f != null) {
            f.start()
            EmoteClock.subscribe()
        }
        onDispose {
            if (f != null) {
                SharedFrames.release(key)
                EmoteClock.unsubscribe()
            }
        }
    }
    Spacer(
        modifier
            .semantics { contentDescription = description }
            // Own RenderNode: a tick re-records only this emote, not the nearest ancestor layer
            // (which without this is the window root, i.e. the whole screen).
            .graphicsLayer()
            .drawBehind {
                val f = frames ?: return@drawBehind
                // Reading the tick here invalidates only this node's draw, never recomposition.
                val tick = EmoteClock.tick.intValue
                drawImage(f.render(tick), dstSize = IntSize(size.width.toInt(), size.height.toInt()))
            },
    )
}

/**
 * One FrameSource per (url, size), shared by every instance of that emote: the animation decodes
 * and renders once per tick however many times the emote is on screen.
 */
private object SharedFrames {
    private class Entry(val source: FrameSource, var refs: Int)
    private val map = HashMap<String, Entry>()

    @Synchronized fun acquire(key: String, create: () -> FrameSource): FrameSource {
        val e = map.getOrPut(key) { Entry(create(), 0) }
        e.refs++
        return e.source
    }

    @Synchronized fun peek(key: String): FrameSource? = map[key]?.source

    @Synchronized fun release(key: String) {
        val e = map[key] ?: return
        if (--e.refs <= 0) { e.source.stop(); map.remove(key) }
    }
}

/**
 * A chat GIF or link image, fit inside [maxWidth] × [height] and left-aligned. Animates on the
 * shared [EmoteClock] when [budget] has a free slot; otherwise shows the first frame.
 */
@Composable
fun ChatImage(url: String, maxWidth: Dp, height: Dp, budget: AnimationBudget?, description: String, modifier: Modifier = Modifier, allowed: Boolean = true) {
    val animate = remember(url, budget, allowed) { AnimationSlot(budget, wants = allowed) }.granted
    val ctx = LocalPlatformContext.current
    val density = LocalDensity.current
    val maxWpx = with(density) { maxWidth.roundToPx() }.coerceAtLeast(1)
    val hPx = with(density) { height.roundToPx() }.coerceAtLeast(1)
    var frames by remember(url) { mutableStateOf<FrameSource?>(null) }
    var fitted by remember(url) { mutableStateOf<IntSize?>(null) }
    LaunchedEffect(url, maxWpx, hPx) {
        val request = ImageRequest.Builder(ctx)
            .data(url)
            .size(maxWpx, hPx)
            // FrameSource draws on a software canvas, which can't take hardware bitmaps.
            .allowHardware(false)
            .build()
        val drawable = (ctx.imageLoader.execute(request) as? SuccessResult)?.image?.asDrawable(ctx.resources)
            ?: return@LaunchedEffect
        val iw = drawable.intrinsicWidth.takeIf { it > 0 } ?: maxWpx
        val ih = drawable.intrinsicHeight.takeIf { it > 0 } ?: hPx
        val scale = minOf(maxWpx / iw.toFloat(), hPx / ih.toFloat())
        val w = (iw * scale).toInt().coerceAtLeast(1)
        val h = (ih * scale).toInt().coerceAtLeast(1)
        fitted = IntSize(w, h)
        frames = FrameSource(drawable, w, h)
    }
    DisposableEffect(frames, animate) {
        val f = frames
        val playing = f != null && animate && f.isAnimated
        if (playing) {
            f!!.start()
            EmoteClock.subscribe()
        }
        onDispose {
            if (playing) {
                f!!.stop()
                EmoteClock.unsubscribe()
            }
        }
    }
    val s = fitted
    val boxModifier = if (s == null) {
        modifier.size(height * 1.6f, height)
    } else {
        with(density) { modifier.size(s.width.toDp(), s.height.toDp()) }
    }
    Spacer(
        boxModifier
            .semantics { contentDescription = description }
            .graphicsLayer()
            .drawBehind {
                val f = frames ?: return@drawBehind
                if (animate && f.isAnimated) EmoteClock.tick.intValue
                drawImage(f.render(), dstSize = IntSize(size.width.toInt(), size.height.toInt()))
            },
    )
}
