package io.github.ttvclient.app

import android.content.Context

class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var showResume: Boolean
        get() = prefs.getBoolean(SHOW_RESUME, true)
        set(v) = prefs.edit().putBoolean(SHOW_RESUME, v).apply()

    private companion object {
        const val SHOW_RESUME = "show_resume"
    }
}
