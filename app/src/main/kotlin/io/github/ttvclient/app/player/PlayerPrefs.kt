package io.github.ttvclient.app.player

import io.github.ttvclient.app.R
import io.github.ttvclient.app.t
import android.content.Context
import androidx.annotation.StringRes

data class Quality(val height: Int, val fps: Int) {
    val label: String get() = "${height}p" + if (fps >= 50) "$fps" else ""
}

enum class ChatSize(@StringRes private val labelRes: Int, val widthDp: Int) {
    HIDDEN(R.string.chat_size_hidden, 0), OVERLAY(R.string.chat_size_overlay, 288), COMPACT(R.string.chat_size_compact, 224), NARROW(R.string.chat_size_narrow, 240),
    NORMAL(R.string.chat_size_normal, 288), WIDE(R.string.chat_size_wide, 384);

    val label: String get() = t(labelRes)
    /** Drawn over the video instead of taking a column beside it. */
    val isOverlay: Boolean get() = this == OVERLAY || this == COMPACT
    val isSide: Boolean get() = this != HIDDEN && !isOverlay
}

enum class ChatText(@StringRes private val labelRes: Int, val scale: Float) {
    SMALL(R.string.text_small, 0.85f), NORMAL(R.string.text_normal, 1f), LARGE(R.string.text_large, 1.2f);

    val label: String get() = t(labelRes)
}

class PlayerPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("player", Context.MODE_PRIVATE)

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
