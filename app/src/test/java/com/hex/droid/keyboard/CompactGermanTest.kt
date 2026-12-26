package com.hex.droid.keyboard

import com.hex.droid.speech.Spoken
import org.junit.Assert.assertEquals
import org.junit.Test

/** Labs › Keyboard › Compact German layout (#3039): German QWERTZ without the ü, ö and ä keys, which u, o and a hold
 * first instead; off, and on every other layout, the keys are as before. */
class CompactGermanTest {
    private fun page(language: Spoken, compact: Boolean) =
        KeyboardPage(language, symbols = false, more = false, shifted = false, locked = false, enter = EnterKey(null, 0),
            compactGerman = compact)

    @Test fun offGermanKeepsItsUmlautKeys() {
        val off = page(Spoken.German, compact = false)
        assertEquals("de", off.letterLayout)
        assertEquals(listOf("qwertzuiopü", "asdfghjklöä", "yxcvbnm"), off.lines)
        assertEquals(listOf("à", "á", "â", "æ", "ã", "å", "ā"), LetterFeedback.holds('a', off.letterLayout, null))
    }

    @Test fun onGermanDropsTheUmlautKeysAndHoldsThemFirst() {
        val on = page(Spoken.German, compact = true)
        assertEquals(listOf("qwertzuiop", "asdfghjkl", "yxcvbnm"), on.lines)
        assertEquals("ä", LetterFeedback.holds('a', on.letterLayout, null).first())
        // Row 1 keeps its digit after the umlaut and the other accents.
        assertEquals("öôòóœøōõ9", LetterFeedback.holds('o', on.letterLayout, '9').joinToString(""))
        assertEquals("üûùúū7", LetterFeedback.holds('u', on.letterLayout, '7').joinToString(""))
        // Shift offers the capitals, and s still holds ß (ẞ with shift).
        assertEquals("Ä", LetterFeedback.holds('A', on.letterLayout, null).first())
        assertEquals("Ü", LetterFeedback.options('U', on.letterLayout).first())
        assertEquals("ß", LetterFeedback.options('s', on.letterLayout).first())
        assertEquals("ẞ", LetterFeedback.options('S', on.letterLayout).first())
    }

    @Test fun otherLayoutsIgnoreIt() {
        for (language in Spoken.entries.filter { it.layoutCode != "de" }) {
            assertEquals(page(language, compact = false).lines, page(language, compact = true).lines)
            assertEquals(language.layoutCode, page(language, compact = true).letterLayout)
        }
    }
}
