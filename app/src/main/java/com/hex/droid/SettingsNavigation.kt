package com.hex.droid

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Home and Back use the same hierarchy. A picker returns to the section that opened it. */
internal enum class Page(val title: Int, val summary: Int? = null) {
    Home(R.string.app_name),
    Languages(R.string.settings_languages, R.string.languages_summary),
    Typing(R.string.settings_typing, R.string.typing_summary),
    Keys(R.string.settings_keys, R.string.keys_summary),
    Sound(R.string.settings_sound, R.string.sound_summary),
    Clipboard(R.string.keyboard_menu_clipboard, R.string.clipboard_summary),
    Dictation(R.string.settings_dictation, R.string.dictation_summary),
    Privacy(R.string.privacy_about, R.string.privacy_summary),
    Language(R.string.settings_dictation_language), LanguagesInUse(R.string.languages_i_speak),
    Layout(R.string.settings_keyboard_layout), Height(R.string.settings_keyboard_height),
    LetterHolds(R.string.hold_letter), Styles(R.string.settings_style),
    Policy(R.string.settings_privacy_policy), Licences(R.string.settings_licences), Licence(R.string.settings_licences),
    Diagnostics(R.string.diagnostics), Fixes(R.string.learned_pairs), Learned(R.string.learned_title), Models(R.string.model_title),
    Replacements(R.string.words_replacements), WordsFile(R.string.words_file), KeyColors(R.string.key_color),
    HoldDelays(R.string.hold_delay), Holds(R.string.hold_space), Sounds(R.string.dictation_sound),
    HardwareShortcuts(R.string.hardware_shortcut), Transcription(R.string.transcription), ClipLifetimes(R.string.clip_lifetime);

    val parent get() = when (this) {
        Language, LanguagesInUse, Layout -> Languages
        Height, LetterHolds, KeyColors, HoldDelays, Holds -> Keys
        Sounds -> Sound
        Learned -> Typing
        ClipLifetimes -> Clipboard
        Styles, Replacements, WordsFile, Transcription, HardwareShortcuts, Fixes, Models -> Dictation
        Policy, Licences, Diagnostics -> Privacy
        Licence -> Licences
        else -> Home
    }

    companion object {
        val destinations = entries.filter { it.summary != null }
    }
}

/** Both shortcuts originate outside an Activity. The system's IME settings link targets MainActivity directly. */
internal enum class SettingsShortcut(val extra: String, val page: Page) {
    Keyboard(MainActivity.PAGE_KEYBOARD, Page.Typing),
    Diagnostics(MainActivity.PAGE_DIAGNOSTICS, Page.Diagnostics);

    val flags get() = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
    fun intent(context: Context) = Intent(context, MainActivity::class.java)
        .putExtra(MainActivity.EXTRA_PAGE, extra).addFlags(flags)

    companion object {
        fun resolve(extra: String?, flags: Int, diagnostics: Boolean): SettingsShortcut? =
            if (flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) null
            else entries.firstOrNull { it.extra == extra && (it != Diagnostics || diagnostics) }
    }
}

/** Only ancestors retain an offset. Reopening a dismissed page starts it at the top. */
internal data class SettingsPosition(val page: Page, val offset: Int = 0, private val previous: SettingsPosition? = null,
                                     val shortcut: Boolean = false) :
    java.io.Serializable {
    fun open(next: Page, scroll: Int): SettingsPosition = when (next) {
        page -> this
        page.parent -> previous ?: SettingsPosition(next) // entered from the keyboard or Diagnostics shortcut
        else -> SettingsPosition(next, previous = copy(offset = scroll))
    }
}

@Composable
internal fun Section(title: Int, content: @Composable ColumnScope.() -> Unit) = Section(stringResource(title), content)

@Composable
internal fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Label(title, size = 14, weight = FontWeight.Medium, muted = true, lines = Int.MAX_VALUE,
            mod = Modifier.padding(horizontal = 16.dp).semantics { heading() })
        Card(content = content)
    }
}

@Composable
internal fun Expandable(summary: Int, title: Int = R.string.settings_advanced, content: @Composable () -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Card {
        val state = stringResource(if (expanded) R.string.expanded_state else R.string.collapsed_state)
        Entry(stringResource(title), stringResource(summary), if (expanded) "−" else "+", { expanded = !expanded },
            mod = Modifier.semantics { stateDescription = state })
    }
    if (expanded) content()
}
