package io.github.ttvclient.app

import android.content.Context

/** User preferences kept on this device. */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Whether Home lists the VODs you left unfinished. */
    var showResume: Boolean
        get() = prefs.getBoolean(SHOW_RESUME, true)
        set(v) = prefs.edit().putBoolean(SHOW_RESUME, v).apply()

    private companion object {
        const val SHOW_RESUME = "show_resume"
    }
}
