package io.github.ttvclient.app.ui

import android.os.SystemClock
import io.github.ttvclient.app.R
import io.github.ttvclient.app.t
import io.github.ttvclient.app.tp
import kotlinx.coroutines.flow.MutableStateFlow

private val MINUTES = listOf(0, 15, 30, 60, 90)

class SleepTimer(val minutes: Int, val endsAtMs: Long)

/** Lives with the process so it survives channel changes; MainActivity acts when it runs out. */
object Sleep {
    val timer = MutableStateFlow<SleepTimer?>(null)

    fun choose(choice: Int) {
        val m = MINUTES[choice]
        timer.value = if (m == 0) null else SleepTimer(m, SystemClock.elapsedRealtime() + m * 60_000L)
    }
}

internal fun sleepControl(timer: SleepTimer?): Control {
    val labels = MINUTES.map { if (it == 0) t(R.string.off) else tp(R.plurals.minutes, it) }
    val selected = MINUTES.indexOf(timer?.minutes ?: 0)
    return Control(ControlKind.Sleep, Icons.Sleep, t(R.string.sleep_timer), labels[selected].takeIf { timer != null }, labels, selected, on = timer != null)
}
