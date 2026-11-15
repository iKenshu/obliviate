package io.github.ttvclient.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.Typeface

// «Transmisión»: graphite broadcast palette. The orange signal is reserved for EN VIVO.
internal val Bg = Color(0xFF111216)
internal val Panel = Color(0xFF1C1E25)
internal val PanelRaised = Color(0xFF262932)
internal val Ink = Color(0xFFF2F2EE)
internal val Muted = Color(0xFF9A9CA6)
internal val Signal = Color(0xFFFF5A1F)

/**
 * Condensed caps for headings, tags and the lower third. Uses the system's condensed sans until
 * Saira Condensed is bundled in res/font.
 */
internal val Display: FontFamily =
    FontFamily(Typeface(android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.NORMAL)))
