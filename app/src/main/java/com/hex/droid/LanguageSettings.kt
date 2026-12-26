package com.hex.droid

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import com.hex.droid.keyboard.KeyboardLetters
import com.hex.droid.speech.DictationLanguage
import com.hex.droid.speech.SpeechPreferences
import com.hex.droid.speech.Spoken
import com.hex.droid.typing.TypingPreferences

/** A variant changes the keys, while speech and the typing model keep the underlying language. */
internal data class LayoutChoice(val language: Spoken?, val variant: String? = null) {
    companion object {
        val common = listOf(LayoutChoice(null)) +
            Spoken.available().filter { it != Spoken.Arabic && it != Spoken.Korean }.map { LayoutChoice(it) }
        val more = listOf(LayoutChoice(Spoken.Arabic), LayoutChoice(Spoken.Korean),
            LayoutChoice(Spoken.Hungarian, KeyboardLetters.HUNGARIAN_QWERTY),
            LayoutChoice(Spoken.German, KeyboardLetters.COMPACT_GERMAN))

        fun selected(typing: TypingPreferences): LayoutChoice {
            val pinned = typing.pinnedLayout
            return more.firstOrNull { it.language == pinned && it.variant != null && it.variant in typing.layoutVariants } ?: LayoutChoice(pinned)
        }
    }
}

@Composable
private fun LayoutChoice.title() = when (variant) {
    KeyboardLetters.COMPACT_GERMAN -> stringResource(R.string.compact_german)
    KeyboardLetters.HUNGARIAN_QWERTY -> stringResource(R.string.hungarian_qwerty)
    else -> language?.label ?: stringResource(R.string.settings_automatic)
}

@Composable
internal fun LanguageSettings(page: Page, speech: SpeechPreferences, typing: TypingPreferences, revision: Int, open: (Page) -> Unit) {
    val separator = stringResource(R.string.language_list_separator)
    val languages = remember(revision, LocalConfiguration.current) { speech.languagesISpeak }
    val automatic = remember(revision, LocalConfiguration.current) { speech.automaticCandidates }
    val typed = remember(revision, LocalConfiguration.current) { speech.typed }.joinToString(separator) { it.label }
    val language = remember(revision) { speech.language }
    val layout = remember(revision) { LayoutChoice.selected(typing) }
    val languageList = automatic.joinToString(separator) { it.label }
    val layoutDetail = if (typed.isEmpty()) stringResource(R.string.settings_layout_follows, speech.spoken.label)
        else stringResource(R.string.settings_layout_automatic_languages, typed)
    when (page) {
        Page.Languages -> {
            Section(R.string.typing_dictation) {
                Entry(stringResource(R.string.languages_i_speak),
                    stringResource(R.string.languages_in_use_summary, languages.joinToString(separator) { it.label }),
                    action = { open(Page.LanguagesInUse) })
                Rule()
                Entry(stringResource(R.string.settings_keyboard_layout),
                    if (layout.language == null) layoutDetail else stringResource(R.string.pinned_layout_summary),
                    layout.title(), { open(Page.Layout) })
                Rule()
                Entry(stringResource(R.string.settings_dictation_language),
                    if (language == null) languageList else stringResource(R.string.single_language_summary),
                    language?.label ?: stringResource(R.string.settings_automatic), { open(Page.Language) })
            }
            Expandable(R.string.languages_advanced) {
                Card {
                    Toggle(stringResource(R.string.listen_for_language), stringResource(R.string.listen_for_language_detail),
                        remember(revision) { speech.listenForLanguage }) { speech.listenForLanguage = it }
                    Rule()
                    Toggle(stringResource(R.string.recent_languages_first), stringResource(R.string.recent_languages_first_detail),
                        remember(revision) { typing.recentLanguagesFirst }) { typing.recentLanguagesFirst = it }
                }
            }
        }
        Page.LanguagesInUse -> LanguagesISpeakPage(languages) { speech.languagesISpeak = it }
        Page.Language -> Card {
            Entry(stringResource(R.string.settings_automatic),
                if (automatic.size > 1) languageList else languageList + " · " + stringResource(R.string.dictation_language_automatic_detail),
                if (language == null) "✓" else "", { speech.language = null; open(page.parent) })
            DictationLanguage.entries.forEach { choice ->
                Rule()
                Entry(choice.label, value = if (language == choice) "✓" else "",
                    action = { speech.language = choice; open(page.parent) })
            }
        }
        Page.Layout -> {
            val select: (LayoutChoice) -> Unit = {
                typing.chooseLayout(it.language, it.variant)
                open(page.parent)
            }
            Card { LayoutRows(LayoutChoice.common, layout, layoutDetail, select) }
            Section(R.string.more_layouts) { LayoutRows(LayoutChoice.more, layout, layoutDetail, select) }
        }
        else -> error("Unexpected language page")
    }
}

@Composable
private fun LayoutRows(choices: List<LayoutChoice>, selected: LayoutChoice, automatic: String, select: (LayoutChoice) -> Unit) {
    choices.forEachIndexed { i, choice ->
        if (i > 0) Rule()
        val note = when {
            choice.language == null -> automatic
            choice.language == Spoken.Arabic -> stringResource(R.string.arabic_layout_detail)
            choice.language == Spoken.Korean -> stringResource(R.string.korean_layout_detail)
            choice.variant == KeyboardLetters.HUNGARIAN_QWERTY -> stringResource(R.string.hungarian_qwerty_detail)
            choice.variant == KeyboardLetters.COMPACT_GERMAN -> stringResource(R.string.compact_german_detail)
            else -> null
        }
        Entry(choice.title(), note, if (choice == selected) "✓" else "", { select(choice) })
    }
}
