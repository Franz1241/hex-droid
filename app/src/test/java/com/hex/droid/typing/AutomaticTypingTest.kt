package com.hex.droid.typing

import java.io.File
import java.util.Locale
import kotlin.math.hypot
import com.hex.droid.keyboard.KeyboardLetters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Automatic: one typing model of five languages on Spanish's keys (benchmark/typing/build-multilingual-model.py), read for
 * the ones chosen. A word any of them has stays as typed, and a slip in one is put right by the word and the words before
 * it. English and Español are the main ones here, with Português and Français as guests. */
class AutomaticTypingTest {
    private companion object {
        fun decoder(vararg languages: String) =
            SpatialDecoder(TypingModel.file(File("src/main/assets/typing/auto.hextm"), automatic(languages.toList())))
        val both by lazy { decoder("en", "es") }
        val four by lazy { decoder("en", "es", "pt", "fr") }
        val five by lazy { decoder("en", "es", "pt", "fr", "it") }
        /** Spanish's keys, spaced as the quality gate spaces them. */
        val grid = KeyGrid(buildMap {
            for ((r, row) in KeyboardLetters.rows(AUTOMATIC).withIndex()) for ((i, c) in row.withIndex())
                if (c.isLetter()) put(c, KeyPoint(201 + (i - (row.length - 1) / 2.0) * 39.5, 66.5 + 56 * r))
        }, 39.5, 56.0, KeyRect(64.76, 212.0, 303.1, 257.0))
    }
    private val model get() = both.model
    private fun word(decoder: SpatialDecoder = both) = TypingWord(decoder, spatial = true)

    private fun TypingWord.tap(text: String) {
        for (c in text) {
            // A held accent is no tap on a key of its own, as KeyboardEngine.accent types it.
            val p = grid.centres[c.lowercaseChar()]
            if (p == null) explicit(c.toString()) else letter(c.toString(), p.x, p.y, grid)
        }
    }
    /** [text] typed a key at a time, dead centre, with a space after every word: what the field ends with. */
    private fun typed(text: String, decoder: SpatialDecoder = both): String {
        val w = word(decoder)
        var field = ""
        w.reset()
        for (token in text.split(' ')) {
            w.tap(token)
            field += token
            w.finish()?.let { field = field.removeSuffix(it.original) + it.replacement }
            field += " "
            w.reset(field)
        }
        return field.trimEnd()
    }
    /** The same with English and Español alone, and with guests beside them: a guest breaks no word of the main ones. */
    private fun stays(vararg texts: String) { for (t in texts) for (d in listOf(both, four, five)) assertEquals(t, typed(t, d)) }
    private fun fixes(text: String, want: String) { for (d in listOf(both, four, five)) assertEquals("${d.model.language}", want, typed(text, d)) }

    @Test fun aWordOfEitherLanguageStaysAsTyped() {
        stays("the", "si", "el", "solo", "esta", "in", "sin", "once", "pie", "come", "has", "reunion", "me", "no", "a", "y")
        stays("the reunion was great", "under the regimen", "matrix inversion is slow", "a deep well", "she has a red car")
        stays("si no quiero", "el tren", "esta casa", "once personas", "sin embargo", "como estas", "adn humano")
    }

    @Test fun aSlipInEnglishIsNoSpanishWord() {
        fixes("teh cat", "the cat")
        fixes("I dont know", "I don't know")
        fixes("becuase of the weather", "because of the weather")
        fixes("they woudl like", "they would like")
    }

    @Test fun aSlipInSpanishIsNoEnglishWord() {
        fixes("tambien", "también")
        fixes("hasta despues", "hasta después")
        fixes("quiero mas cafe", "quiero más café")
        fixes("la reunion de hoy", "la reunión de hoy")
        fixes("porqie no puedo", "porque no puedo")
    }

    @Test fun enyeIsAKeyAndIsPutBackWhereItWasMeant() {
        stays("mañana", "el niño", "este año", "la señora", "español")
        fixes("el nino come", "el niño come")
        fixes("la senora", "la señora")
    }

    @Test fun oneSentenceMayWriteBoth() {
        stays("el deadline es mañana", "send me the documento", "quiero que me digas the truth", "vamos al meeting con the team")
        fixes("porque dont worry", "porque don't worry")
        fixes("I told her que tambien", "I told her que también")
    }

    /** Which language a word is read in follows the words before it, and nothing else: the same text always reads the
     * same, whatever was typed before it. */
    @Test fun theLeanFollowsTheTextAlone() {
        val english = model.lean("I would like to see the ")
        val spanish = model.lean("me gustaría ver la casa de ")
        assertTrue("$english", english.reads("en") && english.of("en") > .8)
        assertTrue("$spanish", spanish.reads("es") && spanish.of("es") > .8)
        assertEquals(model.base, model.lean(""))
        assertEquals(model.base.of("en"), model.base.of("es"), 0.0)
        assertEquals(english, model.lean("I would like to see the "))
        // Switching languages moves it within a few words, and a word nothing knows moves nothing.
        assertTrue(model.lean("I would like to see me gustaría ver la casa de ").reads("es"))
        assertEquals(english, model.lean("I would like to see the zqxwvk "))
        val house = model.index("house"); val casa = model.index("casa")
        assertTrue(model.languageCost(-1, house, english) < model.languageCost(-1, house, spanish))
        assertTrue(model.languageCost(-1, casa, spanish) < model.languageCost(-1, casa, english))
    }

    /** A guest starts far less likely than a main language, never impossible, and a phrase of it turns the text its way. */
    @Test fun aGuestLeansOnlyOnceItIsWritten() {
        val m = four.model
        assertEquals(listOf("pt", "fr"), m.guests)
        assertTrue("${m.base}", m.base.of("pt") > 0 && m.base.of("pt") < m.base.of("es") / 5)
        assertEquals(0.0, m.base.of("it"), 0.0)
        assertTrue("${m.lean("você não está ")}", m.lean("você não está ").reads("pt"))
        assertTrue("${m.lean("je ne sais pas ")}", m.lean("je ne sais pas ").reads("fr"))
        assertTrue(m.lean("no sé dónde está la ").reads("es"))
        assertTrue(m.lean("I don't know where the ").reads("en"))
        assertTrue(m.lean("não sei onde está but I think that we should ").reads("en"))
    }

    /** Only the languages chosen are read: another's words are as unknown as nonsense, and its letters no letters. */
    @Test fun aLanguageNotChosenIsNotThere() {
        for (w in listOf("bonjour", "aujourd'hui", "obrigado")) {
            assertTrue(w, model.index(w) < 0)
            assertTrue(w, four.model.index(w) >= 0)
        }
        assertTrue(four.model.index("così") < 0 && five.model.index("così") >= 0)
        assertEquals(0, model.code('ã'))
        assertTrue(four.model.code('ã') != 0)
        // Nor offered: no completion, next word or reading of it.
        val w = word()
        w.reset("quiero "); w.tap("obrigad")
        assertTrue("${w.suggestions()}", w.suggestions().none { it.startsWith("obrigad") && it != "obrigad" })
        for (before in listOf("", "I want ", "la "))
            assertTrue(before, word().predictions(before).all { p -> listOf("en", "es").any { model.has(p.lowercase(), it) } })
    }

    /** A phrase of a guest is typed as it is written, and its accents come back in it as on its own layout. */
    @Test fun aGuestsPhraseIsKeptAndItsAccentsRestored() {
        for (text in listOf("você não está aqui", "muito obrigado pela ajuda", "je ne sais pas", "merci beaucoup mon ami", "au revoir"))
            for (d in listOf(four, five)) assertEquals(text, typed(text, d))
        for (d in listOf(four, five)) {
            assertEquals("eu não sei onde você está", typed("eu nao sei onde voce está", d))
            assertEquals("je suis très fatigué", typed("je suis tres fatigue", d))
        }
        assertEquals("non so perché", typed("non so perche", five))
        // Inside a sentence of a main language, too.
        assertEquals("me dijo je t'aime y ya", typed("me dijo je t'aime y ya", four))
        assertEquals("she said muito obrigado to me", typed("she said muito obrigado to me", four))
    }

    /** A guest's accent is put on only in its own text: "voce" in an English or Spanish sentence is left alone. */
    @Test fun aGuestsAccentsStayOutOfTheMainLanguages() {
        for (before in listOf("I think that", "quiero que", "the", "la casa de")) {
            val out = typed("$before voce", four)
            assertFalse(out, out.endsWith("você"))
        }
        assertEquals("nós sabemos que você", typed("nós sabemos que voce", four))
        // Nor its contractions' apostrophes: "jai" is French's "j'ai" only after French.
        assertFalse(typed("the jai", four).endsWith("j'ai"))
        // The main languages' own words, which a guest writes another way, are theirs.
        stays("a", "as", "is", "on", "para mi casa", "me and my friends")
    }

    /** With two languages, neither is a guest; the first two picked are the main ones, whichever they are. */
    @Test fun theFirstTwoAreTheMainOnes() {
        assertEquals(emptyList<String>(), model.guests)
        val m = decoder("pt", "fr", "en").model
        assertEquals(listOf("en"), m.guests)
        assertTrue(m.base.of("pt") == m.base.of("fr") && m.base.of("en") < m.base.of("pt"))
        assertEquals("não sei", typed("nao sei", decoder("pt", "en")))
    }

    /** Every other model has no languages to lean between: no lean changes any of its costs. */
    @Test fun aModelOfOneLanguageNeverLeans() {
        val es = TypingModel.file(File("src/main/assets/typing/es.hextm"), "es")
        assertEquals(LanguageLean.NONE, es.lean("I would like to see the "))
        assertFalse(es.automatic)
        val casa = es.index("casa")
        assertEquals(0.92 + es.frequencyCost(casa) * 0.125, es.languageCost(-1, casa), 0.0)
    }

    @Test fun capitalsAreEachLanguagesOwn() {
        fixes("i think so", "I think so")
        fixes("on monday", "on Monday")
        fixes("im in london", "I'm in London")
        // Spanish writes its days and months without one, and names with it.
        stays("el lunes", "en enero")
        fixes("en madrid", "en Madrid")
        // A capital you type stays.
        fixes("Tambien", "También")
        fixes("Teh cat", "The cat")
    }

    @Test fun nextWordsAndCompletionsAreTheLanguageBeingWritten() {
        val w = word()
        assertTrue("${w.predictions("I want ")}", "to" in w.predictions("I want "))
        assertTrue("${w.predictions("quiero que ")}", w.predictions("quiero que ").all { model.has(it.lowercase(), "es") })
        fun offered(before: String, start: String): List<String> { w.reset(before); w.tap(start); return w.suggestions() }
        val english = offered("I think that we ", "sho")
        val spanish = offered("creo que la ", "sema")
        assertTrue("$english", "should" in english)
        assertTrue("$spanish", "semana" in spanish)
        // Three words to start with before there is any text, of both.
        assertEquals(3, w.predictions("").size)
    }

    @Test fun yourOwnWordsApplyInEitherLanguage() {
        for (locale in listOf(null, "", "en_US", "en-GB", "es", "es_MX", "es-419")) assertTrue("$locale", PersonalWords.applies(locale, model.language))
        for (locale in listOf("fr_FR", "pt_BR", "de")) assertFalse(locale, PersonalWords.applies(locale, model.language))
        assertTrue(PersonalWords.applies("pt_BR", four.model.language))
        // One layout's entry is still not the other's.
        assertFalse(PersonalWords.applies("es_MX", "en"))
        assertFalse(PersonalWords.applies("en_US", "es"))
        // A word learned here is kept for every language; learned elsewhere, for its own.
        assertNull(PersonalDictionary.locale(model.language))
        assertEquals(Locale.forLanguageTag("es"), PersonalDictionary.locale("es"))
        val own = SpatialDecoder(model).apply { personal = PersonalWords(model, listOf("Ibai", "tuiteo"), emptyMap()) }
        val w = TypingWord(own, spatial = true)
        w.reset("me lo dijo "); w.tap("tuiteo")
        assertNull(w.replacement())
    }

    @Test fun neverSuggestReadsBothLists() {
        val never = model.neverSuggest
        for (w in listOf("fuck", "mierda")) {
            assertTrue(w, never.blocks(w, false, -1))
            assertFalse(w, never.blocks(w, true, -1))
        }
        for (w in listOf("nigger", "maricón")) assertTrue(w, never.blocks(w, true, -1))
        // English's list has "negro"; it is Spanish's word for black, so here it is a word like any other.
        for (w in listOf("negro", "negros")) assertFalse(w, never.blocks(w, false, -1))
        // French and Italian swear words that are ordinary ones here, and a guest's own stay out.
        for (w in listOf("con", "negro", "fica", "bite")) assertFalse(w, five.model.neverSuggest.blocks(w, false, -1))
        for (w in listOf("putain", "cazzo", "merda")) assertTrue(w, five.model.neverSuggest.blocks(w, false, -1))
        assertTrue(TypingModel.file(File("src/main/assets/typing/en.hextm"), "en").neverSuggest.blocks("negro", false, -1))
        stays("un gato negro")
    }

    /** English words name an emoji; a Spanish word spelled like one doesn't. */
    @Test fun emojiAreForEnglishWords() {
        fun english(before: String, text: String): Boolean { val w = word(); w.reset(before); w.tap(text); return w.readsEnglish }
        assertTrue(english("a slice of ", "pie"))
        assertFalse(english("me duele el ", "pie"))
        assertTrue(english("I love this ", "pizza"))
    }

    @Test fun aHardwareKeyboardsSlipsAreFixedInBoth() {
        fun fix(typed: String, before: String) = HardwareFixes.fix(model, null, typed, before, false, lean = model.lean("$before "))
        assertEquals("tomorrow", fix("tomorow", "see you"))
        assertEquals("trabajo", fix("trabjao", "el"))
        for (w in listOf("reunion", "casa", "house")) assertNull(w, fix(w, "la"))
    }

    // A swipe along straight lines through the word's keys, a point every tenth of a key.
    private fun swiped(text: String, before: String = "", decoder: SpatialDecoder = both): List<String> {
        val keys = SpatialDecoder.foldAccents(text).let { folded -> text.indices.map { if (text[it] == 'ñ') 'ñ' else folded[it] } }.filter { it != '\'' }
        val stops = keys.map { grid.centres.getValue(it) }.fold(listOf<KeyPoint>()) { out, p -> if (out.lastOrNull() == p) out else out + p }
        val xs = ArrayList<Double>(); val ys = ArrayList<Double>()
        for ((a, b) in stops.zipWithNext()) {
            val n = (hypot(b.x - a.x, b.y - a.y) / 4).toInt().coerceAtLeast(1)
            for (i in 0 until n) { xs += a.x + (b.x - a.x) * i / n; ys += a.y + (b.y - a.y) * i / n }
        }
        xs += stops.last().x; ys += stops.last().y
        val reader = SwipeReader(decoder).apply { prepare(false) }
        val previous = TypingWord.previousWord(before).lowercase().ifEmpty { null }
        return reader.ranked(reader.decode(xs.toDoubleArray(), ys.toDoubleArray(), DoubleArray(xs.size) { it * 0.008 }, xs.size, grid,
            previous, 4, decoder.model.lean(before)).candidates)
    }

    @Test fun swipesReadBothLanguages() {
        for ((before, text) in listOf("" to "thanks", "I need the " to "keyboard", "see you " to "tomorrow", "I " to "don't",
            "" to "gracias", "nos vemos " to "mañana", "la " to "reunión", "yo " to "también", "el " to "teclado",
            "el " to "deadline", "send me the " to "documento")) {
            if ('\'' in text) assertTrue("$before$text: ${swiped("dont", before)}", swiped("dont", before).any { it.equals(text, true) })
            else assertEquals("$before: ${swiped(text, before)}", text, swiped(text, before).first().lowercase())
        }
        // The same path is the word the text before reads as.
        assertEquals("reunion", swiped("reunion", "we had a family ").first())
        assertNotEquals("reunion", swiped("reunion", "mañana tengo una ").first())
    }

    /** Swiping reads the same words by the same lean: a guest's in its phrase, never one of a language not chosen. */
    @Test fun swipesReadTheGuestsToo() {
        for ((before, text) in listOf("você " to "não", "muito " to "obrigado", "je ne " to "sais", "merci " to "beaucoup",
            "I need the " to "keyboard", "nos vemos " to "mañana", "la " to "reunión", "thank " to "you"))
            assertEquals("$before: ${swiped(text, before, four)}", text, swiped(text, before, four).first().lowercase())
        assertFalse("${swiped("obrigado", "muito ")}", "obrigado" in swiped("obrigado", "muito ").map { it.lowercase() })
    }
}
