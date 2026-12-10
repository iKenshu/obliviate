package io.github.ttvclient.app.ui

import io.github.ttvclient.app.R
import io.github.ttvclient.app.t
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.ttvclient.app.AppSettings
import io.github.ttvclient.app.AppText
import io.github.ttvclient.app.Language
import io.github.ttvclient.app.tp
import io.github.ttvclient.app.BuildConfig
import io.github.ttvclient.app.player.VodProgress
import io.github.ttvclient.app.player.hardwareCodecs

@Composable
fun SettingsScreen(settings: AppSettings, progress: VodProgress) {
    var showResume by remember { mutableStateOf(settings.showResume) }
    var language by remember { mutableStateOf(settings.language) }
    var highQuality by remember { mutableStateOf(settings.highQuality) }
    var saved by remember { mutableIntStateOf(progress.count()) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { first.requestFocus() }
    }

    Column(Modifier.fillMaxSize().background(Bg).padding(start = 48.dp, end = 48.dp, top = 27.dp)) {
        Caps(t(R.string.settings_title), Ink, 30.sp)
        Spacer(Modifier.height(28.dp))
        Caps(t(R.string.settings_general), Muted, 18.sp)
        Spacer(Modifier.height(12.dp))
        Column(Modifier.width(860.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SettingRow(
                title = t(R.string.settings_language),
                detail = t(R.string.settings_language_detail),
                value = t(language.labelRes),
                modifier = Modifier.focusRequester(first),
            ) {
                language = Language.entries[(language.ordinal + 1) % Language.entries.size]
                settings.language = language
                AppText.use(language)
            }
            if (hardwareCodecs.isNotEmpty()) SettingRow(
                title = t(R.string.settings_high_quality),
                detail = t(R.string.settings_high_quality_detail),
                value = if (highQuality) t(R.string.yes) else t(R.string.no),
            ) {
                highQuality = !highQuality
                settings.highQuality = highQuality
            }
        }
        Spacer(Modifier.height(28.dp))
        Caps(t(R.string.settings_continue_watching), Muted, 18.sp)
        Spacer(Modifier.height(12.dp))
        Column(Modifier.width(860.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SettingRow(
                title = t(R.string.settings_show_on_home),
                detail = t(R.string.settings_show_on_home_detail),
                value = if (showResume) t(R.string.yes) else t(R.string.no),
            ) {
                showResume = !showResume
                settings.showResume = showResume
            }
            DeleteRow(saved) {
                progress.clear()
                saved = 0
            }
        }
        Spacer(Modifier.weight(1f))
        Text(t(R.string.settings_version, BuildConfig.VERSION_NAME), color = Muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 32.dp))
    }
}

@Composable
private fun DeleteRow(saved: Int, onDelete: () -> Unit) {
    var confirming by remember { mutableStateOf(false) }
    val none = saved == 0
    SettingRow(
        title = t(R.string.settings_clear_history),
        detail = when {
            none -> t(R.string.settings_no_saved)
            confirming -> tp(R.plurals.settings_delete_confirm, saved)
            else -> tp(R.plurals.settings_saved_count, saved)
        },
        value = if (confirming) t(R.string.settings_ok_to_delete) else "",
        danger = confirming,
        modifier = Modifier.onFocusChanged { if (!it.isFocused) confirming = false },
    ) {
        if (none) return@SettingRow
        if (confirming) { confirming = false; onDelete() } else confirming = true
    }
}

@Composable
private fun SettingRow(
    title: String, detail: String, value: String, modifier: Modifier = Modifier, danger: Boolean = false, onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(4.dp)
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(containerColor = Panel, focusedContainerColor = PanelRaised),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Focus), shape = shape)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Text(detail, color = if (danger) Signal else Muted, fontSize = 15.sp)
            }
            if (value.isNotEmpty()) {
                Spacer(Modifier.width(16.dp))
                Caps(value, if (danger) Signal else Ink, 18.sp)
            }
        }
    }
}
