package com.hex.droid.keyboard

import com.hex.droid.R
import com.hex.droid.speech.LetterCase
import com.hex.droid.speech.Spoken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class KeyboardPageTest {
    private fun page(numberRow: Boolean, symbols: Boolean = false, more: Boolean = false, pad: Pad? = null,
                     language: Spoken = Spoken.English) =
        KeyboardPage(language, symbols, more, shifted = false, locked = false, enter = EnterKey(null, 0),
            pad = pad, numberRow = numberRow)

    @Test fun theNumberRowShowsOneToZeroAboveTheLetters() {
        assertEquals("1234567890", page(numberRow = true).digits)
    }

    @Test fun russianIsYcukenWithShiftAndDeleteOneLetterWide() {
        val russian = page(numberRow = false, language = Spoken.Russian)
        assertEquals(listOf("йцукенгшщзх", "фывапролджэ", "ячсмитьбю"), russian.lines)
        assertEquals(1f, KeyboardMetrics.sideWidth(russian, russian.lines))
        // ё and ъ have no keys: they are held on е and ь, capitals too.
        assertEquals(listOf("е", "ё"), LetterFeedback.options('е', "ru"))
        assertEquals(listOf("5", "е", "ё"), LetterFeedback.holds('е', "ru", russian.hint(0, 4)))
        assertEquals(listOf("Е", "Ё"), LetterFeedback.options('Е', "ru"))
        assertEquals(listOf("ь", "ъ"), LetterFeedback.options('ь', "ru"))
        assertEquals(emptyList<String>(), LetterFeedback.options('к', "ru"))
    }

    @Test fun offThereIsNoNumberRow() {
        assertNull(page(numberRow = false).digits)
    }

    @Test fun symbolsRetainTheirDigitsWithEitherPreference() {
        assertEquals(KeyboardLetters.rows("en"), page(numberRow = true).lines)
        for (on in listOf(true, false)) for (more in listOf(true, false))
            assertEquals("1234567890", page(on, symbols = true, more = more).digits)
        assertNull(page(numberRow = true, symbols = true, pad = Pad.Number).digits)
    }

    @Test fun aPadPageKeepsItsOwnKeysWithoutTheNumberRow() {
        // A pad page can be drawn without the symbol pages' flag; the number row is still not its row.
        assertNull(page(numberRow = true, pad = Pad.Number).digits)
    }

    @Test fun theNumberRowHidesTheLetterRowsCornerDigits() {
        val plain = page(numberRow = false)
        assertEquals("1", plain.hint(0, 0)?.toString())
        assertEquals("0", plain.hint(0, 9)?.toString())
        assertNull(plain.hint(1, 0))
        assertNull(page(numberRow = true).hint(0, 0))
        assertNull(page(numberRow = true).hint(0, 9))
    }

    @Test fun englishSpanishAndAutomaticHoldAcutesThenTheirOtherAccents() {
        val english = listOf("áàâäæãåā", "éèêëēėę", "íìîïīį", "óôöòœøōõ", "úüûùū", "ñń")
        val spanish = listOf("áàäâãåąæāª", "éèëêęėē", "íïìîįī", "óòöôõøœōº", "úüùûū", "ñń")
        for (language in listOf(Spoken.English, Spoken.Spanish, Spoken.Automatic)) {
            val layout = page(numberRow = false, language = language)
            val expected = if (language == Spoken.English) english else spanish
            for ((i, c) in "aeioun".withIndex()) {
                val digit = layout.lines.first().indexOf(c).takeIf { it >= 0 }?.let { layout.hint(0, it) }
                val hint = digit?.toString().orEmpty()
                val accents = expected[i]
                assertEquals("$language $c", accents + hint, LetterFeedback.holds(c, layout.letterLayout, digit).joinToString(""))
                assertEquals("$language $c", hint + accents,
                    LetterFeedback.holds(c, layout.letterLayout, digit, accentFirst = false).joinToString(""))
                assertEquals(accents.first().uppercase(), LetterFeedback.holds(c.uppercaseChar(), layout.letterLayout, digit).first())
            }
        }
    }

    @Test fun eachLayoutKeepsItsPrimaryAccents() {
        for ((language, first) in listOf("fr" to "àéîôù", "de" to "àèìôû", "it" to "àèìòù",
            "pt" to "áéíôú", "nb" to "àèìôû", "sv" to "áêïőụ")) {
            assertEquals(language, first, "aeiou".map { LetterFeedback.holds(it, language, null).first() }.joinToString(""))
        }
        // French's straight apostrophe can still be picked explicitly with Smart quotes on.
        assertEquals("'’‘‚‹›", LetterFeedback.options('\'', "fr").joinToString(""))
    }

    @Test fun latinHoldsNeverRepeatTheTappedLetter() {
        val layouts = Spoken.entries.map { it.layoutCode } + listOf(KeyboardLetters.COMPACT_GERMAN, KeyboardLetters.HUNGARIAN_QWERTY)
        for (layout in layouts) for (c in KeyboardLetters.rows(layout).joinToString("")) {
            if (Character.UnicodeScript.of(c.code) != Character.UnicodeScript.LATIN) continue
            for (key in listOf(c, LetterCase.upper(c, layout)))
                assertFalse("$layout $key", key.toString() in LetterFeedback.options(key, layout))
        }
    }

    @Test fun numberOrSymbolFirstMovesOnlyTheHint() {
        val accents = LetterFeedback.options('e', "en")
        assertEquals(listOf("3") + accents,
            LetterFeedback.holds('e', "en", '3', symbolsOnLetters = true, topRow = true, accentFirst = false))
        assertEquals(listOf("|") + accents,
            LetterFeedback.holds('e', "en", null, symbolsOnLetters = true, topRow = true, accentFirst = false))
        assertEquals(listOf("~") + accents,
            LetterFeedback.holds('e', "en", null, swiftKey = true, topRow = true, accentFirst = false))
        assertEquals(listOf("!", "ñ", "ń"), LetterFeedback.holds('n', "en", null, symbolsOnLetters = true, accentFirst = false))
    }

    @Test fun aLetterWithoutAccentsKeepsItsDigitSymbolOrNothing() {
        for (first in listOf(true, false)) {
            assertEquals(listOf("1"), LetterFeedback.holds('q', "en", '1', symbolsOnLetters = true, topRow = true, accentFirst = first))
            assertEquals(listOf("%"), LetterFeedback.holds('q', "en", null, symbolsOnLetters = true, topRow = true, accentFirst = first))
            assertEquals(listOf("/"), LetterFeedback.holds('m', "en", null, swiftKey = true, accentFirst = first))
            assertTrue(LetterFeedback.holds('m', "en", null, accentFirst = first).isEmpty())
        }
    }

    @Test fun heldLettersKeepTheirAccentsWithoutTheirDigit() {
        assertEquals(listOf("é", "è", "ê", "ë", "ē", "ė", "ę"),
            LetterFeedback.holds('e', "en", page(numberRow = true).hint(0, 2)))
        assertEquals(listOf("é", "è", "ê", "ë", "ē", "ė", "ę", "3"),
            LetterFeedback.holds('e', "en", page(numberRow = false).hint(0, 2)))
    }

    @Test fun withBothLabsTheCornerShowsOneHintAndHoldsTheSymbolAfterAccents() {
        // AZERTY's a is on a digit row whose corner hint the number row takes away, so its
        // Symbols on letter keys hint is the one hint left, never a digit and a symbol together.
        val both = page(numberRow = true, language = Spoken.French)
        val digitHint = both.hint(0, 0)
        assertNull(digitHint)
        assertEquals("@", digitHint?.toString() ?: LetterFeedback.letterSymbol('a')?.toString())
        // Its hold offers the same accents followed by the symbol, with no digit.
        assertEquals(LetterFeedback.options('a', "fr") + "@",
            LetterFeedback.holds('a', "fr", digitHint, symbolsOnLetters = true))
        // A row-1 letter shows and holds its Gboard symbol in place of the hidden digit.
        assertEquals("|", both.hint(0, 2)?.toString() ?: LetterFeedback.letterSymbol('e', topRow = true)?.toString())
        assertEquals(LetterFeedback.options('e', "fr") + "|",
            LetterFeedback.holds('e', "fr", both.hint(0, 2), symbolsOnLetters = true, topRow = true))
        // A QWERTY home-row key shows no digit either way, so its symbol hint and hold are unchanged.
        val qwerty = page(numberRow = true)
        assertNull(qwerty.hint(1, 0))
        assertEquals(LetterFeedback.options('a', "en") + "@",
            LetterFeedback.holds('a', "en", qwerty.hint(1, 0), symbolsOnLetters = true))
    }

    @Test fun withBothLabsTheTopRowShowsGboardsSymbols() {
        // With the number row on, the hidden digit lets q to p show and hold Gboard's symbols.
        val both = page(numberRow = true)
        assertEquals(listOf("%", "\\", "|", "=", "[", "]", "<", ">", "{", "}"),
            "qwertyuiop".map { LetterFeedback.letterSymbol(it, topRow = true)?.toString() })
        assertEquals("%", both.hint(0, 0)?.toString() ?: LetterFeedback.letterSymbol('q', topRow = true)?.toString())
        assertEquals("}", both.hint(0, 9)?.toString() ?: LetterFeedback.letterSymbol('p', topRow = true)?.toString())
        assertEquals(listOf("%"), LetterFeedback.holds('q', "en", both.hint(0, 0), symbolsOnLetters = true, topRow = true))
        assertEquals(listOf("}"), LetterFeedback.holds('p', "en", both.hint(0, 9), symbolsOnLetters = true, topRow = true))
        // With the number row off, the digit is still the hint and the first hold, before any symbol.
        val digits = page(numberRow = false)
        assertEquals("1", digits.hint(0, 0)?.toString())
        assertEquals(listOf("1"),
            LetterFeedback.holds('q', "en", digits.hint(0, 0), symbolsOnLetters = true, topRow = true))
        // Off the lab, the top row is what it always was: its digit and accents.
        assertEquals(listOf("1"), LetterFeedback.holds('q', "en", digits.hint(0, 0)))
    }

    @Test fun theTopRowSymbolsStayOnTheTopRow() {
        // Symbols follow the letter on the other rows; the top row's are its own, so a layout that draws
        // one of those letters lower keeps the holds it had. AZERTY's q is on row 2 and w on row 3, and
        // QWERTZ's y on row 3.
        assertNull(LetterFeedback.letterSymbol('q', topRow = false))
        val azerty = page(numberRow = true, language = Spoken.French)
        assertEquals(emptyList<String>(),
            LetterFeedback.holds('q', "fr", azerty.hint(1, 0), symbolsOnLetters = true, topRow = false))
        assertEquals(emptyList<String>(),
            LetterFeedback.holds('w', "fr", azerty.hint(2, 0), symbolsOnLetters = true, topRow = false))
        assertEquals(LetterFeedback.options('y', "de"),
            LetterFeedback.holds('y', "de", null, symbolsOnLetters = true, topRow = false))
        // AZERTY's own top row reads Gboard's symbols where its letters have none of their own, and
        // keeps the home-row symbol a key already had where it draws one of those instead.
        assertEquals("|", LetterFeedback.letterSymbol('e', topRow = true)?.toString())
        assertEquals("@", LetterFeedback.letterSymbol('a', topRow = true)?.toString())
        assertEquals("*", LetterFeedback.letterSymbol('z', topRow = true)?.toString())
    }

    @Test fun turkishDotlessIHoldsTheTopRowSymbolShiftedOrNot() {
        // Türkçe Q draws ı where QWERTY draws i, and shift gives it I: both hold i's >, in Gboard's and
        // SwiftKey's symbols alike. Row 2's dotted i is not on the top row and keeps none.
        for (c in listOf('ı', 'I')) {
            assertEquals(">", LetterFeedback.letterSymbol(c, topRow = true)?.toString())
            assertEquals(">", LetterFeedback.swiftKeySymbol(c, topRow = true)?.toString())
            assertEquals(">", LetterFeedback.holds(c, "tr", null, symbolsOnLetters = true, topRow = true).last())
        }
        assertNull(LetterFeedback.letterSymbol('i', topRow = false))
        assertNull(LetterFeedback.letterSymbol('İ', topRow = false))
    }

    @Test fun theHomeAndBottomRowsShowGboardsSymbols() {
        // Gboard's English QWERTY: the marks its ?123 page draws on the same rows.
        assertEquals(listOf("@", "#", "$", "_", "&", "-", "+", "(", ")"),
            "asdfghjkl".map { LetterFeedback.letterSymbol(it)?.toString() })
        assertEquals(listOf("*", "\"", "'", ":", ";", "!", "?"),
            "zxcvbnm".map { LetterFeedback.letterSymbol(it)?.toString() })
        // ! and ? are holdable from n and m, as Gboard has them; $ stays d's own symbol.
        assertEquals(LetterFeedback.options('n', "en") + "!",
            LetterFeedback.holds('n', "en", null, symbolsOnLetters = true))
        assertEquals(listOf("?"), LetterFeedback.holds('m', "en", null, symbolsOnLetters = true))
        assertEquals(listOf("$"), LetterFeedback.holds('d', "en", null, symbolsOnLetters = true))
    }

    @Test fun spanishEnyeHoldsGboardsSlash() {
        // Gboard's Español home row ends in ñ, which holds the / its ?123 page draws there.
        assertEquals("/", LetterFeedback.letterSymbol('ñ')?.toString())
        assertEquals("/", LetterFeedback.letterSymbol('Ñ')?.toString())
        assertEquals(listOf("n", "/"),
            LetterFeedback.holds('ñ', "es", null, symbolsOnLetters = true))
        assertEquals(LetterFeedback.options('ñ', "es"), LetterFeedback.holds('ñ', "es", null))
    }

    /** Every symbol the letters page shows in a key's corner with both labs on, exactly as KeyPlaneView
     * resolves it: its digit, else its letter symbol. */
    private fun letterHints(shown: KeyboardPage): List<Char> = shown.lines.flatMapIndexed { row, line ->
        line.withIndex().mapNotNull { (position, c) ->
            shown.hint(row, position) ?: LetterFeedback.letterSymbol(c, topRow = row == 0, currency = shown.currency)
        }
    }

    @Test fun noSymbolIsDrawnOnTwoLetterKeys() {
        // With both labs on, every letter key's corner is a symbol and no mark lands on two keys, on every
        // layout and for every currency d can hold: r's = is no longer j's too.
        val currencies = listOf<Char?>(null) + listOf("GBP", "EUR", "JPY", "CNY", "INR", "PHP", "KRW", "RUB", "UAH", "TRY")
            .map { LocalCurrency.symbol(it) }
        for (language in Spoken.entries) for (currency in currencies) {
            val shown = letterHints(page(numberRow = true, language = language).copy(currency = currency))
            assertEquals("${language.code} with ${currency ?: '$'}", emptyList<Char>(),
                shown.groupBy { it }.filterValues { it.size > 1 }.keys.toList())
        }
    }

    @Test fun theLocalCurrencyTakesDsSymbol() {
        // Off, or in a region with no symbol Hex knows, d holds Gboard's $.
        assertEquals("$", LetterFeedback.letterSymbol('d')?.toString())
        // On, d holds the phone's own, as the ?123 page shows it.
        assertEquals("£", LetterFeedback.letterSymbol('d', currency = '£')?.toString())
        assertEquals("€", LetterFeedback.letterSymbol('D', currency = '€')?.toString())
        assertEquals(listOf("¥"), LetterFeedback.holds('d', "en", null, symbolsOnLetters = true, currency = '¥'))
        // As the letters page resolves it: with both labs on, d's corner shows the page's currency, and $
        // when the lab is off or the region has none.
        val letters = page(numberRow = true).copy(currency = '£')
        val d = letters.lines[1].indexOf('d')
        assertEquals("£", letters.hint(1, d)?.toString()
            ?: LetterFeedback.letterSymbol('d', topRow = false, currency = letters.currency)?.toString())
        assertEquals("$", LetterFeedback.letterSymbol('d', currency = page(numberRow = true).currency)?.toString())
        // Only d: the rest of the rows keep Gboard's marks.
        assertEquals("@", LetterFeedback.letterSymbol('a', currency = '¥')?.toString())
        assertEquals("?", LetterFeedback.letterSymbol('m', currency = '¥')?.toString())
    }

    // Inter's shapes per px of size (v4.1: ascender 0.969, descender 0.242, capitals 0.727 em; W the widest letter).
    private val letterW = TextShape(advance = 0.94f, ascent = 0.969f, descent = 0.242f, cap = 0.727f)
    private val wideHint = TextShape(advance = 0.98f, ascent = 0.969f, descent = 0.242f, cap = 0.727f) // @ at weight 500

    /** Whether the centred letter's capitals and the corner hint's box share a pixel, in a keycap [w] by [h]. */
    private fun touches(w: Float, h: Float, s: KeyLabelSizes, label: TextShape, hint: TextShape): Boolean {
        val letterRight = (w + label.advance * s.label) / 2
        val letterTop = h / 2 + ((label.ascent - label.descent) / 2 - label.cap) * s.label
        val hintLeft = w - s.hintEnd - hint.advance * s.hint
        val hintBottom = s.hintTop + hint.ascent * s.hint
        return letterRight > hintLeft && letterTop < hintBottom
    }

    @Test fun portraitRowsAndLabelsScaleContinuouslyWithWidth() {
        for (width in listOf(320f, 359f, 360f, 384f, 399f, 400f, 411.4f, 480f)) {
            val rows = KeyRows.of(width, false)
            assertEquals(width * 150 / 1080, rows.pitch, 0.001f)
            assertEquals(width * 116 / 1080, rows.key, 0.001f)
            val d = KeyRows.DENSITY
            val face = width * 89 / 1080 * d
            val label = KeyLabels.sizes(face, rows.key * d, d, rows.key, KeyLabels.LETTER, letterW, wideHint)
            assertEquals(width * 42 / 1080 * d, label.label * letterW.cap, .05f)
            assertEquals(KeyLabels.HINT * d * width / 384, label.hint, .01f)
            val taller = KeyLabels.sizes(face, rows.key * 1.25f * d, d, rows.key, KeyLabels.LETTER, letterW, null)
            assertEquals(label.label, taller.label, .01f)
        }
    }

    @Test fun aLetterNeverTouchesItsHintOrLeavesItsKeycap() {
        val d = 2.625f
        // Narrow and wide phones, short and tall rows, turned keys.
        for (w in listOf(24f, 27.1f, 30.3f, 35.43f, 44f, 60f)) for (h in listOf(28f, 37.7f, 39f, 40.3f, 47f, 56f)) {
            val s = KeyLabels.sizes(w * d, h * d, d, minOf(h, KeyLabels.REF_HEIGHT), KeyLabels.LETTER, letterW, wideHint)
            assertFalse("${w}x$h", touches(w * d, h * d, s, letterW, wideHint))
            assertTrue("${w}x$h", letterW.advance * s.label <= w * d)
        }
    }

    @Test fun aLongLabelFitsItsKeyInsteadOfAnEllipsis() {
        val d = 2.625f
        // A long action label on a 1.5-cell modifier of a 360 dp phone.
        val label = TextShape(advance = 4.4f, ascent = 0.969f, descent = 0.242f, cap = 0.727f)
        val base = KeyRows.of(360f, false).key
        val s = KeyLabels.sizes(47f * d, base * d, d, base, 17f, label, null)
        val margin = KeyLabels.SIDE * d * base / KeyLabels.REF_HEIGHT
        assertTrue(label.advance * s.label <= 47f * d - 2 * margin + .001f)
        assertTrue(s.label > 0f)
    }

    @Test fun digitsAndLettersUseEqualStepsAndSwitchingPagesKeepsHeight() {
        val normal = KeyBand(150, 116)
        for (on in listOf(true, false)) {
            val letters = page(on)
            val rows = if (on) 4 else 3
            assertEquals(List(rows) { normal }, letters.bands(normal))
            for (swift in listOf(true, false)) for (more in listOf(true, false)) {
                val symbols = letters.copy(symbols = true, more = more, swiftKey = swift)
                val bands = symbols.bands(normal)
                assertEquals(rows * normal.pitch, bands.sumOf { it.pitch })
                if (on && !swift) assertEquals(letters.bands(normal), bands)
                assertTrue(bands.all { it.top > 0 && it.under > 0 && it.key > 0 })
            }
            assertEquals(rows * normal.pitch, letters.copy(pad = Pad.Symbols).bands(normal).sumOf { it.pitch })
        }
    }

    @Test fun symbolPagesReturnToTheActiveScript() {
        for ((language, label) in listOf(Spoken.Russian to R.string.keyboard_letters_label_russian,
                Spoken.Korean to R.string.keyboard_letters_label_korean, Spoken.Arabic to R.string.keyboard_letters_label_arabic,
                Spoken.Automatic to R.string.keyboard_letters_label)) {
            for (more in listOf(false, true)) assertEquals(label, page(true, symbols = true, more = more, language = language).lettersLabel)
        }
    }

    @Test fun bottomControlsAndLanguageFollowThePageAndField() {
        val regular = listOf(BottomKey.Mode, BottomKey.Emoji, BottomKey.Space, BottomKey.Period, BottomKey.Enter)
        for (kind in FieldKind.entries) for (language in Spoken.entries) {
            val letters = page(true, language = language).copy(kind = kind)
            val keys = if (kind == FieldKind.Text) regular else regular.toMutableList().apply { add(2, BottomKey.Mark) }
            assertEquals(keys, letters.bottom.map { it.first })
            assertEquals(kind.mark, letters.fieldMark)
            // A web address field also gives half a cell to its wider ".com" key.
            assertEquals(when (kind) { FieldKind.Text -> 5f; FieldKind.Email -> 4f; FieldKind.Url -> 3.5f }, letters.bottom.toMap()[BottomKey.Space])
            for (more in listOf(true, false)) {
                val symbols = letters.copy(symbols = true, more = more)
                assertEquals(regular, symbols.bottom.map { it.first })
                assertEquals(listOf(1.5f, 1f, 5f, 1f, 1.5f), symbols.bottom.map { it.second })
                assertNull(symbols.fieldMark)
            }
        }
        assertEquals(listOf("ES", "EN"), page(true, language = Spoken.Automatic)
            .copy(automatic = "auto:es,en,pt,fr").mainLanguages)
    }

    @Test fun narrowWindowsAndLandscapeLeaveRoomForSystemBars() {
        for (height in listOf(320f, 360f, 384f)) for (step in KeyboardHeight.entries) {
            val rows = KeyRows.fit(step.of(KeyRows.of(800f, true)), height)
            assertTrue(rows.key > 0 && rows.gap > 0)
            assertTrue(5 * rows.pitch + KeyboardMetrics.STRIP_LANDSCAPE + KeyboardMetrics.BOTTOM_LANDSCAPE + KeyboardMetrics.EMOJI_CELL + 48 <= height)
        }
    }
}
