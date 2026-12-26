package com.hex.droid

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import com.hex.droid.keyboard.HardwareShortcut
import com.hex.droid.typing.TypingPreferences

/** Show shortcuts for a physical keyboard under Dictation › Advanced. Keep the choices when disabled. */
@Composable
internal fun HardwareKeyboardRows(typing: TypingPreferences, revision: Int, shortcuts: () -> Unit) {
    val on = remember(revision) { typing.hardwareKeyboard }
    val shortcut = remember(revision) { typing.hardwareShortcut }
    val hold = remember(revision) { typing.hardwareShortcutHold }
    // Off, Android hides the input view with a physical keyboard attached and no key of it is read.
    Toggle(stringResource(R.string.hardware_keyboard), stringResource(R.string.hardware_keyboard_detail),
        on, noteLines = Int.MAX_VALUE) { typing.hardwareKeyboard = it }
    if (!on) return
    Rule()
    Entry(stringResource(R.string.hardware_shortcut), stringResource(R.string.hardware_shortcut_detail),
        value = stringResource(shortcut.label), action = shortcuts, noteLines = Int.MAX_VALUE)
    if (shortcut == HardwareShortcut.Off) return
    Rule()
    Toggle(stringResource(R.string.hardware_shortcut_hold), stringResource(R.string.hardware_shortcut_hold_detail),
        hold, noteLines = Int.MAX_VALUE) { typing.hardwareShortcutHold = it }
}

/** Return to Dictation when a shortcut is chosen. */
@Composable
internal fun HardwareShortcutPage(typing: TypingPreferences, revision: Int, done: () -> Unit) {
    val chosen = remember(revision) { typing.hardwareShortcut }
    Card {
        HardwareShortcut.entries.forEachIndexed { i, it ->
            if (i != 0) Rule()
            Entry(stringResource(it.label), value = if (it == chosen) "✓" else "",
                action = { typing.hardwareShortcut = it; done() })
        }
    }
}
