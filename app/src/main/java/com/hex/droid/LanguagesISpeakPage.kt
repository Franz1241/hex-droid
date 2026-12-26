package com.hex.droid

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hex.droid.speech.DictationLanguage
import com.hex.droid.speech.LanguagesISpeak
import com.hex.droid.typing.AUTOMATIC_LANGUAGES

/** Languages › Languages I use lists each dictation language, ticked
 * while Automatic may write in it or type it ([now], in the order picked, so the first two are the main ones). One the
 * keyboard has no words of says so. The last one can't be unticked. */
@Composable
internal fun LanguagesISpeakPage(now: List<DictationLanguage>, choose: (List<DictationLanguage>) -> Unit) {
    Label(stringResource(R.string.languages_i_speak_detail), muted = true, size = 14, lines = Int.MAX_VALUE,
        mod = Modifier.padding(horizontal = 16.dp))
    Card {
        DictationLanguage.entries.forEachIndexed { i, language ->
            if (i != 0) Rule()
            Entry(language.label, listOfNotNull(
                R.string.languages_i_speak_main.takeIf { now.indexOf(language) in 0 until LanguagesISpeak.MAIN },
                R.string.languages_i_speak_dictation.takeIf { language.code !in AUTOMATIC_LANGUAGES },
            ).map { stringResource(it) }.joinToString(" · ").ifEmpty { null },
                if (language in now) "✓" else "", { choose(LanguagesISpeak.toggled(now, language)) })
        }
    }
}
