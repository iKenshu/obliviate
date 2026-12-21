package io.github.ttvclient.app

import android.content.Context

class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var showResume: Boolean
        get() = prefs.getBoolean(SHOW_RESUME, true)
        set(v) = prefs.edit().putBoolean(SHOW_RESUME, v).apply()

    var language: Language
        get() = Language.entries.firstOrNull { it.name == prefs.getString(LANGUAGE, null) } ?: Language.SYSTEM
        set(v) = prefs.edit().putString(LANGUAGE, v.name).apply()

    /** Ask Twitch for HEVC/AV1 renditions (above 1080p) when the TV decodes them. */
    var highQuality: Boolean
        get() = prefs.getBoolean(HIGH_QUALITY, true)
        set(v) = prefs.edit().putBoolean(HIGH_QUALITY, v).apply()

    /** Snow and lights on Home. Off by default: the TV is the limit, not the season. */
    var festive: Boolean
        get() = prefs.getBoolean(FESTIVE, false)
        set(v) = prefs.edit().putBoolean(FESTIVE, v).apply()

    /** Whether the "went live" card is silenced for this channel. */
    fun isMuted(userId: String): Boolean = userId in prefs.getStringSet(MUTED, emptySet()).orEmpty()

    fun setMuted(userId: String, muted: Boolean) {
        val old = prefs.getStringSet(MUTED, emptySet()).orEmpty()
        prefs.edit().putStringSet(MUTED, if (muted) old + userId else old - userId).apply()
    }

    /** The YouTube `@handle` whose chat is mixed into Twitch channel [login], or null. */
    fun youTube(login: String): String? = prefs.getString("youtube_${login.lowercase()}", null)

    fun setYouTube(login: String, handle: String?) = prefs.edit().putString("youtube_${login.lowercase()}", handle).apply()

    private companion object {
        const val SHOW_RESUME = "show_resume"
        const val LANGUAGE = "language"
        const val HIGH_QUALITY = "high_quality"
        const val FESTIVE = "festive"
        const val MUTED = "muted_alerts"
    }
}
