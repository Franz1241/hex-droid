package com.hex.droid.keyboard

import java.io.File
import com.hex.droid.speech.DictationLanguage
import com.hex.droid.speech.Spoken
import com.hex.droid.speech.typingLayout
import com.hex.droid.typing.KeyGrid
import com.hex.droid.typing.KeyPoint
import com.hex.droid.typing.PersonalWords
import com.hex.droid.typing.SpatialDecoder
import com.hex.droid.typing.Suggestion
import com.hex.droid.typing.TypingModel
import com.hex.droid.typing.TypingWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Arabic layout: Apple's Arabic keys (as iPhone Hex draws them, #2433), Eastern Arabic digits,
 * ، ؛ ؟, the hamza seats and forms on held letters, and no English word of any kind. */
class ArabicLayoutTest {
    private fun page(symbols: Boolean = false, more: Boolean = false, kind: FieldKind = FieldKind.Text,
                     numberRow: Boolean = false) =
        KeyboardPage(Spoken.Arabic, symbols, more, shifted = false, locked = false, enter = EnterKey(null, 0),
            kind = kind, numberRow = numberRow)

    @Test fun arabicIsAlwaysAvailable() {
        assertTrue(Spoken.Arabic in Spoken.available())
        assertEquals(Spoken.Arabic, Spoken.matching("ar"))
        // No typing model: the keys are only the keys, as Русский's are, so no English word reaches the strip.
        assertFalse(Spoken.Arabic.hasModel)
        assertNull(typingLayout(Spoken.Arabic, DictationLanguage.English))
    }

    @Test fun appleArabicRowsWithShiftAndDeleteAsRussiansAre() {
        val arabic = page()
        assertEquals(listOf("ضصثقفغعهخحج", "شسيبلاتنمكة", "ءظطذدزروى"), arabic.lines)
        // Eleven keys on rows 1 and 2 and nine on row 3, so shift and delete are one letter wide.
        assertEquals(1f, KeyboardMetrics.sideWidth(arabic, arabic.lines))
    }

    @Test fun heldLettersCarryTheirHamzaSeatsAndForms() {
        assertEquals(listOf("ا", "أ", "إ", "آ"), LetterFeedback.options('ا', "ar"))
        assertEquals(listOf("ي", "ئ"), LetterFeedback.options('ي', "ar"))
        assertEquals(listOf("ى", "ئ"), LetterFeedback.options('ى', "ar"))
        assertEquals(listOf("و", "ؤ"), LetterFeedback.options('و', "ar"))
        assertEquals(listOf("ه", "ة"), LetterFeedback.options('ه', "ar"))
        assertEquals(listOf("ء", "أ", "إ", "ؤ", "ئ"), LetterFeedback.options('ء', "ar"))
        assertEquals(listOf("ل", "لا"), LetterFeedback.options('ل', "ar"))
        // A letter with none of its own holds nothing, and no row-1 letter holds a digit: Arabic's hints are its
        // own held letters, as Apple's Arabic keyboard shows them.
        assertEquals(emptyList<String>(), LetterFeedback.options('ب', "ar"))
        assertEquals(emptyList<String>(), LetterFeedback.holds('د', "ar", page().hint(0, 3)))
        assertEquals(listOf("ل", "لا"), LetterFeedback.holds('ل', "ar", page().hint(0, 0)))
        assertNull(page().hint(0, 0))
    }

    @Test fun easternArabicDigitsAndArabicPunctuation() {
        val letters = page()
        assertEquals(KeyboardLetters.ARABIC_DIGITS, letters.digitSet)
        assertEquals("١٢٣٤٥٦٧٨٩٠", page(numberRow = true).digits)
        val numbers = page(symbols = true)
        assertEquals(KeyboardLetters.ARABIC_DIGITS, numbers.digits)
        assertEquals("-'\":؛،؟", numbers.lines[2])
        assertEquals("،", LetterFeedback.arabicPeriodHolds[0][LetterFeedback.PERIOD_DEFAULT])
        assertEquals("@", page(kind = FieldKind.Email).fieldMark)
        assertEquals("/", page(kind = FieldKind.Url).fieldMark)
        assertEquals(listOf("⁷", "7", "⅞"), LetterFeedback.symbolHolds('٧'))
        assertEquals(listOf("⁰", "0", "∅", "ⁿ"), LetterFeedback.symbolHolds('٠'))
    }

    @Test fun theArabicKeysTypeTheirOwnLettersAndNothingCorrectsThem() {
        val model = TypingModel.file(File("src/main/assets/typing/en.hextm"), "en")
        // The layout has no model of its own, so Hex's engine reads the keys literally (configureTyping's
        // literalLayout): nothing is suggested, corrected or completed, exactly as on Русский.
        val decoder = SpatialDecoder(model).also { it.personal = PersonalWords(model, emptyList(), emptyMap()) }
        val word = TypingWord(decoder, spatial = false).also { it.standIn = true }
        val rows = page().lines
        val grid = KeyGrid(buildMap {
            for ((row, line) in rows.withIndex())
                for ((i, c) in line.withIndex()) put(c, KeyPoint(40.0 * (i + 0.5), 56.0 * (row + 0.5)))
        }, 40.0, 56.0)
        word.reset("")
        for (c in "مرحبا") {
            val p = grid.centres.getValue(c)
            word.letter(c.toString(), p.x, p.y, grid)
        }
        assertEquals(listOf(Suggestion("مرحبا", Suggestion.Kind.Typed)), word.strip())
        assertNull(word.replacement())
        assertNull(word.finish(' '))
        assertTrue(word.predictions("مرحبا ").isEmpty())
    }
}
