package com.hex.droid.keyboard

import com.hex.droid.speech.Spoken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Labs › Keyboard › SwiftKey layout (#3021): SwiftKey's held letter symbols, its one-row period, and its 123 and
 * {&= pages, which still type every printable ASCII character and never draw a key twice. */
class SwiftKeyLayoutTest {
    private fun page(symbols: Boolean, more: Boolean = false, currency: Char? = null, swiftKey: Boolean = true,
                     language: Spoken = Spoken.English) =
        KeyboardPage(language, symbols, more, shifted = false, locked = false, enter = EnterKey(null, 0),
            currency = currency, swiftKey = swiftKey)

    @Test fun offThePagesUseSamsungSymbols() {
        assertEquals(page(symbols = true, swiftKey = false).lines, KeyboardLetters.numbers())
        assertEquals(page(symbols = true, more = true, swiftKey = false).lines, KeyboardLetters.symbols())
        assertNull(page(symbols = true, more = true, swiftKey = false).fieldMark)
        assertEquals("", page(symbols = true, more = true, swiftKey = false).bottomMarks)
        assertEquals('@', LetterFeedback.letterSymbol('a'))
        assertEquals(listOf("é", "è", "ê", "ë", "ē", "ė", "ę", "3"), LetterFeedback.holds('e', "en", '3'))
    }

    @Test fun theLettersHoldSwiftKeysSymbols() {
        val home = "asdfghjkl".map { LetterFeedback.swiftKeySymbol(it) }.joinToString("")
        val bottom = "zxcvbnm".map { LetterFeedback.swiftKeySymbol(it) }.joinToString("")
        assertEquals("@#&*-+=()", home)
        assertEquals("_\$\"':;/", bottom)
        // The top row's only beside the number row; otherwise those letters keep their digit.
        assertNull(LetterFeedback.swiftKeySymbol('q'))
        assertEquals("%^~|[]<>{}", "qwertyuiop".map { LetterFeedback.swiftKeySymbol(it, topRow = true) }.joinToString(""))
        // A letter's symbol follows its accents. A visible digit replaces the symbol.
        assertEquals(listOf("/"), LetterFeedback.holds('m', "en", null, swiftKey = true))
        assertEquals(listOf("á", "à", "â", "ä", "æ", "ã", "å", "ā", "@"), LetterFeedback.holds('a', "en", null, swiftKey = true))
        assertEquals(LetterFeedback.options('e', "en") + "3", LetterFeedback.holds('e', "en", '3', swiftKey = true, topRow = true))
        assertEquals(LetterFeedback.options('e', "en") + "~", LetterFeedback.holds('e', "en", null, swiftKey = true, topRow = true))
        // A local currency takes $'s place on x, as on the 123 page.
        assertEquals('€', LetterFeedback.swiftKeySymbol('x', currency = '€'))
    }

    @Test fun thePeriodHoldsCommaButFlicksStartOnPeriod() {
        val row = LetterFeedback.swiftKeyPeriodHolds
        assertEquals(listOf(listOf("!", ",", ".", "?")), row)
        assertEquals(",", row[0][LetterFeedback.SWIFTKEY_PERIOD_DEFAULT])
        assertEquals(".", row[0][LetterFeedback.SWIFTKEY_FLICK_START])
    }

    @Test fun thePagesAreSwiftKeys() {
        val numbers = page(symbols = true)
        assertEquals(listOf("1234567890", "@#\$&_-()=%", "\"*':/!?+"), numbers.lines)
        assertEquals(",", numbers.fieldMark)
        assertTrue(BottomKey.Period in numbers.bottom.toMap())
        assertEquals("", numbers.bottomMarks)
        val more = page(symbols = true, more = true)
        assertEquals(listOf("£€¥¢©®™~¿", "\t[]{}<>^¡", "`;÷\\|¦¬"), more.lines)
        assertEquals("×§¶°", more.bottomMarks)
        assertNull(page(symbols = false).fieldMark)
        assertTrue(BottomKey.Period in page(symbols = false).bottom.toMap())
    }

    /** What the two pages and the letters type with SwiftKey layout on. */
    private fun typed(currency: Char?): Set<Char> {
        val out = LinkedHashSet<Char>()
        val letters = page(symbols = false, currency = currency)
        for ((index, line) in letters.lines.withIndex()) for ((position, c) in line.withIndex()) {
            out += c; out += c.uppercaseChar()
            out += LetterFeedback.holds(c, "en", letters.hint(index, position), swiftKey = true, topRow = index == 0,
                currency = currency).flatMap { it.toList() }
        }
        out += '.'
        out += LetterFeedback.swiftKeyPeriodHolds.flatten().flatMap { it.toList() }
        for (more in listOf(false, true)) {
            val shown = page(symbols = true, more = more, currency = currency)
            for (c in shown.lines.joinToString("") + shown.bottomMarks) {
                out += c; out += LetterFeedback.symbolHolds(c, currency).flatMap { it.toList() }
            }
            if (shown.bottomMarks.isEmpty()) out += (shown.fieldMark.orEmpty() + ".").toList()
        }
        return out
    }

    private val currencies = listOf("GBP", "EUR", "JPY", "INR", "USD", "CHF").map { LocalCurrency.symbol(it) }

    @Test fun everyPrintableAsciiCharacterStillTypes() {
        for (currency in currencies) {
            val missing = ('!'..'~').filter { it !in typed(currency) }
            assertTrue("with ${currency ?: '$'} cannot type $missing", missing.isEmpty())
            assertTrue("with ${currency ?: '$'} cannot type $", '$' in typed(currency))
        }
    }

    @Test fun noPageDrawsTheSameKeyTwice() {
        for (currency in currencies) for (more in listOf(false, true)) {
            val shown = page(symbols = true, more = more, currency = currency)
            val drawn = shown.lines.joinToString("") + shown.bottomMarks +
                if (shown.bottomMarks.isEmpty()) shown.fieldMark.orEmpty() + "." else ""
            val twice = drawn.groupBy { it }.filterValues { it.size > 1 }.keys
            assertTrue("${shown.lines.joinToString(" ")} draws $twice twice", twice.isEmpty())
            if (more) assertTrue("{&= draws no \$ with $currency", '$' in drawn || currency == null)
        }
    }
}
