package com.hex.droid.keyboard

import android.content.SharedPreferences
import android.text.InputType
import android.view.inputmethod.EditorInfo
import java.io.File
import java.util.concurrent.Executor
import com.hex.droid.diagnostics.TypingTimings
import com.hex.droid.speech.Spoken
import com.hex.droid.typing.AUTOMATIC_LANGUAGES
import com.hex.droid.typing.KeyGrid
import com.hex.droid.typing.KeyPoint
import com.hex.droid.typing.KeyRect
import com.hex.droid.typing.SpatialDecoder
import com.hex.droid.typing.Suggestion
import com.hex.droid.typing.TypingModel
import com.hex.droid.typing.TypingPreferences
import com.hex.droid.typing.automatic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What one key press costs on the keyboard's main thread: how many times it asks the app's text field, and how long the
 * work on our own side takes (the tap read, the word model, the strip).
 *
 * Every [KeyboardTextTarget] call is a synchronous round trip to the app on the keyboard's own main thread, and a slow
 * app answers late: Google Play reports that wait as Hex's own ANR (input dispatching timed out, up to 2 s, #3364). On a
 * mid-range phone (a Galaxy A55, the report this harness was written for) that plus the per-key work on top is what a
 * person feels as typing that stutters.
 *
 * Nothing here needs a device: the field is a fake that counts its calls, and the model is the shipped English one. The
 * taps go through what the keys call, KeyPlaneView.likelier then KeyboardEngine.letter. */
class TypingLatencyTest {
    /** Android's SharedPreferences, in memory: TypingPreferences reads it, nothing here writes it. */
    private class Prefs : SharedPreferences {
        private val map = HashMap<String, Any?>()
        override fun getAll(): MutableMap<String, *> = map
        override fun getString(key: String, def: String?): String? = map[key] as String? ?: def
        override fun getStringSet(key: String, def: MutableSet<String>?): MutableSet<String>? = def
        override fun getInt(key: String, def: Int): Int = map[key] as Int? ?: def
        override fun getLong(key: String, def: Long): Long = map[key] as Long? ?: def
        override fun getFloat(key: String, def: Float): Float = map[key] as Float? ?: def
        override fun getBoolean(key: String, def: Boolean): Boolean = map[key] as Boolean? ?: def
        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            override fun putString(key: String, value: String?) = apply { map[key] = value }
            override fun putStringSet(key: String, values: MutableSet<String>?) = apply { map[key] = values }
            override fun putInt(key: String, value: Int) = apply { map[key] = value }
            override fun putLong(key: String, value: Long) = apply { map[key] = value }
            override fun putFloat(key: String, value: Float) = apply { map[key] = value }
            override fun putBoolean(key: String, value: Boolean) = apply { map[key] = value }
            override fun remove(key: String) = apply { map.remove(key) }
            override fun clear() = apply { map.clear() }
            override fun commit() = true
            override fun apply() {}
        }
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    }

    /** The app's field: its text, its cursor, and a count of every call the keyboard makes on it. */
    private class Field {
        var text = ""
        var caret = 0
        private var read = 0
        private var written = 0
        val target = object : KeyboardTextTarget {
            override val connected get() = true
            override fun before(length: Int): String { read++; return text.substring(maxOf(0, caret - length), caret) }
            override fun after(length: Int): String { read++; return text.substring(caret, minOf(text.length, caret + length)) }
            override fun selected(): String? { read++; return null }
            // As a field's own: a capital at the start and after a sentence ends.
            override fun capsMode(mask: Int): Int {
                read++
                val before = text.substring(0, caret)
                val start = before.isEmpty() ||
                    before.last().let { c -> c.isWhitespace() && before.trimEnd().let { it.isEmpty() || it.last() in ".!?" } }
                return if (start) 1 else 0
            }
            override fun commit(t: String): Boolean {
                written++; text = text.substring(0, caret) + t + text.substring(caret); caret += t.length
                return true
            }
            override fun deleteBefore(length: Int): Boolean {
                written++; text = text.substring(0, caret - length) + text.substring(caret); caret -= length
                return true
            }
            override fun deleteCodePointsBefore(count: Int): Boolean {
                written++
                val cut = text.substring(0, caret).offsetByCodePoints(caret, -count)
                text = text.substring(0, cut) + text.substring(caret); caret = cut
                return true
            }
            override fun beginBatch() {}
            override fun endBatch() {}
            override fun setSelection(start: Int, end: Int): Boolean { written++; caret = end; return true }
            override fun performEditorAction(id: Int) = true
            override fun defaultEditorAction() = true
            override fun sendKey(code: Int) {}
        }
        /** Calls that only read the field, each waiting on the app's main thread: the count these tests bound. */
        val reads get() = read
        fun reset() { read = 0; written = 0 }
    }

    private class Surface : KeyboardSurface {
        var updates = 0
        var last = emptyList<Suggestion?>()
        override fun showPage(page: KeyboardPage) {}
        override fun shown(slots: List<Suggestion?>) { updates++; last = slots }
        override fun undoDictation(shown: Boolean) {}
    }

    private val pitch = 39.5
    private val grid = grid("qwertyuiop", "asdfghjkl", "zxcvbnm")
    private fun grid(vararg rows: String): KeyGrid {
        val centres = LinkedHashMap<Char, KeyPoint>()
        for ((r, letters) in rows.withIndex())
            for ((i, c) in letters.withIndex())
                centres[c] = KeyPoint(201 + (i - (letters.length - 1) / 2.0) * pitch, 66.5 + 56 * r)
        return KeyGrid(centres, pitch, 56.0, KeyRect(64.76, 212.0, 303.1, 257.0))
    }
    private val sentence = "the quick brown fox jumps over the lazy dog"

    private val decoder by lazy { SpatialDecoder(TypingModel.file(File("src/main/assets/typing/en.hextm"), "en")) }

    /** Automatic with all five of its languages: a model twice as large, that also reads the last words for which
     * language is being written. */
    private val five = automatic(AUTOMATIC_LANGUAGES)
    private val multilingual by lazy { SpatialDecoder(TypingModel.file(File("src/main/assets/typing/auto.hextm"), five)) }

    private inner class Typing(layout: Spoken = Spoken.English, code: String = layout.layoutCode, words: () -> SpatialDecoder = { decoder }, private val grid: KeyGrid = this@TypingLatencyTest.grid) {
        val field = Field()
        private var now = 0L
        val engine = KeyboardEngine(field.target, TypingPreferences(Prefs()), { layout }, { code }, { words() },
            clock = { now.also { now += 200 } })
        init {
            engine.surface = Surface()
            engine.startInput(EditorInfo().apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                initialSelStart = 0; initialSelEnd = 0
            })
            engine.configureTyping()
        }
        /** One letter key, as the keys make it: a tap near a key's edge first asks which letter it types
         * (KeyPlaneView.likelier, which only asks when a neighbouring key is within REACH), then it types; then the
         * app reports the text and cursor it left. [near] is empty for a tap in the middle of a key. */
        fun tap(c: Char, near: Map<Char, Double> = emptyMap()) {
            val p = grid.centres[c]!!
            val text = if (near.isEmpty()) c.toString() else engine.likelierLetter(c, near, grid.centres.keys).toString()
            engine.letter(text, p.x, p.y, grid)
            engine.updateSelection(field.caret - 1, field.caret - 1, field.caret, field.caret)
        }
        fun space() {
            engine.space()
            engine.updateSelection(field.caret - 1, field.caret - 1, field.caret, field.caret)
        }
        fun whole(text: String) { for (c in text) if (c == ' ') space() else tap(c) }
    }

    /** Each key of [text] and how many times it read the field. */
    private fun reads(typing: Typing, text: String): List<Pair<Char, Int>> {
        val out = ArrayList<Pair<Char, Int>>()
        for (c in text) {
            typing.field.reset()
            if (c == ' ') typing.space() else typing.tap(c)
            out.add(c to typing.field.reads)
        }
        return out
    }

    @Test fun typingTheSentenceGivesWhatWasTyped() {
        val typing = Typing()
        typing.whole(sentence)
        assertEquals(sentence, typing.field.text)
    }

    /** A tap reads the field twice, for the text after the cursor (whether a word may end there) and for its caps
     * mode. A word's first letter reads it once more, for the text before it, which the word list needs. */
    @Test fun aTapReadsTheFieldTwice() {
        val out = reads(Typing(), sentence)
        val mid = out.filterIndexed { i, pair -> pair.first != ' ' && i > 0 && out[i - 1].first != ' ' }
        assertTrue("a word's second letter on: $mid", mid.all { it.second <= 2 })
    }

    @Test fun aWordsFirstLetterReadsTheFieldThreeTimes() {
        val out = reads(Typing(), sentence)
        val first = out.filterIndexed { i, pair -> pair.first != ' ' && (i == 0 || out[i - 1].first == ' ') }
        assertTrue("a word's first letter: $first", first.all { it.second <= 3 })
    }

    /** A tap near a key's edge asks which letter it types without reading the field: the word being typed is the
     * keyboard's own (it read the field once per such tap before, to find that word). It reads what any tap does. */
    @Test fun aTapNearAKeysEdgeReadsNoMoreThanATapInAMiddle() {
        val typing = Typing()
        typing.whole("the qu")
        typing.field.reset()
        typing.tap('i', mapOf('o' to 3.0, 'u' to 4.5))
        assertEquals("a tap near a key's edge: ${typing.field.reads}", 2, typing.field.reads)
    }

    /** A space reads the field three times: the text before and after the cursor, and the caps mode, once for the
     * same cursor (the next words it offers ask, then the app reports the space). */
    @Test fun aSpaceReadsTheFieldThreeTimes() {
        val out = reads(Typing(), sentence).filter { it.first == ' ' }
        assertTrue("spaces: $out", out.all { it.second <= 3 })
    }

    @Test fun oneStripPerLiftAlreadyContainsTheCorrectionAndSpaceReusesTheSnapshot() {
        val typing = Typing()
        val surface = Surface()
        typing.engine.surface = surface
        typing.whole("teh")
        assertEquals(3, surface.updates)
        assertEquals(Suggestion("teh", Suggestion.Kind.Typed), surface.last[0])
        assertEquals(Suggestion("the", Suggestion.Kind.Fix), surface.last[1])
        typing.field.reset()
        typing.space()
        assertEquals("the ", typing.field.text)
        assertTrue("reads = ${typing.field.reads}", typing.field.reads <= 3)
    }

    @Test fun correctionDoesNotUseTextCachedAcrossKeyPresses() {
        val typing = Typing()
        typing.whole("teh")
        typing.field.text = "cat"
        typing.space()
        assertEquals("cat ", typing.field.text)
    }

    @Test fun preparingTheDecoderIsOffTheInputPathAndDoesNotReadTheField() {
        val field = Field()
        val jobs = ArrayDeque<Runnable>()
        var loads = 0
        val engine = KeyboardEngine(field.target, TypingPreferences(Prefs()), { Spoken.English }, { "en" },
            { loads++; decoder }, background = Executor { jobs.add(it) })
        engine.prepareTyping()
        engine.prepareTyping()
        assertEquals(0, loads)
        jobs.removeFirst().run()
        assertTrue(jobs.isEmpty())
        assertEquals(1, loads)
        assertEquals(0, field.reads)
        engine.startInput(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT })
        engine.configureTyping()
        assertEquals(1, loads)
    }

    @Test fun noTimingsInPasswordsOrPrivateFields() {
        val times = TypingTimings()
        val engine = KeyboardEngine(Field().target, TypingPreferences(Prefs()), { Spoken.English }, { "en" },
            { decoder }, diagnostics = times)
        engine.startInput(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD })
        assertEquals(null, engine.timings)
        engine.startInput(EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        })
        assertEquals(null, engine.timings)
        engine.startInput(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT })
        assertEquals(times, engine.timings)
    }

    @Test fun everyKeyOfTheSentenceStaysInsideItsBudget() {
        val out = reads(Typing(), sentence)
        println("latency reads per key: " + out.joinToString(" ") { "${it.first}:${it.second}" })
        assertTrue("per key: $out", out.all { it.second <= (if (it.first == ' ') 3 else 3) })
    }

    /** The work on the keyboard's own main thread per key press, including the fix on each letter.
     * Generous by design: it catches a per-key cost appearing at all (a scan, a
     * file, a second read), not a target. */
    @Test fun aKeyPressStaysUnderTheMainThreadBudget() {
        val typing = Typing()
        repeat(3) { typing.whole(sentence + " ") } // warm the model and the JIT
        val times = ArrayList<Long>()
        for (c in sentence) {
            val start = System.nanoTime()
            if (c == ' ') typing.space() else typing.tap(c)
            times.add(System.nanoTime() - start)
        }
        times.sort()
        val median = times[times.size / 2] / 1e6
        val p95 = times[times.size * 95 / 100] / 1e6
        println("latency per key: median=%.3f ms p95=%.3f ms max=%.3f ms".format(median, p95, times.last() / 1e6))
        assertTrue("median $median ms, p95 $p95 ms", p95 < 25.0)
    }

    /** The word model's own share, with the fix space puts in: what a slow phone multiplies. */
    @Test fun theWordModelAndTheStripStayCheap() {
        val typing = Typing()
        repeat(3) { typing.whole("keyboard ") }
        val taps = ArrayList<Long>()
        for (c in "keyboar") {
            val start = System.nanoTime()
            typing.tap(c)
            taps.add(System.nanoTime() - start)
        }
        val start = System.nanoTime()
        typing.space()
        val fixMs = (System.nanoTime() - start) / 1e6
        taps.sort()
        println("latency word: a tap median=%.3f ms, the space's fix %.3f ms".format(taps[taps.size / 2] / 1e6, fixMs))
        assertTrue(typing.field.text, typing.field.text.endsWith("keyboard "))
        assertTrue("the space's fix took $fixMs ms", fixMs < 50.0)
    }

    /** The same budgets with Automatic, on a sentence that changes language and has words to fix. */
    @Test fun fiveLanguagesStayInsideTheSameBudgets() {
        val typing = Typing(Spoken.Automatic, five, { multilingual }, grid("qwertyuiop", "asdfghjklñ", "zxcvbnm"))
        val mixed = "teh meeting es mañana y tambien vamos a la fiesta with the whole team "
        repeat(3) { typing.whole(mixed) }
        val taps = ArrayList<Long>(); val spaces = ArrayList<Long>()
        for (c in mixed) {
            val start = System.nanoTime()
            if (c == ' ') typing.space() else typing.tap(c)
            (if (c == ' ') spaces else taps).add(System.nanoTime() - start)
        }
        val p95 = (taps + spaces).sorted().let { it[it.size * 95 / 100] } / 1e6
        println("latency, five languages: a tap median=%.3f ms, a key p95=%.3f ms, the slowest space %.3f ms"
            .format(taps.sorted()[taps.size / 2] / 1e6, p95, spaces.max() / 1e6))
        assertTrue(typing.field.text, typing.field.text.lowercase().endsWith("the meeting es mañana y también vamos a la fiesta with the whole team "))
        assertTrue("p95 $p95 ms", p95 < 25.0)
        assertTrue("the slowest space's fix took ${spaces.max() / 1e6} ms", spaces.max() / 1e6 < 50.0)
    }

    /** A pick checks the word before the cursor against the text it already read, not a second read of the field: the
     * text before the cursor, the one after it, the word it must still be there (one read, not two) and the caps mode. */
    @Test fun aPickChecksTheWordWithoutReadingItAgain() {
        val typing = Typing()
        typing.whole("teh qu")
        typing.field.reset()
        typing.engine.pickSuggestion("quick")
        val text = typing.field.text
        assertTrue(text, text.endsWith("the quick "))
        assertEquals("reads ${typing.field.reads}", 4, typing.field.reads)
    }
}
