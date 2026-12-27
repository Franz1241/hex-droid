package com.hex.droid.typing

import com.hex.droid.keyboard.KeyboardLetters
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpanishDerivedTest {
    private companion object {
        fun decoder(language: String) = SpatialDecoder(TypingModel.file(
            File("src/main/assets/typing/${language.substringBefore(':')}.hextm"), language))
        val spanish = decoder("es")
        val five = decoder(automatic(AUTOMATIC_LANGUAGES))
        val grid = KeyGrid(buildMap {
            for ((r, row) in KeyboardLetters.rows(AUTOMATIC).withIndex()) for ((i, c) in row.withIndex())
                if (c.isLetter()) put(c, KeyPoint(201 + (i - (row.length - 1) / 2.0) * 39.5, 66.5 + 56 * r))
        }, 39.5, 56.0, KeyRect(64.76, 212.0, 303.1, 257.0))
    }

    // ñ has its own key on both layouts.
    private fun plain(word: String) = word.map { c ->
        if (c in "áéíóú") "aeiou"["áéíóú".indexOf(c)] else c
    }.joinToString("")

    private fun TypingWord.tap(text: String) {
        for (c in text) {
            val p = grid.centres[c.lowercaseChar()]
            if (p == null) explicit(c.toString()) else letter(c.toString(), p.x, p.y, grid)
        }
    }

    private fun type(reader: SpatialDecoder, token: String, before: String = "") = TypingWord(reader, spatial = true).apply {
        reset(before)
        tap(token)
    }

    @Test fun suggestionsInDisplayOrderAndWhatSpaceCommits() {
        val strips = mapOf(
            "cóm" to listOf("cóm", "cómo", "cómprate"),
            "comprate" to listOf("comprate", "cómprate", "comparte"),
            "pasale" to listOf("pasale", "pásale", "pasarle"),
            "damelo" to listOf("damelo", "dámelo"),
            "dimelo" to listOf("dimelo", "dímelo", "dime lo"),
            "llamame" to listOf("llamame", "llámame", "llamarme"),
            "rapidamente" to listOf("rapidamente", "rápidamente"),
            "ahorita" to listOf("ahorita"),
            "plancito" to listOf("plancito"),
            "poquito" to listOf("poquito", "poquitos"),
            "cafecito" to listOf("cafecito")
        )
        for (d in listOf(spanish, five)) for ((typed, expected) in strips) {
            val word = type(d, typed)
            val slots = word.strip()
            val label = "${d.model.language} $typed"
            val displayed = Suggestion.place(slots).mapNotNull { it?.text }
            val row = if (d === five && typed == "damelo") expected + "dímelo" else expected
            assertEquals(label, row, displayed)
            val fix = expected.getOrNull(1)?.takeUnless { typed == "cóm" || typed == "poquito" }
            assertEquals(label, fix, slots.singleOrNull { it.kind == Suggestion.Kind.Fix }?.text)
            assertEquals(label, fix, word.finish()?.replacement)
        }
    }

    @Test fun ordinarySentencesKeepTheirSpellingIncludingTheWordBefore() {
        for (d in listOf(spanish, five)) {
            val ends = mapOf(
                "el tomate está en la mesa" to listOf("mesa", "mesas", "mesada"),
                "mi amigo vive en esta calle" to listOf("calle", "calles", if (d === spanish) "callejón" else "called"),
                "mañana vamos al mercado" to listOf("mercado", "mercados", "mercadotecnia")
            )
            for ((sentence, expected) in ends) {
                var field = ""
                val word = TypingWord(d, spatial = true)
                for (token in sentence.split(' ')) {
                    word.reset(field)
                    word.tap(token)
                    val strip = Suggestion.place(word.strip()).mapNotNull { it?.text }
                    if (token == sentence.substringAfterLast(' ')) assertEquals(sentence, expected, strip)
                    assertNull("$sentence ($token)", word.finish())
                    field += "$token "
                }
                assertEquals("$sentence ", field)
            }
        }
    }

    @Test fun positiveCommandsGerundsAndInfinitivesRetainStress() {
        val rules = spanish.model.spanish!!
        val forms = "dame dele démosle dámelo dímelo díselo dásela déselo estate ponlo ponnos " +
            "pónmelo mantennos manténmelo siéntate siéntese siéntense vámonos vayámonos " +
            "levantémonos pongámoselo comprémoslo díganos dígannos díganselo llámennos " +
            "sentaos idos compraos salíos veníos dadme oídme hacedlo compráoslo " +
            "envíamelo cuéntaselo pídeselas escríbanme sígueme tráemelo devuélvemelo " +
            "decirle hacerlo oírlo reírse decíroslo decírselo dándole diciéndome leyéndola " +
            "comprándoselos sintiéndose dándomelo entregándotelas comprárnoslos acercársele"
        for (expected in forms.split(' ')) {
            assertEquals(expected, expected, rules.form(expected)?.text)
            assertEquals(expected, expected, rules.form(plain(expected))?.text)
        }
        for (invalid in listOf("vámosnos", "pongámosselo", "sentadosos", "sentados", "dáme", "déle",
                "cómpralole", "compralole", "compraronme", "créditole", "áyudame"))
            assertNull(invalid, rules.form(invalid))
    }

    @Test fun shortAndLongPrefixesOfferCommandsAndMissingAdverbs() {
        for (d in listOf(spanish, five)) for ((prefix, expected) in mapOf("Cóm" to "Cómprate",
                "comprat" to "cómprate", "pásal" to "pásale", "dámel" to "dámelo", "llamam" to "llámame",
                "simpaticam" to "simpáticamente", "efímeramen" to "efímeramente")) {
            val word = type(d, prefix)
            for (slots in listOf(word.strip(), word.strip(autocorrect = false)))
                assertTrue("${d.model.language} $prefix $slots", slots.any { it.text == expected && it.kind == Suggestion.Kind.Word })
        }
    }

    @Test fun missingAccentsAreCorrectionsOnlyWithAutocorrect() {
        for (d in listOf(spanish, five)) {
            val forms = "cómprate pásale pásala cómprame dímelo dámelo llámame ayúdame escríbeme mándame cuéntame " +
                "vámonos dándole diciéndome rápidamente fácilmente últimamente efímeramente líricamente " +
                "préstamelo tráemelo levántense fíjate aduéñate veníos díselo dígannos pongámoselo decírselo comprándoselo"
            for (expected in forms.split(' ')) {
                val w = type(d, plain(expected))
                assertFalse(w.strip(autocorrect = false).any { it.kind == Suggestion.Kind.Fix })
                assertTrue("$expected ${w.strip()}", Suggestion(expected, Suggestion.Kind.Fix) in w.strip())
                assertEquals(expected, expected, w.finish()?.replacement)
                assertTrue(expected, w.knows(expected))
            }
            for (word in listOf("obviamente", "decirle", "hacerlo", "dame", "dele", "sentaos", "idos", "tomate", "bonito", "delito")) {
                val w = type(d, word)
                assertTrue(word, w.knows(word))
                assertNull(word, w.finish())
            }
        }
        assertNull(spanish.model.spanish!!.form("rapidomente"))
        assertNull(spanish.model.spanish!!.form("casamente"))
    }

    @Test fun diminutivesAreKnownWithoutLearningOrSuggestingNewOnes() {
        val examples = "ahorita plancito plancitos planecito poquito poquitas cafecito cafecitos amiguito amiguitas " +
            "momentito ratito pedacito amorcito casita solecito solcito lucecitas florecita corazoncito " +
            "cancioncita piececito manita barquito taquitos pajarito madrecita chiquita gatitos"
        for (d in listOf(spanish, five)) {
            for (token in examples.split(' ')) {
                val w = type(d, token)
                assertTrue(token, d.model.diminutive(token))
                assertTrue(token, w.knows(token))
                assertNull(token, LearnedWords.candidate(token, "", { d.model.code(it) != 0 }, w::knows))
                assertFalse(token, w.strip().any { it.kind == Suggestion.Kind.Fix })
                assertNull(token, w.finish())
            }
            assertFalse(type(d, "plancit").strip().any { it.text == "plancito" })
            for (bad in listOf("qwertyito", "amigito", "po cito", "casitita", "miito", "credito", "ambito"))
                assertFalse(bad, d.model.diminutive(bad))
        }
    }

    @Test fun respectTheLanguageChoicePersonalSpellingsAndExplicitInput() {
        assertNull(decoder(automatic(listOf("en", "fr", "it"))).model.spanish)
        assertNull(type(five, "comprate", "in Italia voi ").finish())
        assertNull(type(five, "rapidamente", "eles precisam chegar ").finish())
        assertNull(type(five, "facilmente", "você pode fazer isso ").finish())
        assertNull(type(five, "ditele").finish())
        assertEquals("università", type(five, "universita", "studio in questa ").finish()?.replacement)
        val d = decoder("es")
        d.personal = PersonalWords(d.model, listOf("pasale"), emptyMap())
        assertNull(type(d, "pasale").finish())
        assertNull(type(d, "comprate").apply { restored("comprate", "") }.finish())
        assertFalse(type(five, "compráte").strip().any { it.text == "cómprate" })
    }
}
