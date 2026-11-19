package io.github.ttvclient.app.player

import android.content.Context

/** A video rendition as the viewer picks it. */
data class Quality(val height: Int, val fps: Int) {
    val label: String get() = "${height}p" + if (fps >= 50) "$fps" else ""
}

/** Chat layout: hidden, floating over the video, or a side column of a given width. */
enum class ChatSize(val label: String, val widthDp: Int) {
    HIDDEN("Oculto", 0), OVERLAY("Superpuesto", 288), NARROW("Estrecho", 240), NORMAL("Normal", 288), WIDE("Ancho", 384);

    /** Takes a column beside the video (and so shrinks it). */
    val isSide: Boolean get() = this != HIDDEN && this != OVERLAY
}

enum class ChatText(val label: String, val scale: Float) {
    SMALL("Pequeño", 0.85f), NORMAL("Normal", 1f), LARGE("Grande", 1.2f),
}

/** Player options that carry over between channels and app restarts. */
class PlayerPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("player", Context.MODE_PRIVATE)

    /** null = automatic (best rendition the TV supports). */
    var quality: Quality?
        get() = prefs.getInt("quality_height", 0).takeIf { it > 0 }?.let { Quality(it, prefs.getInt("quality_fps", 0)) }
        set(q) = prefs.edit().putInt("quality_height", q?.height ?: 0).putInt("quality_fps", q?.fps ?: 0).apply()

    var chatSize: ChatSize
        get() = enumOr(prefs.getString("chat_size", null), ChatSize.NORMAL)
        set(v) = prefs.edit().putString("chat_size", v.name).apply()

    var chatText: ChatText
        get() = enumOr(prefs.getString("chat_text", null), ChatText.NORMAL)
        set(v) = prefs.edit().putString("chat_text", v.name).apply()

    private inline fun <reified E : Enum<E>> enumOr(name: String?, fallback: E): E =
        name?.let { runCatching { enumValueOf<E>(it) }.getOrNull() } ?: fallback
}
