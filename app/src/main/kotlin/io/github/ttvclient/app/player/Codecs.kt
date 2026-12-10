package io.github.ttvclient.app.player

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import io.github.ttvclient.app.AppSettings

/** Twitch codec names this TV decodes in hardware at 1080p60 or better. */
val hardwareCodecs: List<String> by lazy {
    val decoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        .filter { !it.isEncoder && !it.name.startsWith("OMX.google.") && !it.name.startsWith("c2.android.") }
    listOf("av1" to "video/av01", "h265" to "video/hevc").filter { (_, mime) -> decoders.any { it.plays1080p60(mime) } }.map { it.first }
}

private fun MediaCodecInfo.plays1080p60(mime: String): Boolean =
    supportedTypes.any { it.equals(mime, ignoreCase = true) } &&
        runCatching { getCapabilitiesForType(mime).videoCapabilities.areSizeAndRateSupported(1920, 1080, 60.0) }.getOrDefault(false)

/** The `supported_codecs` to ask Twitch for: H.264 alone unless the TV and the setting allow more. */
fun twitchCodecs(settings: AppSettings): String =
    if (settings.highQuality && hardwareCodecs.isNotEmpty()) (hardwareCodecs + "h264").joinToString(",") else "avc1"
