package io.github.ttvclient.app.perf

import android.os.Debug
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PerfSample(
    /** Process CPU as % of ONE core (can exceed 100 on multi-core). */
    val cpuPercent: Float = 0f,
    val cores: Int = Runtime.getRuntime().availableProcessors(),
    val javaHeapMb: Float = 0f,
    val nativeHeapMb: Float = 0f,
    /** Proportional set size: the number to compare across devices. Sampled every 5 s. */
    val pssMb: Float = 0f,
    val fps: Int = 0,
    /** Frames slower than 33 ms in the last second. */
    val jankFrames: Int = 0,
)

/**
 * Lightweight in-app CPU / memory / frame-rate sampler. Also logs one CSV line per second under
 * the `PerfHud` tag so a run on a real TV can be captured with `adb logcat -s PerfHud`.
 *
 * This is a sanity check, not a profiler: use Perfetto (scripts/perf.sh) for the real analysis.
 */
class PerfMonitor(private val extra: () -> String = { "" }) {
    private val _sample = MutableStateFlow(PerfSample())
    val sample: StateFlow<PerfSample> = _sample.asStateFlow()

    @Volatile private var frames = 0
    @Volatile private var jank = 0
    private var lastFrameNs = 0L
    private var running = false

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            if (lastFrameNs != 0L && frameTimeNanos - lastFrameNs > 33_000_000L) jank++
            lastFrameNs = frameTimeNanos
            frames++
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    /** Must be called from the main thread. Stops when [scope] is cancelled. */
    fun start(scope: CoroutineScope) {
        running = true
        lastFrameNs = 0L
        Choreographer.getInstance().postFrameCallback(frameCallback)
        Log.i(TAG, "csv,header,uptime_ms,cpu_pct_one_core,cores,java_heap_mb,native_heap_mb,pss_mb,fps,jank,extra")
        scope.launch {
            var lastCpu = Process.getElapsedCpuTime()
            var lastWall = SystemClock.elapsedRealtime()
            var pss = 0f
            var tick = 0
            try {
                while (isActive) {
                    delay(1_000)
                    val cpu = Process.getElapsedCpuTime()
                    val wall = SystemClock.elapsedRealtime()
                    if (tick++ % 5 == 0) pss = withContext(Dispatchers.IO) { readPssMb() }
                    val rt = Runtime.getRuntime()
                    val s = PerfSample(
                        cpuPercent = 100f * (cpu - lastCpu) / (wall - lastWall).coerceAtLeast(1),
                        javaHeapMb = (rt.totalMemory() - rt.freeMemory()) / MB,
                        nativeHeapMb = Debug.getNativeHeapAllocatedSize() / MB,
                        pssMb = pss,
                        fps = frames,
                        jankFrames = jank,
                    )
                    frames = 0
                    jank = 0
                    lastCpu = cpu
                    lastWall = wall
                    _sample.value = s
                    Log.i(
                        TAG,
                        // Locale.US: a Spanish-locale TV would otherwise write "12,5" and break the CSV.
                        String.format(
                            java.util.Locale.US,
                            "csv,$wall,%.1f,%d,%.1f,%.1f,%.1f,%d,%d,%s",
                            s.cpuPercent, s.cores, s.javaHeapMb, s.nativeHeapMb, s.pssMb, s.fps, s.jankFrames, extra(),
                        ),
                    )
                }
            } finally {
                running = false
            }
        }
    }

    private fun readPssMb(): Float {
        val info = Debug.MemoryInfo()
        Debug.getMemoryInfo(info)
        return info.totalPss / 1024f
    }

    companion object {
        const val TAG = "PerfHud"
        private const val MB = 1024f * 1024f
    }
}
