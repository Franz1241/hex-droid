package com.hex.droid.keyboard

import com.hex.droid.speech.DictationLanguage
import com.hex.droid.speech.DictationLanguage.English
import com.hex.droid.speech.DictationLanguage.French
import com.hex.droid.speech.DictationLanguage.German
import com.hex.droid.speech.DictationLanguage.Italian
import com.hex.droid.speech.DictationLanguage.Portuguese
import com.hex.droid.speech.DictationLanguage.Spanish
import com.hex.droid.speech.LanguagesISpeak
import com.hex.droid.speech.Spoken
import com.hex.droid.typing.AUTOMATIC
import com.hex.droid.typing.automatic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Automatic, what Keyboard › Keyboard layout is until another is chosen: Spanish's keys, a typing model of the languages in
 * Languages I use, and their accents held. */
class AutomaticLayoutTest {
    private fun page(language: Spoken, code: String = AUTOMATIC) =
        KeyboardPage(language, symbols = false, more = false, shifted = false, locked = false, enter = EnterKey(null, 0), automatic = code)
    private fun holds(c: Char, vararg languages: String) =
        LetterFeedback.options(c, page(Spoken.Automatic, automatic(languages.toList())).letterLayout).joinToString("")

    @Test fun itIsWhatNoPinnedLayoutMeans() {
        // The list offers it as its first row, which pins nothing.
        assertFalse(Spoken.Automatic in Spoken.available())
        // A phone that had chosen English + Español has it now, with both its languages first.
        assertEquals(Spoken.Automatic, Spoken.matching("enes"))
        assertEquals(listOf(English, Spanish, German), LanguagesISpeak.derived(English, listOf("de"), null, Spoken.Automatic))
        assertTrue(DictationLanguage.entries.none { it.layout == Spoken.Automatic })
        // Any layout chosen earlier is still chosen.
        for (layout in Spoken.entries - Spoken.Automatic) assertEquals(layout, Spoken.matching(layout.layoutCode))
    }

    private fun typed(system: List<String>, chosen: List<DictationLanguage> = emptyList(), language: DictationLanguage? = null): List<DictationLanguage> {
        val standing = LanguagesISpeak.standing(chosen, DictationLanguage.automatic(null, system))
        return LanguagesISpeak.typed(LanguagesISpeak.of(chosen, standing, system, null, null), language ?: standing, chosen.isNotEmpty())
    }

    @Test fun aNewKeyboardTypesTheOwnersLanguages() {
        assertEquals(listOf(English, Spanish), typed(listOf("en")))
        assertEquals(listOf(Spanish, English), typed(listOf("es")))
        assertEquals(listOf(Spanish, English, Portuguese), typed(listOf("es", "en", "pt")))
        // Chosen by hand, in that order, whatever the phone says; one Automatic has no words of is only dictated.
        assertEquals(listOf(English, Spanish, Portuguese, French), typed(listOf("es"), listOf(English, Spanish, Portuguese, French)))
        assertEquals(listOf(English, Spanish), typed(listOf("en"), listOf(English, German, Spanish)))
        // Dictating in one of its languages changes no keys, and one more is typed too.
        assertEquals(listOf(English, Spanish, French), typed(listOf("en", "es"), listOf(English, Spanish, French), French))
        assertEquals(listOf(English, Spanish, Italian), typed(listOf("en", "es"), language = Italian))
    }

    @Test fun aLanguageItCannotTypeKeepsItsOwnLayout() {
        assertEquals(emptyList<DictationLanguage>(), typed(listOf("de", "en")))
        assertEquals(emptyList<DictationLanguage>(), typed(listOf("en", "es"), language = German))
        assertEquals(emptyList<DictationLanguage>(), typed(listOf("en"), listOf(English)))
        // A French phone keeps AZERTY until its owner picks languages.
        assertEquals(emptyList<DictationLanguage>(), typed(listOf("fr", "en")))
        assertEquals(listOf(French, English), typed(listOf("fr"), listOf(French, English)))
    }

    @Test fun itsKeysAreSpanishsAndSoAreItsHoldsForEnglishAndSpanish() {
        val both = page(Spoken.Automatic, "auto:en,es"); val spanish = page(Spoken.Spanish)
        assertEquals(listOf("qwertyuiop", "asdfghjklñ", "zxcvbnm"), both.lines)
        for (c in 'a'..'z') for (key in listOf(c, c.uppercaseChar()))
            assertEquals("$key", LetterFeedback.options(key, spanish.letterLayout), LetterFeedback.options(key, both.letterLayout))
        assertTrue("¿" in LetterFeedback.symbolHolds('?'))
        assertTrue("¡" in LetterFeedback.symbolHolds('!'))
    }

    @Test fun theOtherLanguagesAccentsComeNextTheCommonestFirst() {
        assertEquals("áãàâæäåąāª", holds('a', "en", "es", "pt", "fr"))
        assertEquals("éèêëęėē", holds('e', "en", "es", "pt", "fr"))
        assertEquals("óõôœòöøōº", holds('o', "en", "es", "pt", "fr"))
        assertEquals("úùûüū", holds('u', "en", "es", "pt", "fr"))
        assertEquals("ÓÒÖÔÕØŒŌº", holds('O', "en", "es", "it"))
        assertEquals("íì", holds('i', "en", "es", "it").take(2))
        // Every accent each writes is on its key, however the languages are chosen, and the acute is always lifted first.
        val needed = mapOf("pt" to "áâãàçéêíóôõú", "fr" to "àâæçéèêëîïôœùûüÿ", "it" to "àèéìíîòóùú", "es" to "áéíóúüñ")
        val keys = KeyboardLetters.rows(AUTOMATIC).joinToString("")
        val all = arrayOf("en", "es", "pt", "fr", "it")
        val held = keys.map { holds(it, *all) }.joinToString("") + keys
        for ((language, letters) in needed) for (c in letters) assertTrue("$language $c", c in held)
        assertEquals("áéíóú", "aeiou".map { holds(it, *all).first() }.joinToString(""))
    }

    @Test fun automaticDictationStartsFromThePhone() {
        // The phone's order says which comes first; a phone in neither hears English first.
        assertEquals(English, DictationLanguage.automatic(Spoken.Automatic, listOf("en", "es")))
        assertEquals(Spanish, DictationLanguage.automatic(Spoken.Automatic, listOf("de", "es")))
        assertEquals(English, DictationLanguage.automatic(Spoken.Automatic, listOf("de")))
        for (layout in listOf(null, Spoken.Spanish))
            assertEquals(listOf(Spanish, German), LanguagesISpeak.derived(Spanish, listOf("es", "de"), null, layout))
        assertEquals(Spanish, DictationLanguage.automatic(Spoken.Spanish, listOf("en")))
    }
}
