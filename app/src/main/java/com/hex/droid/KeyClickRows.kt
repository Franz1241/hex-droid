package com.hex.droid

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import com.hex.droid.keyboard.KeyClick
import com.hex.droid.keyboard.KeyClickPlayer
import com.hex.droid.keyboard.KeyClickTheme
import com.hex.droid.typing.TypingPreferences

private val KeyClickTheme.label get() = when (this) {
    KeyClickTheme.Marble -> R.string.key_click_marble
    KeyClickTheme.MarbleDry -> R.string.key_click_marble_dry
    KeyClickTheme.MarbleRing -> R.string.key_click_marble_ring
    KeyClickTheme.System -> R.string.key_click_system
    KeyClickTheme.Creamy -> R.string.key_click_creamy
    KeyClickTheme.SoftTap -> R.string.key_click_soft_tap
    KeyClickTheme.Clicky -> R.string.key_click_clicky
    KeyClickTheme.Classic -> R.string.key_click_classic
}

/** A single player previews the theme and the slider, with the keyboard's ringer policy. */
@Composable
internal fun KeyClickRows(typing: TypingPreferences, revision: Int) {
    val on = remember(revision) { typing.soundOnKeypress }
    Toggle(stringResource(R.string.sound_on_keypress), stringResource(R.string.sound_on_keypress_detail),
        on, noteLines = Int.MAX_VALUE) {
        typing.soundOnKeypress = it
    }
    if (!on) return
    val context = LocalContext.current
    val theme = remember(revision) { typing.keyClickTheme }
    // Saved when the drag ends, so the settings listener doesn't recompose the page at every step.
    var percent by remember(revision) { mutableIntStateOf(typing.keyClickPercent) }
    var preview by remember { mutableStateOf<KeyClickPlayer?>(null) }
    DisposableEffect(context) {
        val player = KeyClickPlayer(context)
        player.configure(true, percent, theme)
        preview = player
        onDispose { player.release() }
    }
    var expanded by rememberSaveable { mutableStateOf(false) }
    Rule()
    Entry(stringResource(R.string.key_click_theme), value = stringResource(theme.label), action = { expanded = !expanded })
    val name = stringResource(R.string.key_click_volume)
    val ink = colorResource(R.color.ink)
    val track = colorResource(R.color.modifier)
    if (expanded) Column(Modifier.selectableGroup()) {
        for (choice in KeyClickTheme.entries) {
            Row(Modifier.fillMaxWidth().selectable(choice == theme, role = Role.RadioButton) {
                typing.keyClickTheme = choice
                preview?.audition(choice, percent, burst = true)
            }.heightIn(min = 48.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                RadioButton(selected = choice == theme, onClick = null,
                    colors = RadioButtonDefaults.colors(selectedColor = ink, unselectedColor = ink))
                Label(stringResource(choice.label))
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Slider(value = percent.toFloat(),
            onValueChange = { v ->
                val p = KeyClick.clamp((v / KeyClick.STEP).roundToInt() * KeyClick.STEP)
                if (p != percent) {
                    percent = p
                    preview?.audition(theme, p, burst = false)
                }
            },
            onValueChangeFinished = { typing.keyClickPercent = percent },
            valueRange = KeyClick.MIN.toFloat()..KeyClick.MAX.toFloat(),
            steps = (KeyClick.MAX - KeyClick.MIN) / KeyClick.STEP - 1,
            colors = SliderDefaults.colors(thumbColor = ink, activeTrackColor = ink, inactiveTrackColor = track,
                activeTickColor = track, inactiveTickColor = ink),
            modifier = Modifier.weight(1f).semantics { contentDescription = name })
        Label(stringResource(R.string.key_click_volume_percent, percent), size = 14,
            mod = Modifier.widthIn(min = 44.dp))
    }
}
