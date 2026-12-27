package com.hex.droid.typing

import com.hex.droid.keyboard.KeyboardLetters
import java.io.File
import java.nio.file.Files
import kotlin.math.hypot
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpanishSwipeTest {
    private companion object {
        val five = automatic(AUTOMATIC_LANGUAGES)
        fun reader(language: String, own: List<String> = emptyList()): SwipeReader {
            val file = File("src/main/assets/typing/${language.substringBefore(':')}.hextm")
            val decoder = SpatialDecoder(TypingModel.file(file, language))
            if (own.isNotEmpty()) decoder.personal = PersonalWords(decoder.model, own, emptyMap())
            return SwipeReader(decoder).apply { prepare(false) }
        }
        val layouts = listOf(reader("es"), reader(five))
        val grid = KeyGrid(buildMap {
            for ((r, row) in KeyboardLetters.rows(AUTOMATIC).withIndex()) for ((i, c) in row.withIndex())
                if (c.isLetter()) put(c, KeyPoint((10 - row.length) / 2.0 + i + 0.5, r + 0.5))
        }, 1.0, 1.0)
    }

    /** Straight strokes through centres, with no special treatment for a repeated key or a held accent. */
    private fun SwipeReader.swipe(text: String, before: String = "", timed: Boolean = true, limit: Int = 8): List<String> {
        val points = text.map { c -> grid.centres.getValue(if (c == 'ñ') c else SpatialDecoder.foldAccents(c.toString()).single()) }
        val xs = ArrayList<Double>(); val ys = ArrayList<Double>()
        for ((a, b) in points.zipWithNext()) {
            val n = (10 * hypot(b.x - a.x, b.y - a.y)).roundToInt()
            for (i in 0 until n) {
                xs.add(a.x + (b.x - a.x) * i / n)
                ys.add(a.y + (b.y - a.y) * i / n)
            }
        }
        xs.add(points.last().x); ys.add(points.last().y)
        val times = if (timed) DoubleArray(xs.size) { it * 0.01 } else null
        val previous = TypingWord.previousWord(before).lowercase().ifEmpty { null }
        return ranked(decode(xs.toDoubleArray(), ys.toDoubleArray(), times, xs.size, grid, previous, limit, model.lean(before)).candidates)
    }

    @Test fun requestedSwipesWinOnBothLayoutsWithOrWithoutTimestamps() {
        val forms = "cómprate pásale dámelo llámame decirle rápidamente ahorita plancito cafecito"
        for (reader in layouts) for (word in forms.split(' ')) for (timed in listOf(true, false)) {
            val ranked = reader.swipe(word, timed = timed)
            assertEquals("${reader.model.language} $word timed=$timed $ranked", word, ranked.first())
            assertEquals(ranked.size, ranked.distinct().size)
        }
    }

    @Test fun inflectionAndAccentRulesAlsoReachTheStrip() {
        val forms = "vámonos sentaos dándomelo decírselo tráemelo enséñame efímeramente simpáticamente " +
            "amiguitas muñequito cancioncita vergüencita ñamecito"
        for (reader in layouts) {
            for (word in forms.split(' ')) {
                val strip = reader.swipe(word).take(4)
                assertTrue("${reader.model.language} $word $strip", word in strip)
            }
            // The two commands differ only by a repeated key. The known command keeps the lead.
            val same = reader.swipe("dígannos")
            assertEquals("díganos", same.first())
            assertTrue("dígannos" in same.take(4))
            assertEquals("plancito", reader.swipe("plancito", limit = 1).single())
        }
    }

    @Test fun filtersApplyEvenToWordsOutsideTheFrequencyModel() {
        val dir = Files.createTempDirectory("hex-swipe").toFile()
        try {
            for (name in listOf("es.hextm", "es.derived"))
                File("src/main/assets/typing", name).copyTo(File(dir, name))
            File(dir, "never-suggest.tsv").writeText("es\tswear\tplancito\nes\tslur\tun plancito\n")
            val model = TypingModel.file(File(dir, "es.hextm"), "es")
            assertEquals(-1, model.index("plancito"))
            val reader = SwipeReader(SpatialDecoder(model))
            reader.prepare(false)
            assertFalse("plancito" in reader.swipe("plancito"))
            reader.prepare(true)
            assertEquals("plancito", reader.swipe("plancito").first())
            assertFalse("plancito" in reader.swipe("plancito", "un "))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun ordinaryWordsLanguageChoiceAndPersonalSpellingsKeepTheirReading() {
        for (reader in layouts) for (word in listOf("comparte", "tomate", "pasarle", "casa", "mañana", "traicionaste"))
            assertEquals(word, reader.swipe(word).first())
        val auto = layouts.last()
        assertFalse("vedte" in auto.swipe("vedte"))
        assertEquals("pale", auto.swipe("pale", "the color is ").first())
        assertFalse("plancito" in auto.swipe("plancito", "the color is "))
        assertTrue("plancito" in auto.swipe("plancito", "tenemos un "))
        assertFalse("plancito" in reader(automatic(listOf("en", "fr", "it"))).swipe("plancito"))
        val custom = reader(five, listOf("PlanCito")).swipe("plancito")
        assertEquals("PlanCito", custom.first())
        assertEquals(1, custom.count { it.equals("plancito", ignoreCase = true) })
    }

    @Test fun demotingARareNameKeepsTheWinningOrdinaryWordAheadOfANewAlternate() {
        val auto = reader("auto:en,es,pt,fr")
        val name = SwipeDecoder.Candidate("odile", 26.16)
        val word = SwipeDecoder.Candidate("people", 30.14)
        val alternate = SwipeDecoder.Candidate("oídle", 29.95, alternateOnly = true)
        assertEquals("people", auto.ranked(listOf(name, word)).first())
        assertEquals(listOf("people", "oídle", "odile"), auto.ranked(listOf(name, alternate, word)))
    }
}
