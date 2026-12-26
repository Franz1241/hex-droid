package com.hex.droid.keyboard

import com.hex.droid.speech.Spoken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Visible keys and long presses on the two Samsung-style symbol pages. */
class SymbolPagesTest {
    private fun page(language: Spoken = Spoken.English, more: Boolean = false, currency: Char? = null,
                     kind: FieldKind = FieldKind.Text) =
        KeyboardPage(language, symbols = true, more, shifted = false, locked = false, enter = EnterKey(null, 0),
            kind = kind, currency = currency)

    private fun lettersPage(language: Spoken) =
        KeyboardPage(language, symbols = false, more = false, shifted = false, locked = false, enter = EnterKey(null, 0))

    /** Every currency Labs › Keyboard › Local currency can put in $'s place, read as it reads them. */
    private val currencies = listOf("GBP", "EUR", "JPY", "CNY", "INR", "PHP", "KRW", "RUB", "UAH", "TRY", "USD", "CHF")
        .map { LocalCurrency.symbol(it) }

    /** What the letters page types beside its letters: the digits and accents their holds offer, the
     * field's own mark, a period, and the punctuation a held period offers. */
    private fun letters(language: Spoken): Set<Char> {
        val page = lettersPage(language)
        val out = LinkedHashSet<Char>()
        for ((index, line) in page.lines.withIndex()) for ((position, c) in line.withIndex()) {
            out += c
            out += c.uppercaseChar() // shift types the same key's capital
            out += LetterFeedback.holds(c, language.layoutCode, page.hint(index, position)).flatMap { it.toList() }
        }
        out += '.'
        out += LetterFeedback.periodHolds.flatten().flatMap { it.toList() }
        return out
    }

    private fun symbols(page: KeyboardPage): Set<Char> = buildSet {
        for (c in page.digits.orEmpty() + page.lines.joinToString("") + ".") {
            add(c)
            addAll(LetterFeedback.symbolHolds(c, page.currency).flatMap { it.toList() })
        }
    }

    @Test fun thePagesMatchTheGalaxyLayout() {
        assertEquals(listOf("+×÷=/_<>[]", "!@#$%^&*()", "-'\":;,?"), page().lines)
        assertEquals(listOf("`~\\|{}€£¥₩", "°•○●□■♤♡◇♧", "☆▪¤《》¡¿"), page(more = true).lines)
        assertEquals("¿", LetterFeedback.symbolHolds('?').first())
        assertEquals("¡", LetterFeedback.symbolHolds('!').first())
    }

    @Test fun everyOldSymbolAndHeldAlternateRemainsReachable() {
        // Frozen independently of today's maps, including both pages' old bottom keys.
        val old = ("1234567890@#\$_&-+()/*\"':;!?,.~`|•√π÷×§Δ£¢€¥^°={}\\%©®™✓[]<>" +
            "½⅓¼⅕⅙⅐⅛⅑⅒⅔⅖⅗¾⅜⅘⅝⅚⅞∅ⁿ№₹₱₺—–·±†★‡”„“«»’‚‘‹›¡¿‽…‰℅↑←↓→≠∞≈≤⟨≥⟩♪♣♠♥♦").toSet()
        for (currency in currencies) for (language in Spoken.entries) {
            val now = symbols(page(language, currency = currency)) + symbols(page(language, true, currency))
            assertTrue("$language $currency lost ${old - now}", now.containsAll(old))
        }
    }

    @Test fun numberHoldsSelectTheSuperscriptBeforeFractions() {
        for ((i, digit) in "1234567890".withIndex()) {
            val held = LetterFeedback.symbolHolds(digit)
            assertEquals("¹²³⁴⁵⁶⁷⁸⁹⁰"[i].toString(), held.first())
            assertEquals(held.distinct(), held)
        }
        assertTrue(LetterFeedback.symbolHolds('1').containsAll(listOf("½", "¼")))
        assertTrue("⅔" in LetterFeedback.symbolHolds('2'))
        assertTrue("¾" in LetterFeedback.symbolHolds('3'))
        assertEquals(listOf("⁰", "∅", "ⁿ"), LetterFeedback.symbolHolds('0'))
    }

    @Test fun everyPrintableAsciiCharacterTypesOnEveryLayout() {
        for (language in Spoken.entries) for (currency in currencies) {
            // ЙЦУКЕН, العربية and 두벌식 draw no Latin letters, as Gboard's and iPhone's Russian, Arabic and Korean
            // don't: they are a layout switch away. Every other character is reachable, العربية's ١ to ٠ holding
            // their Latin digits.
            val latin = language != Spoken.Russian && language != Spoken.Arabic && language != Spoken.Korean
            val ascii = ('!'..'~').filter { !it.isLetter() || latin }
            val typed = LinkedHashSet<Char>()
            typed += letters(language)
            typed += symbols(page(language, more = false, currency = currency))
            typed += symbols(page(language, more = true, currency = currency))
            val missing = ascii.filter { it !in typed }
            assertTrue("${language.code} with ${currency ?: '$'} cannot type $missing", missing.isEmpty())
        }
    }

    @Test fun aLocalCurrencyKeepsEveryMoneyKeyOnTheTwoPages() {
        for (currency in currencies) {
            val first = page(currency = currency)
            val second = page(currency = currency, more = true)
            assertEquals(currency ?: '$', first.lines[1][3])
            assertTrue('$' in first.lines[1] + second.lines[0])
            assertEquals(4, second.lines[0].takeLast(4).toSet().size)
            assertTrue((symbols(first) + symbols(second)).containsAll("€£¥₩¢$".toList()))
        }
    }

    @Test fun noPageDrawsTheSameKeyTwice() {
        for (language in Spoken.entries) for (currency in currencies) for (kind in FieldKind.entries) {
            val pages = listOf(lettersPage(language).copy(kind = kind),
                page(language, more = false, currency = currency, kind = kind),
                page(language, more = true, currency = currency, kind = kind))
            for (shown in pages) {
                val drawn = shown.digits.orEmpty() + shown.lines.joinToString("") + shown.fieldMark.orEmpty() + "."
                val twice = drawn.groupBy { it }.filterValues { it.size > 1 }.keys
                assertTrue("${language.code} $kind ${shown.lines.joinToString(" ")} draws $twice twice", twice.isEmpty())
            }
        }
    }

    @Test fun theThirdRowFitsSevenKeysBetweenTheSwitchAndDelete() {
        for (more in listOf(false, true)) {
            val page = page(more = more)
            assertEquals(10, page.lines[0].length)
            assertEquals(10, page.lines[1].length)
            assertEquals(7, page.lines[2].length)
            val columns = KeyboardMetrics.columns(page.lines).toFloat()
            val side = KeyboardMetrics.sideWidth(page, page.lines)
            val width = (columns - 2 * side) / page.lines[2].length
            // The switch and delete take a cell and a half each and the seven keys share the rest, at
            // Gboard's width for the marks above them.
            assertEquals(1.5f, side, 0f)
            assertEquals(columns, side + 7 * width + side, 0.0001f)
            assertEquals(columns / page.lines[1].length, width, 0.0001f)
        }
    }
}
