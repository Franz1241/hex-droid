package com.hex.droid

import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import com.hex.droid.keyboard.CustomHeight
import com.hex.droid.typing.TypingPreferences

/** Custom height starts at the chosen preset. Rebuild the keyboard when the drag ends. */
@Composable
internal fun CustomHeightRows(typing: TypingPreferences, revision: Int) {
    val on = remember(revision) { typing.customHeight }
    // Saved when the drag ends, so the keyboard isn't rebuilt and the page recomposed at every step.
    var percent by remember(revision) { mutableIntStateOf(typing.customHeightPercent) }
    Toggle(stringResource(R.string.custom_height), stringResource(R.string.custom_height_detail), on) {
        typing.customHeight = it
    }
    if (!on) return
    StepSlider(stringResource(R.string.settings_keyboard_height), stringResource(R.string.custom_height_percent, percent),
        percent, CustomHeight.MIN, CustomHeight.MAX, CustomHeight.STEP,
        change = { percent = it }, done = { typing.customHeightPercent = percent })
}
