package com.hex.droid.typing

import java.io.File
import com.hex.droid.keyboard.KeyboardLetters
import com.hex.droid.keyboard.suggestionWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TapEditsTest {
    private val model = TypingModel.file(File("src/main/assets/typing/auto.hextm"), automatic(listOf("en", "es", "pt", "fr")))
    private val decoder = SpatialDecoder(model)
    private val grid = KeyGrid(buildMap {
        for ((r, row) in KeyboardLetters.rows(AUTOMATIC).withIndex()) for ((i, c) in row.withIndex())
            if (c.isLetter()) put(c, KeyPoint(201 + (i - (row.length - 1) / 2.0) * 39.5, 66.5 + 56 * r))
    }, 39.5, 56.0, KeyRect(64.76, 212.0, 303.1, 257.0))

    private fun type(text: String, before: String = "", reader: SpatialDecoder = decoder) = TypingWord(reader, spatial = true).apply {
        reset(before)
        for (c in text) {
            val p = grid.centres[c.lowercaseChar()]
            if (p == null) explicit(c.toString()) else letter(c.toString(), p.x, p.y, grid)
        }
    }

    @Test fun aDistantTapStillOffersTheWordAndItsPlural() {
        for (word in listOf("screenshot", "screenshots")) assertTrue(model.index(word) >= 0)
        assertFalse(model.known("screenjhot"))
        val j = grid.centres.getValue('j')
        val tap = decoder.score(grid, j.x, j.y)
        val s = model.code('s')
        assertTrue(tap.cost[s] > SpatialDecoder.MAX_TAP_COST && s !in tap.choices)
        val w = type("Screenjhot")
        assertEquals(listOf("Screenjhot", "Screenshot", "Screenshots"), w.strip().map { it.text })
        assertEquals(listOf(Suggestion.Kind.Typed, Suggestion.Kind.Fix, Suggestion.Kind.Word), w.strip().map { it.kind })
        assertEquals("Screenshot", w.finish()?.replacement)
    }

    @Test fun allFiveLanguagesAndMixedText() {
        val all = SpatialDecoder(TypingModel.file(File("src/main/assets/typing/auto.hextm"), automatic(AUTOMATIC_LANGUAGES)))
        val rows = File("../benchmark/typing/tap-edit-cases.tsv").readLines().filterNot { it.startsWith('#') || it.isBlank() }
        val sections = rows.groupingBy { it.substringBefore('\t') }.eachCount()
        assertTrue(sections.keys.containsAll(AUTOMATIC_LANGUAGES + listOf("mix", "keep")))
        assertEquals(sections["en"], sections["es"])
        for (line in rows) {
            val (_, before, typed, expected) = line.split('\t')
            val w = type(typed, if (before.isEmpty()) "" else "$before ", all)
            val slots = w.strip()
            assertEquals("$line $slots", expected, w.finish()?.replacement ?: typed)
            if (expected != typed) assertTrue("$line $slots", Suggestion(expected, Suggestion.Kind.Fix) in slots)
        }
    }

    @Test fun noConfidentFixStillGivesATappableAlternative() {
        val w = type("grajias")
        assertNull(w.replacement())
        assertEquals(Suggestion("grajias", Suggestion.Kind.Typed), w.strip().first())
        assertTrue(Suggestion("gracias", Suggestion.Kind.Word) in w.strip())
        val off = type("Screenjhot").strip(autocorrect = false, nearWords = true)
        assertTrue(Suggestion("Screenshot", Suggestion.Kind.Word) in off)
        assertFalse(off.any { it.kind == Suggestion.Kind.Fix })
    }

    @Test fun aRareSpellingInAnotherLanguageIsOnlyASuggestion() {
        val all = SpatialDecoder(TypingModel.file(File("src/main/assets/typing/auto.hextm"), automatic(AUTOMATIC_LANGUAGES)))
        val w = type("franqais", "je parle ", all)
        assertTrue(all.model.validLiteral("franqais"))
        assertTrue(Suggestion("français", Suggestion.Kind.Word) in w.strip())
        assertNull(w.finish())
        assertTrue(type("Bonjqur", reader = SpatialDecoder(TypingModel.file(File("src/main/assets/typing/auto.hextm"),
            automatic(listOf("en", "es"))))).strip().none { it.text == "Bonjour" })
    }

    @Test fun aPersonalOrLearnedSpellingAndAnUndoStayLiteral() {
        decoder.personal = PersonalWords(model, listOf("Screenjhot", "autocorreqt"), emptyMap())
        for (w in listOf("Screenjhot", "autocorreqt")) assertNull(type(w).finish())
        decoder.personal = null
        val w = type("Screenjhot")
        w.restored("Screenjhot", "")
        assertNull(w.finish())
    }

    @Test fun aHeldAccentCannotBeDroppedOrChanged() {
        val w = type("téléphqne", "mon ")
        assertEquals("téléphone", w.replacement())
        val other = type("tèléphqne", "mon ")
        assertTrue(other.strip().none { it.text == "téléphone" })
        assertNull(other.replacement())
    }

    @Test fun deletingAfterAHeldAccentOnlyRemovesTheLastTapsSpeed() {
        val w = type("")
        w.fastTaps = FastTaps(.4)
        val p = grid.centres.getValue('t')
        w.letter("t", p.x, p.y, grid, .2)
        w.explicit("é")
        w.letter("t", p.x, p.y, grid, .8)
        assertEquals(.5, w.speed, 1e-9)
        w.pop()
        assertEquals(.2, w.speed, 1e-9)
        w.pop()
        assertEquals(.2, w.speed, 1e-9)
    }

    @Test fun spellingEditsRespectTheOutputFilter() {
        val w = type("asshqle")
        assertTrue(model.index("asshole") >= 0)
        assertTrue(model.neverSuggest.blocks("asshole", false, -1))
        assertFalse(w.strip().any { it.text == "asshole" })
        w.suggestSwearWords = true
        assertTrue(w.strip().any { it.text == "asshole" })
    }

    @Test fun theLiteralCanUseAllOfAnOtherwiseEmptyRow() {
        val weights = listOf(125f, 0f, 0f).map { suggestionWeight(it, 56) }
        assertEquals(1f, weights.first() / weights.sum(), 0f)
        assertEquals(56f, suggestionWeight(12f, 56), 0f)
        assertTrue(suggestionWeight(125f, 56) > suggestionWeight(70f, 56))
    }
}
