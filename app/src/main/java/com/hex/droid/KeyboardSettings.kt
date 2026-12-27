package com.hex.droid

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hex.droid.keyboard.ClipboardHistory
import com.hex.droid.keyboard.HoldDelay
import com.hex.droid.speech.SpeechPreferences
import com.hex.droid.typing.AdaptiveTouchModel
import com.hex.droid.typing.AdaptiveTouchStore
import com.hex.droid.typing.TypingPreferences
import com.hex.droid.words.ImportedWordsRows

@Composable
internal fun TypingPage(typing: TypingPreferences, revision: Int, open: (Page) -> Unit, practice: @Composable () -> Unit) {
    val context = LocalContext.current
    val autocorrect = remember(revision) { typing.autocorrect }
    val swipe = remember(revision) { typing.swipe }
    Section(R.string.corrections) {
        Toggle(stringResource(R.string.settings_autocorrect), stringResource(R.string.settings_autocorrect_detail), autocorrect) {
            typing.autocorrect = it
        }
        if (autocorrect) {
            Rule()
            Toggle(stringResource(R.string.settings_spatial), stringResource(R.string.settings_spatial_detail),
                remember(revision) { typing.spatial }) { typing.spatial = it }
        }
        Rule()
        Toggle(stringResource(R.string.settings_swipe), stringResource(R.string.settings_swipe_detail), swipe) { typing.swipe = it }
        Rule()
        Toggle(stringResource(R.string.settings_auto_capitalisation), stringResource(R.string.settings_auto_capitalisation_detail),
            remember(revision) { typing.autoCapitalize }) { typing.autoCapitalize = it }
    }
    Section(R.string.suggestions) {
        Toggle(stringResource(R.string.emoji_suggestions), stringResource(R.string.emoji_suggestions_detail),
            remember(revision) { typing.emojiSuggestions }) { typing.emojiSuggestions = it }
        Rule()
        Toggle(stringResource(R.string.emoji_search), stringResource(R.string.emoji_search_detail),
            remember(revision) { typing.emojiSearch }) { typing.emojiSearch = it }
        Rule()
        Toggle(stringResource(R.string.settings_swear_words), stringResource(R.string.settings_swear_words_detail),
            remember(revision) { typing.suggestSwearWords }) { typing.suggestSwearWords = it }
    }
    Section(R.string.words_section) {
        Toggle(stringResource(R.string.learn_words), stringResource(R.string.learn_words_detail),
            remember(revision) { typing.learnWords }) { typing.learnWords = it }
        Rule()
        Toggle(stringResource(R.string.learn_use), stringResource(R.string.learn_use_detail),
            remember(revision) { typing.learnUse }) { typing.learnUse = it }
        Rule()
        Entry(stringResource(R.string.learned_title), stringResource(R.string.learned_summary), action = { open(Page.Learned) })
        Rule()
        Entry(stringResource(R.string.settings_personal_dictionary), stringResource(R.string.settings_personal_dictionary_detail), "↗", {
            try {
                context.startActivity(Intent(Settings.ACTION_USER_DICTIONARY_SETTINGS))
            } catch (_: android.content.ActivityNotFoundException) {
                Toast.makeText(context, R.string.dictionary_unavailable, Toast.LENGTH_LONG).show()
            }
        })
    }
    practice()
    Expandable(R.string.typing_advanced) {
        Section(R.string.punctuation_spacing) {
            Toggle(stringResource(R.string.smart_quotes), stringResource(R.string.smart_quotes_detail),
                remember(revision) { typing.smartQuotes }) { typing.smartQuotes = it }
            Rule()
            Toggle(stringResource(R.string.marks_take_fix_space), stringResource(R.string.marks_take_fix_space_detail),
                remember(revision) { typing.marksTakeFixSpace }) { typing.marksTakeFixSpace = it }
            Rule()
            Toggle(stringResource(R.string.marks_keep_space), stringResource(R.string.marks_keep_space_detail),
                remember(revision) { typing.marksKeepSpace }) { typing.marksKeepSpace = it }
            Rule()
            Toggle(stringResource(R.string.closing_quote_takes_space), stringResource(R.string.closing_quote_takes_space_detail),
                remember(revision) { typing.closingQuoteTakesSpace }) { typing.closingQuoteTakesSpace = it }
        }
        Section(R.string.deleting) {
            if (swipe) {
                Toggle(stringResource(R.string.swipe_delete_letters), stringResource(R.string.swipe_delete_letters_detail),
                    remember(revision) { typing.swipeDeleteLetters }) { typing.swipeDeleteLetters = it }
                Rule()
            }
            DeleteWordsRows(typing, revision)
        }
        Section(R.string.tap_accuracy) {
            Toggle(stringResource(R.string.fast_taps), stringResource(R.string.fast_taps_detail),
                remember(revision) { typing.fastTaps }) { typing.fastTaps = it; if (!it) typing.forgetFastTapsGain() }
            Rule()
            Toggle(stringResource(R.string.letter_spaces), stringResource(R.string.letter_spaces_detail),
                remember(revision) { typing.letterSpaces }) { typing.letterSpaces = it }
            Rule()
            Toggle(stringResource(R.string.shifted_words), stringResource(R.string.shifted_words_detail),
                remember(revision) { typing.shiftedWords }) { typing.shiftedWords = it }
            Rule()
            TouchLearning(typing, revision)
        }
        Section(R.string.settings_keyboard) {
            Toggle(stringResource(R.string.emoji_favourites), stringResource(R.string.emoji_favourites_detail),
                remember(revision) { typing.emojiFavourites }) { typing.emojiFavourites = it }
            Rule()
            Toggle(stringResource(R.string.test_keyboard_on_home), stringResource(R.string.test_keyboard_on_home_detail),
                remember(revision) { typing.testKeyboardOnHome }) { typing.testKeyboardOnHome = it }
        }
        Expandable(R.string.migration_summary, R.string.coming_from_keyboard) {
            Card {
                ImportedWordsRows(typing, revision)
                Rule()
                Toggle(stringResource(R.string.swiftkey_layout), stringResource(R.string.swiftkey_layout_detail),
                    remember(revision) { typing.swiftKeyLayout }) { typing.swiftKeyLayout = it }
            }
        }
    }
}

@Composable
private fun TouchLearning(typing: TypingPreferences, revision: Int) {
    val context = LocalContext.current
    val adaptiveTouch = remember(revision) { typing.adaptiveTouch }
    val touchStatus = remember(revision, adaptiveTouch) {
        if (adaptiveTouch) AdaptiveTouchStore.get(context).let { it.taps to it.anyActive } else null
    }
    val touchStored = remember(revision) { AdaptiveTouchStore.stored(context) }
    var resettingTouch by remember { mutableStateOf(false) }
    Toggle(stringResource(R.string.adaptive_touch), stringResource(R.string.adaptive_touch_detail),
        adaptiveTouch) { typing.adaptiveTouch = it }
    touchStatus?.let { (taps, active) ->
        Label(if (active) stringResource(R.string.adaptive_touch_active) else stringResource(
            R.string.adaptive_touch_learning, minOf(taps, AdaptiveTouchModel.ACTIVE_TAPS), AdaptiveTouchModel.ACTIVE_TAPS),
            muted = true, size = 13, mod = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp))
    }
    if (adaptiveTouch || touchStored) {
        Rule()
        if (resettingTouch) {
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Label(stringResource(R.string.adaptive_touch_reset_confirm), size = 14, lines = 2,
                    mod = Modifier.weight(1f))
                Action(stringResource(R.string.learn_fixes_cancel)) { resettingTouch = false }
                Action(stringResource(R.string.adaptive_touch_reset_action)) {
                    AdaptiveTouchStore.clear(context); resettingTouch = false
                }
            }
        } else {
            Entry(stringResource(R.string.adaptive_touch_reset), stringResource(R.string.touch_reset_summary), action = { resettingTouch = true })
        }
    }
}

@Composable
internal fun KeysPage(typing: TypingPreferences, revision: Int, open: (Page) -> Unit) {
    val height = remember(revision) { typing.height }
    val customHeight = remember(revision) { if (typing.customHeight) typing.customHeightPercent else null }
    val accentFirst = remember(revision) { typing.accentFirst }
    val holdDelay = remember(revision) { typing.holdDelay }
    val holdSpace = remember(revision) { typing.holdSpace }
    val keyboardTools = remember(revision) { typing.keyboardTools }
    val keyColor = remember(revision) { typing.drawnKeyColor }
    Section(R.string.settings_keyboard) {
        Toggle(stringResource(R.string.number_row), stringResource(R.string.number_row_detail),
            remember(revision) { typing.numberRow }) { typing.numberRow = it }
        Rule()
        Entry(stringResource(R.string.settings_keyboard_height), stringResource(R.string.height_summary),
            value = if (customHeight != null) stringResource(R.string.custom_height_percent, customHeight) else stringResource(height.label),
            action = { open(Page.Height) })
        Rule()
        Toggle(stringResource(R.string.letter_symbols), stringResource(R.string.letter_symbols_detail),
            remember(revision) { typing.letterSymbols }) { typing.letterSymbols = it }
        Rule()
        Toggle(stringResource(R.string.settings_popups), stringResource(R.string.settings_popups_detail),
            remember(revision) { typing.popups }) { typing.popups = it }
    }
    Section(R.string.holding_keys) {
        Entry(stringResource(R.string.hold_letter),
            stringResource(if (accentFirst) R.string.hold_accent_first else R.string.hold_symbol_first),
            action = { open(Page.LetterHolds) })
        Rule()
        Entry(stringResource(R.string.hold_delay), stringResource(R.string.hold_delay_detail),
            value = if (holdDelay == HoldDelay.Custom) stringResource(R.string.hold_delay_millis, typing.holdKeysMillis)
                else stringResource(holdDelay.label), action = { open(Page.HoldDelays) })
        Rule()
        Entry(stringResource(R.string.hold_space), stringResource(R.string.hold_space_detail),
            value = stringResource(holdSpace.label), action = { open(Page.Holds) })
    }
    Section(R.string.suggestion_strip) {
        Toggle(stringResource(R.string.keyboard_tools), stringResource(R.string.keyboard_tools_detail), keyboardTools) {
            typing.keyboardTools = it
        }
    }
    Expandable(R.string.keys_advanced) {
        Card {
            Toggle(stringResource(R.string.hex_key_left), stringResource(R.string.hex_key_left_detail),
                remember(revision) { typing.hexKeyLeft }) { typing.hexKeyLeft = it }
            Rule()
            Toggle(stringResource(R.string.local_currency), stringResource(R.string.local_currency_detail),
                remember(revision) { typing.localCurrency }) { typing.localCurrency = it }
            Rule()
            Entry(stringResource(R.string.key_colors), stringResource(R.string.color_summary),
                value = stringResource(keyColor.label), action = { open(Page.KeyColors) })
        }
    }
}

@Composable
internal fun SoundPage(typing: TypingPreferences, speech: SpeechPreferences, revision: Int, open: (Page) -> Unit) {
    val haptics = remember(revision) { typing.haptics }
    val dictationSounds = remember(revision) { speech.dictationSounds }
    val soundSet = remember(revision) { speech.soundSet }
    Section(R.string.settings_keyboard) {
        KeyClickRows(typing, revision)
        Rule()
        Toggle(stringResource(R.string.settings_haptics), stringResource(R.string.settings_haptics_detail), haptics) {
            typing.haptics = it
        }
        if (haptics) {
            Rule()
            KeyVibrationRows(typing, revision)
        }
    }
    Section(R.string.settings_dictation) {
        DictationSoundRows(dictationSounds, soundSet, { speech.dictationSounds = it }) { open(Page.Sounds) }
    }
    Expandable(R.string.sound_advanced) {
        Card {
            if (haptics) {
                Toggle(stringResource(R.string.hold_click), stringResource(R.string.hold_click_detail),
                    remember(revision) { typing.holdClick }) { typing.holdClick = it }
                Rule()
                Toggle(stringResource(R.string.slide_ticks), stringResource(R.string.slide_ticks_detail),
                    remember(revision) { typing.slideTicks }) { typing.slideTicks = it }
                Rule()
            }
            Toggle(stringResource(R.string.volume_in_menu), stringResource(R.string.volume_in_menu_detail),
                remember(revision) { typing.volumeInMenu }) { typing.volumeInMenu = it }
        }
    }
}

@Composable
internal fun ClipboardSettingsPage(typing: TypingPreferences, revision: Int, open: (Page) -> Unit) {
    val context = LocalContext.current
    val history = remember(revision) { typing.clipboardHistory }
    val lifetime = remember(revision) { typing.clipLifetime }
    Section(R.string.saved_clips) {
        Toggle(stringResource(R.string.clipboard_history), stringResource(R.string.clipboard_history_detail), history) {
            typing.clipboardHistory = it
            if (it) ClipboardHistory.begin(context) else ClipboardHistory.deleteAll(context)
        }
        if (history) {
            Rule()
            Entry(stringResource(R.string.clip_lifetime), stringResource(R.string.lifetime_summary),
                value = stringResource(lifetime.label), action = { open(Page.ClipLifetimes) })
            Rule()
            ScreenshotRow(typing, revision)
        }
    }
    Section(R.string.suggestion_strip) {
        if (history) {
            val tools = remember(revision) { typing.keyboardTools }
            Toggle(stringResource(R.string.offer_copied),
                stringResource(if (tools) R.string.offer_copied_detail else R.string.offer_needs_tools),
                tools && remember(revision) { typing.offerCopied }, enabled = tools) { typing.offerCopied = it }
            Rule()
        }
        Toggle(stringResource(R.string.clipboard_keys), stringResource(R.string.clipboard_keys_detail),
            remember(revision) { typing.clipboardKeys }) { typing.clipboardKeys = it }
    }
}
