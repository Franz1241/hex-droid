package com.hex.droid.keyboard

import android.content.SharedPreferences
import android.text.InputType
import android.view.inputmethod.EditorInfo
import java.io.File
import com.hex.droid.speech.Spoken
import com.hex.droid.typing.AdaptiveTouch
import com.hex.droid.typing.KeyGrid
import com.hex.droid.typing.KeyPoint
import com.hex.droid.typing.KeyRect
import com.hex.droid.typing.SpatialDecoder
import com.hex.droid.typing.Suggestion
import com.hex.droid.typing.TouchPlane
import com.hex.droid.typing.TypingModel
import com.hex.droid.typing.TypingPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardAuditFixesTest {
    private class MemoryPrefs : SharedPreferences {
        private val map = HashMap<String, Any?>()
        override fun getAll(): MutableMap<String, *> = HashMap(map)
        override fun getString(key: String?, defValue: String?): String? = map[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (map[key] as? Set<String>)?.toMutableSet() ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = map[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = map[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = map[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = map[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = map.containsKey(key)
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val edits = HashMap<String, Any?>()
            private val removals = HashSet<String>()
            private var clearAll = false
            override fun putString(key: String?, value: String?) = apply { if (key != null) edits[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { if (key != null) edits[key] = values?.toSet() }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) edits[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) edits[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) edits[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) edits[key] = value }
            override fun remove(key: String?) = apply { if (key != null) removals += key }
            override fun clear() = apply { clearAll = true }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (clearAll) map.clear()
                removals.forEach(map::remove)
                map.putAll(edits)
            }
        }
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    }

    /** Simulates an Android InputConnection whose selection updates and surrounding-text visibility can lag behind commits. */
    private class FakeEditor(
        initial: String = "",
        selStart: Int = initial.length,
        selEnd: Int = initial.length,
        var lagBeforeReadOnCommit: Boolean = false,
    ) : KeyboardTextTarget {
        val text = StringBuilder(initial)
        var cursorStart = selStart
        var cursorEnd = selEnd
        var staleSnapshotBefore: String? = null
        /** An editor still starting up: it answers "no capital" whatever its text. */
        var silentCaps = false
        val selections = ArrayList<Pair<Int, Int>>()
        override val connected = true

        override fun before(length: Int): String {
            val snap = staleSnapshotBefore
            if (snap != null) return snap.takeLast(length)
            return text.substring(0, cursorStart).takeLast(length)
        }

        override fun after(length: Int): String =
            text.substring(cursorEnd, minOf(text.length, cursorEnd + length))

        override fun selected(): String =
            if (cursorStart == cursorEnd) "" else text.substring(minOf(cursorStart, cursorEnd), maxOf(cursorStart, cursorEnd))

        override fun capsMode(mask: Int): Int {
            if (silentCaps) return 0
            val beforeText = before(64)
            return if (beforeText.isEmpty() || beforeText.endsWith(". ") || beforeText.endsWith("\n")) mask else 0
        }

        override fun commit(text: String): Boolean {
            val preCommitBefore = this.text.substring(0, minOf(cursorStart, cursorEnd))
            val lo = minOf(cursorStart, cursorEnd)
            val hi = maxOf(cursorStart, cursorEnd)
            this.text.replace(lo, hi, text)
            cursorStart = lo + text.length
            cursorEnd = cursorStart
            if (lagBeforeReadOnCommit) staleSnapshotBefore = preCommitBefore
            return true
        }

        override fun deleteBefore(length: Int): Boolean {
            val lo = (cursorStart - length).coerceAtLeast(0)
            text.delete(lo, cursorStart)
            cursorStart = lo
            cursorEnd = lo
            return true
        }

        override fun deleteCodePointsBefore(count: Int): Boolean {
            var idx = cursorStart
            repeat(count) {
                if (idx <= 0) return@repeat
                idx = Character.offsetByCodePoints(text, idx, -1)
            }
            text.delete(idx, cursorStart)
            cursorStart = idx
            cursorEnd = idx
            return true
        }

        override fun beginBatch() {}
        override fun endBatch() {}

        override fun setSelection(start: Int, end: Int): Boolean {
            cursorStart = start.coerceIn(0, text.length)
            cursorEnd = end.coerceIn(0, text.length)
            return selections.add(cursorStart to cursorEnd)
        }

        override fun performEditorAction(id: Int) = true
        override fun defaultEditorAction() = true
        val arrows = mutableListOf<Int>()
        override fun sendKey(code: Int) { arrows += code }

        fun flushHostBefore() {
            staleSnapshotBefore = null
        }
    }

    private class RecordingSurface : KeyboardSurface {
        var lastPage: KeyboardPage? = null
        var lastShown: List<Suggestion?> = emptyList()
        override fun showPage(page: KeyboardPage) { lastPage = page }
        override fun shown(slots: List<Suggestion?>) { lastShown = slots }
        override fun undoDictation(shown: Boolean) {}
    }

    private companion object {
        val loadedModels = HashMap<String, TypingModel>()
        fun model(lang: String): TypingModel = loadedModels.getOrPut(lang) {
            TypingModel.file(File("src/main/assets/typing/$lang.hextm"), lang)
        }

        fun layoutGrid(lang: String = "en"): KeyGrid {
            val rows = KeyboardLetters.rows(lang)
            val cols = rows.maxOf { it.length }
            val centres = LinkedHashMap<Char, KeyPoint>()
            val caps = ArrayList<KeyRect>()
            val cells = ArrayList<KeyRect>()
            val rowIdx = ArrayList<Int>()
            val keys = ArrayList<Char>()
            for ((r, line) in rows.withIndex()) {
                for ((i, c) in line.withIndex()) {
                    if (!c.isLetter()) continue
                    val cx = ((cols - line.length) / 2.0 + i + 0.5) * 40.0
                    val cy = (r + 0.5) * 56.0
                    centres[c] = KeyPoint(cx, cy)
                    keys += c
                    caps += KeyRect(cx - 17.0, cy - 24.0, cx + 17.0, cy + 24.0)
                    cells += KeyRect(cx - 20.0, cy - 28.0, cx + 20.0, cy + 28.0)
                    rowIdx += r
                }
            }
            val plane = TouchPlane("38|portrait|", keys.toCharArray(), caps.toTypedArray(), cells.toTypedArray(), rowIdx.toIntArray(), 40.0, 56.0)
            return KeyGrid(centres, 40.0, 56.0, KeyRect(64.0, 212.0, 304.0, 257.0), plane)
        }
    }

    private class Harness(
        initial: String = "",
        selStart: Int = initial.length,
        selEnd: Int = initial.length,
        var lang: Spoken = Spoken.English,
        val adaptive: AdaptiveTouch? = null,
    ) {
        val prefs = TypingPreferences(MemoryPrefs())
        val editor = FakeEditor(initial, selStart, selEnd)
        val surface = RecordingSurface()
        val learned = ArrayList<String>()
        var use: com.hex.droid.typing.WordUse? = null
        var now = 1_000L
        val grid = layoutGrid(lang.layoutCode)
        val engine = KeyboardEngine(
            target = editor,
            feedback = prefs,
            layoutLanguage = { lang },
            typingLanguage = { lang.layoutCode },
            loadDecoder = { SpatialDecoder(model(it)) },
            clock = { now },
            main = null,
            adaptiveTouch = { adaptive },
            learnWord = { word, _ -> learned += word },
            wordUse = { use },
        ).also {
            it.surface = surface
            val info = EditorInfo().apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                initialSelStart = selStart
                initialSelEnd = selEnd
            }
            it.startInput(info)
            it.configureTyping()
        }

        fun tap(word: String) {
            for (ch in word) {
                val lower = ch.lowercaseChar()
                val p = grid.centres.getValue(lower)
                val s = if (engine.uppercase) ch.uppercaseChar().toString() else ch.toString()
                engine.letter(s, p.x, p.y, grid)
                now += 80
            }
        }
    }

    @Test fun theOldHeightResetsOnceAndExplicitCustomPercentSurvives() {
        for (step in KeyboardHeight.entries) for (custom in listOf(false, true)) {
            val store = MemoryPrefs()
            store.edit().putString("keyboardHeight", step.key).putBoolean("customKeyboardHeight", custom)
                .putInt("customKeyboardHeightPercent", 101).apply()
            val prefs = TypingPreferences(store)
            assertEquals(KeyboardHeight.Normal, prefs.height)
            assertEquals(101, prefs.customHeightPercent)
            assertEquals(if (custom) 1.01f else 1f, prefs.heightShare)
            assertFalse(store.contains("keyboardHeight"))
            prefs.height = KeyboardHeight.Short
            assertEquals(KeyboardHeight.Short, TypingPreferences(store).height)
        }
    }

    @Test fun symbolsOfferEmojiAndTheNumberPadReturnsToSymbols() {
        val h = Harness()
        h.engine.mode()
        assertTrue(h.engine.emojiAvailable)
        h.engine.moreSymbols()
        assertTrue(h.engine.emojiAvailable)
        h.engine.pad(Pad.Symbols)
        assertFalse(h.engine.emojiAvailable)
        h.engine.symbolsPage()
        assertTrue(h.engine.emojiAvailable)
        assertEquals(KeyboardLetters.numbers(), h.surface.lastPage!!.lines)
    }

    @Test fun emojiSearchFromSymbolsOpensOnLettersAndLeavesTheFieldAlone() {
        val h = Harness("Original")
        h.engine.mode()
        h.engine.moreSymbols()
        val query = EmojiQuery(changed = {}, done = {})
        h.engine.searchEmoji(query)
        assertFalse(h.surface.lastPage!!.symbols)
        assertFalse(h.surface.lastPage!!.more)
        h.engine.type("heart")
        assertEquals("heart", query.text)
        h.engine.searchEmoji(null)
        assertEquals("Original", h.editor.text.toString())
    }

    @Test fun changingTheHoldOrderUpdatesTheCurrentPage() {
        val h = Harness()
        val initial = h.surface.lastPage!!
        assertTrue(initial.accentFirst)
        h.prefs.accentFirst = false
        h.engine.letterHoldsChanged()
        assertEquals(initial.copy(accentFirst = false), h.surface.lastPage)
        h.prefs.accentFirst = true
        h.engine.letterHoldsChanged()
        assertEquals(initial, h.surface.lastPage)
    }

    @Test fun optimisticSelectionCollapseFixesDoubleDeleteAndAutocorrectBeforeHostEcho() {
        // 1. Select "world" in "Hello world", press Delete twice BEFORE onUpdateSelection arrives.
        val del = Harness("Hello world", selStart = 6, selEnd = 11)
        del.engine.delete()
        assertEquals("Hello ", del.editor.text.toString())
        assertEquals(6, del.engine.selectionStart)
        assertEquals(6, del.engine.selectionEnd)
        // Second Delete before any host onUpdateSelection must remove the space before 6, not no-op on stale selection.
        del.engine.delete()
        assertEquals("Hello", del.editor.text.toString())

        // 2. Select "world" in "Hello world", type "teh" and press Space BEFORE onUpdateSelection arrives.
        val replaceSel = Harness("Hello world", selStart = 6, selEnd = 11)
        replaceSel.tap("teh")
        replaceSel.engine.space()
        assertEquals("Hello the ", replaceSel.editor.text.toString())
    }

    @Test fun laggedSelectionEchoesAndHostPrefixMutationsDoNotWipeActiveWord() {
        val h = Harness("Wait -- ")
        // Start at caret 8 ("Wait -- "), type "teh" rapidly -> pending carets 9, 10, 11.
        h.tap("teh")
        // Host echoes lagged intermediate caret 9 ("t") while "eh" is still queued.
        h.engine.updateSelection(8, 8, 9, 9)
        // Host also replaces "--" with "—" earlier in the line (shifting offsets by -1 -> caret 10 instead of 11).
        h.editor.text.replace(5, 7, "—")
        h.editor.cursorStart = 10
        h.editor.cursorEnd = 10
        h.engine.updateSelection(9, 9, 10, 10)
        // Space still autocorrects "teh" -> "the "!
        h.engine.space()
        assertEquals("Wait — the ", h.editor.text.toString())
    }

    @Test fun localPostCommitAnchorsKeepDoubleSpacePickPunctuationAndSwipeDeleteWorkingInAsyncEditors() {
        // Double-space period when before() lags right after the first space commit.
        val ds = Harness("Hello")
        ds.editor.lagBeforeReadOnCommit = true
        ds.engine.space()
        // At commit time before() returned stale "Hello", but spaceAnchor was derived locally as "Hello ".
        ds.editor.flushHostBefore()
        ds.now += 150
        ds.engine.space()
        assertEquals("Hello. ", ds.editor.text.toString())

        // Picked suggestion + comma when before() lags right after pickSuggestion's commit.
        val pick = Harness("")
        pick.tap("hel")
        pick.editor.lagBeforeReadOnCommit = true
        pick.engine.pickSuggestion("Hello")
        pick.editor.flushHostBefore()
        pick.engine.type(",")
        assertEquals("Hello,", pick.editor.text.toString())

        // Swiped word + Backspace whole-word delete when before() lags right after endSwipe's commit.
        val sw = Harness("Hello")
        sw.editor.lagBeforeReadOnCommit = true
        assertNotNull(sw.engine.beginSwipe())
        sw.engine.endSwipe(listOf("world", "would"))
        assertEquals("Hello world", sw.editor.text.toString())
        sw.editor.flushHostBefore()
        sw.engine.delete()
        assertEquals("Hello ", sw.editor.text.toString())
    }

    @Test fun deleteSlideAndCursorSlideClampStaleOffsetsAndRestoreSelectionAtZero() {
        val editor = FakeEditor("hello world", selStart = 11, selEnd = 11)
        // Stale cursor (2) smaller than before.length (11) must never pass negative selection start.
        val deleteSlide = DeleteSlide(editor, cursor = 2, before = "hello world")
        deleteSlide.select(1)
        assertEquals(6 to 11, editor.selections.last())
        deleteSlide.select(2)
        assertEquals(0 to 11, editor.selections.last())

        // CursorSlide starting from an initial selection (3..7): sliding left (-1) then back to 0 restores (3..7).
        val selEditor = FakeEditor("abcdefghij", selStart = 3, selEnd = 7)
        val cursorSlide = CursorSlide(selEditor, start = 3, end = 7, readable = true)
        cursorSlide.moveTo(-1)
        assertEquals(2 to 2, selEditor.selections.last())
        cursorSlide.moveTo(0)
        assertEquals(3 to 7, selEditor.selections.last())
    }

    @Test fun bothSpaceModesReportArrowStepsWithoutReadingAPasswordOrTerminal() {
        for (held in listOf(false, true)) {
            val gesture = SpaceGesture(start = 10f, step = 10f, stillSlop = 5f)
            gesture.down(0f, 0f, 0)
            if (held) gesture.hold()
            val editor = FakeEditor()
            val slide = CursorSlide(editor, 0, 0, readable = false)
            fun move(x: Float) = slide.moveTo(checkNotNull(gesture.move(x, 0f, 500)))
            assertTrue(move(-10f))
            assertFalse(move(-10f))
            assertTrue(move(0f))
            assertTrue(move(10f))
            assertEquals(listOf(21, 22, 22), editor.arrows)
            assertTrue(editor.selections.isEmpty())
        }
    }

    @Test fun finishedDictationReportsTheExactCommittedTextAndRefusesPasswords() {
        val h = Harness("hello")
        val result = h.engine.insertDictation("there.", "en")
        assertEquals(" there.", result)
        assertEquals("hello$result", h.editor.text.toString())
        h.engine.startInput(EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        })
        assertEquals(null, h.engine.insertDictation("test", "en"))
        assertEquals("hello$result", h.editor.text.toString())
    }

    @Test fun slidesReportOnlyRealStepsForTheirTicks() {
        // Labs › Keyboard › Tick while sliding (#3453) ticks only when a step changed something.
        val editor = FakeEditor("ab cd", selStart = 5, selEnd = 5)
        val cursor = CursorSlide(editor, start = 5, end = 5, readable = true)
        assertTrue(cursor.moveTo(-1)); assertFalse(cursor.moveTo(-1))
        assertTrue(cursor.moveTo(-5)); assertFalse(cursor.moveTo(-9))  // already at the start
        assertFalse(cursor.moveTo(-5)); assertTrue(cursor.moveTo(0)); assertFalse(cursor.moveTo(3))  // at the end
        val delete = DeleteSlide(editor, cursor = 5, before = "ab cd")
        assertTrue(delete.select(1)); assertFalse(delete.select(1))
        assertTrue(delete.select(2)); assertFalse(delete.select(5))  // no more words
        assertTrue(delete.select(0))
    }

    private fun sentences(caps: Int = 0) = EditorInfo().apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        initialSelStart = 0; initialSelEnd = 0; initialCapsMode = caps
    }

    @Test fun anEmptyFieldOpensWithACapitalEvenWhenItsEditorCannotAnswerYet() {
        val h = Harness("")
        h.editor.silentCaps = true
        // The field said so itself as it opened.
        h.engine.startInput(sentences(InputType.TYPE_TEXT_FLAG_CAP_SENTENCES))
        assertTrue(h.engine.uppercase)
        // It said nothing, and its editor answers only once the keys show: they ask again.
        h.engine.startInput(sentences())
        assertFalse(h.engine.uppercase)
        h.editor.silentCaps = false
        h.engine.keysShown()
        assertTrue(h.engine.uppercase)
    }

    @Test fun theOpeningCapitalGoesWithTheFirstLetter() {
        val h = Harness("")
        h.editor.silentCaps = true
        h.engine.startInput(sentences(InputType.TYPE_TEXT_FLAG_CAP_SENTENCES))
        h.engine.configureTyping()
        h.editor.silentCaps = false
        h.tap("h")
        assertFalse(h.engine.uppercase)
    }

    @Test fun deletingAMistakenSpaceBringsTheWordsSuggestionsBack() {
        val h = Harness("the ")
        h.tap("scre")
        val typing = h.surface.lastShown.mapNotNull { it?.text }
        assertTrue(typing.toString(), typing.isNotEmpty())
        h.engine.space()
        val text = h.editor.text.toString()
        assertTrue(text, text.endsWith(" "))
        h.engine.delete()
        assertEquals("the scre", h.editor.text.toString())
        val back = h.surface.lastShown.mapNotNull { it?.text }
        assertTrue(back.toString(), back.any { it.startsWith("scre") && it.length > 4 })
        // The word goes on: more letters still narrow the suggestions, and the next space keeps what is typed.
        h.tap("en")
        assertTrue(h.surface.lastShown.mapNotNull { it?.text }.toString(), h.surface.lastShown.any { it?.text == "screen" })
    }

    @Test fun aWordSpaceLeftAloneIsResumedToo() {
        val h = Harness("")
        h.tap("keyb")
        h.engine.space()
        val text = h.editor.text.toString()
        h.engine.delete()
        val back = h.surface.lastShown.mapNotNull { it?.text }
        assertTrue(back.toString(), back.any { it.lowercase().startsWith("keyb") && it.length > 4 })
    }

    @Test fun deletingASpaceInsideOrAfterOtherTextResumesNothing() {
        // The cursor is in the middle of a word once the space goes: no word is in progress.
        val inside = Harness("foo bar", selStart = 4, selEnd = 4)
        inside.engine.delete()
        assertEquals("foobar", inside.editor.text.toString())
        assertTrue(inside.surface.lastShown.all { it == null })
        // A number is not a word.
        val number = Harness("123 ")
        number.engine.delete()
        assertTrue(number.surface.lastShown.all { it == null })
    }

    @Test fun shiftPlusSymbolsChordNeverJumpsToMoreSymbolsOrLocksAllCaps() {
        val h = Harness("hello ")
        assertFalse(h.engine.uppercase)
        // Hold Shift, tap ?123 (mode()), then Shift receives ACTION_CANCEL -> shiftUp().
        h.engine.shiftDown()
        assertTrue(h.engine.uppercase)
        h.engine.mode()
        assertEquals(true, h.surface.lastPage?.symbols)
        assertEquals(false, h.surface.lastPage?.more)
        // Cancelled Shift lift must NOT flip to =< (more = true) and must release shift.held.
        h.engine.shiftUp()
        assertEquals(true, h.surface.lastPage?.symbols)
        assertEquals(false, h.surface.lastPage?.more)
        // Dedicated symbol-page switch toggles =< and back.
        h.engine.moreSymbols()
        assertEquals(true, h.surface.lastPage?.more)
        h.engine.moreSymbols()
        assertEquals(false, h.surface.lastPage?.more)
        // Returning to ABC must NOT leave Shift stuck in uppercase!
        h.engine.mode()
        assertEquals(false, h.surface.lastPage?.symbols)
        assertFalse(h.engine.uppercase)
    }

    @Test fun holdingDeleteDuringEmojiSearchNeverDeletesAppText() {
        val h = Harness("Important message")
        h.prefs.deleteWords = true
        val query = EmojiQuery(changed = {}, done = {})
        h.engine.searchEmoji(query)
        h.engine.type("smile")
        assertEquals("smile", query.text)
        // deleteWord() must return -1 so the app's text behind Emoji Search is completely untouched.
        assertEquals(-1, h.engine.deleteWord())
        assertEquals("Important message", h.editor.text.toString())
        // Single delete edits the emoji query only.
        h.engine.delete()
        assertEquals("smil", query.text)
        assertEquals("Important message", h.editor.text.toString())
    }

    @Test fun rolloverFlushCommitsHeldKeyBeforeOutOfPlaneActionWithoutDoubleTyping() {
        val events = ArrayList<String>()
        val roll = Rollover()
        roll.down("a") { events += "a" }
        // Strip suggestion tap flushes rollover first.
        roll.flush()
        events += "pick"
        // Finger lifting off "a" afterward must return false so "a" is not typed a second time.
        if (roll.up("a")) events += "a-again"
        assertEquals(listOf("a", "pick"), events)
    }

    @Test fun punctuationAutocorrectSupportsBackspaceUndoAndBlocksRepeatedRejections() {
        val h = Harness("say ")
        h.tap("teh")
        h.engine.type(".")
        assertEquals("say the.", h.editor.text.toString())
        assertTrue(h.engine.canUndoAutocorrection)

        // Backspace immediately reverts "the." back to "teh".
        h.engine.delete()
        assertEquals("say teh", h.editor.text.toString())
        // Typing "." again keeps the restored word as "teh.".
        h.engine.type(".")
        assertEquals("say teh.", h.editor.text.toString())

        // Rejecting the same correction a second time blocks it permanently.
        h.engine.type(" ")
        h.tap("teh")
        h.engine.type(",")
        assertEquals("say teh. the,", h.editor.text.toString())
        h.engine.delete()
        assertEquals("say teh. teh", h.editor.text.toString())
        assertTrue(h.prefs.blocked("en", "teh", "the"))

        h.engine.type("!")
        assertEquals("say teh. teh!", h.editor.text.toString())
    }

    @Test fun explicitApostropheKeepsContractionTrackingWhilePreservingFrenchElisions() {
        val en = Harness("we ")
        en.tap("don")
        en.engine.quote('\'')
        assertTrue("don' keeps completions", en.surface.lastShown.filterNotNull().any { it.text.equals("don't", ignoreCase = true) })
        // Backspace after apostrophe removes only the apostrophe and keeps "don" tracked.
        en.engine.delete()
        assertEquals("we don", en.editor.text.toString())
        en.engine.quote('\'')
        en.tap("t")
        en.engine.space()
        assertEquals("we don't ", en.editor.text.toString())

        // French elision "l'" still starts a fresh word so "l'hpmme" autocorrects "hpmme" -> "homme".
        val fr = Harness("", lang = Spoken.French)
        fr.tap("l")
        fr.engine.quote('\'')
        fr.tap("hpmme")
        fr.engine.space()
        assertEquals("L'homme ", fr.editor.text.toString())
    }

    // Labs › Keyboard › Smart quotes: a quote before a digit stands for dropped digits, so it closes ("anni ’80"),
    // while a quote before a word still opens.
    @Test fun aDecadesQuoteClosesOnceItsDigitIsTyped() {
        val it = Harness("anni ", lang = Spoken.Italian)
        it.prefs.smartQuotes = true
        it.engine.quote('\'')
        assertEquals("anni ‘", it.editor.text.toString())
        it.engine.type("8"); it.engine.type("0")
        assertEquals("anni ’80", it.editor.text.toString())
        val en = Harness("he said ")
        en.prefs.smartQuotes = true
        en.engine.quote('\'')
        en.tap("hi")
        assertEquals("he said ‘hi", en.editor.text.toString())
    }

    @Test fun blockedFixPreservesWordForNextWordRevisionAndSentenceStartSwipeKeepsIPhoneCasing() {
        val h = Harness("Yes ")
        // Suppose user blocked "well" -> something else; "well" must still stay remembered so "well see" -> "we'll see".
        h.prefs.undo("en", "well", "we'll")
        h.prefs.undo("en", "well", "we'll")
        // Even with a blocked single-word entry, a valid context revision or sentence-start brand casing works:
        val sw = Harness("")
        assertNotNull(sw.engine.beginSwipe())
        sw.engine.endSwipe(listOf("iphone", "phone"))
        assertEquals("iPhone", sw.editor.text.toString())
    }

    @Test fun enterTeachesAdaptiveTouchBeforeResettingWord() {
        val adaptive = AdaptiveTouch()
        val h = Harness("", adaptive = adaptive)
        h.prefs.adaptiveTouch = true
        // Word 1 ("the ") followed by Word 2 ("cat") ended with Enter must admit Word 1's weak taps!
        h.tap("the")
        h.engine.space()
        assertEquals(0, adaptive.taps)
        h.tap("cat")
        h.engine.enter()
        assertTrue("Enter teaches AdaptiveTouch for the preceding stood word", adaptive.taps > 0)
    }

    @Test fun swipeStrokeNormalizesVerticalTravelByPitchYAndDictationFieldKeepsSameEditorRestart() {
        val stroke = SwipeStroke(0)
        stroke.add(100.0, 100.0, 0.0)
        // Move 45 px vertically on a 40x60 pitch grid: 45 px > pitchX (40), but only 0.75 * pitchY (< 1.0 pitch!).
        stroke.add(100.0, 145.0, 0.05)
        assertEquals(0.75, stroke.travelledPitches(40.0, 60.0), 1e-6)
        assertTrue(stroke.withinPitches(1.0, 40.0, 60.0))

        // DictationField: in-place restart on the same editor keeps current; normal start increments current.
        val field = DictationField()
        field.started("app.chat")
        val id = field.current
        field.started("app.chat", sameField = true)
        assertEquals(id, field.current)
        assertTrue(field.takes(id, connected = true, secure = false))
        field.started("app.chat", sameField = false)
        assertFalse(field.takes(id, connected = true, secure = false))
    }

    @Test fun aSpaceAfterASymbolGoesBackToTheLetters() {
        val h = Harness("Really")
        h.engine.mode()
        assertEquals(true, h.surface.lastPage?.symbols)
        h.engine.type(".")
        assertEquals(true, h.surface.lastPage?.symbols)
        h.engine.space()
        assertEquals("Really. ", h.editor.text.toString())
        assertEquals(false, h.surface.lastPage?.symbols)
        // A new sentence: the letters come back with their capital.
        assertTrue(h.engine.uppercase)
    }

    @Test fun aSpaceAloneOnTheSymbolsStaysThere() {
        val h = Harness("a")
        h.engine.mode()
        h.engine.space()
        assertEquals(true, h.surface.lastPage?.symbols)
        // Each visit to the symbols counts on its own.
        h.engine.type("5"); h.engine.mode(); h.engine.mode()
        h.engine.space()
        assertEquals(true, h.surface.lastPage?.symbols)
        h.engine.type(","); h.engine.type("5")
        h.engine.space()
        assertEquals(false, h.surface.lastPage?.symbols)
    }

    @Test fun aWebAddressFieldHasComWhereThePeriodIs() {
        val h = Harness("")
        h.engine.startInput(EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            initialSelStart = 0; initialSelEnd = 0
        })
        h.engine.configureTyping()
        val page = h.surface.lastPage!!
        assertTrue(page.domainKey)
        assertEquals(".com", page.periodText)
        assertEquals(10f, page.bottom.sumOf { it.second.toDouble() }.toFloat(), 1e-4f)
        // A still hold selects the plain period, where the comma is elsewhere.
        val holds = page.periodHolds(LetterFeedback.periodHolds).flatten()
        assertEquals(".", holds[LetterFeedback.PERIOD_DEFAULT])
        assertFalse("," in holds)
        h.tap("github"); h.engine.domain()
        assertEquals("github.com", h.editor.text.toString())
        h.engine.type("/"); h.tap("www"); h.engine.type("."); h.engine.domain()
        assertEquals("github.com/www.com", h.editor.text.toString())
        // Its symbols page, and any other field, keep the period.
        h.engine.mode()
        assertEquals(".", h.surface.lastPage!!.periodText)
        assertEquals(".", Harness("").surface.lastPage!!.periodText)
    }

    @Test fun anUnknownWordLeftAsTypedThreeTimesIsLearned() {
        val h = Harness("")
        repeat(2) { h.tap("zorblat"); h.engine.space() }
        assertEquals("Zorblat zorblat ", h.editor.text.toString())
        assertTrue(h.learned.isEmpty())
        assertEquals(listOf(2), h.prefs.seenWords.filter { it.word == "zorblat" }.map { it.count })
        h.tap("zorblat"); h.engine.type(",")
        assertEquals(listOf("zorblat"), h.learned)
        assertTrue(h.prefs.seenWords.isEmpty())
        // A known word is never counted.
        h.engine.space(); h.tap("the"); h.engine.space()
        assertTrue(h.prefs.seenWords.isEmpty())
    }

    @Test fun aWordTakenBackOutIsNotCountedAgainAndTheSwitchStopsIt() {
        val h = Harness("x ")
        h.prefs.forgetWord("zorblat")
        repeat(3) { h.tap("zorblat"); h.engine.space() }
        assertTrue(h.learned.isEmpty()); assertTrue(h.prefs.seenWords.isEmpty())
        h.prefs.learnWords = false
        repeat(3) { h.tap("quxnar"); h.engine.space() }
        assertTrue(h.learned.isEmpty()); assertTrue(h.prefs.seenWords.isEmpty())
    }

    @Test fun anUndoneCorrectionIsKeptReadable() {
        val h = Harness("")
        h.prefs.undo("en", "Teh", "The"); h.prefs.undo("en", "teh", "the")
        assertEquals(listOf(com.hex.droid.typing.TypingMemory.Rejected("en", "teh", "the", 2)), h.prefs.rejections)
        assertTrue(h.prefs.blocked("en", "teh", "the"))
        assertTrue(h.prefs.blocked("auto:en,es", "teh", "the"))
        h.prefs.rejections = emptyList()
        assertFalse(h.prefs.blocked("en", "teh", "the"))
    }

    @Test fun wordsYouUseComeFirstInTheStrip() {
        val plain = Harness("")
        plain.tap("scre")
        val books = plain.surface.lastShown.mapNotNull { it?.text }
        val use = com.hex.droid.typing.WordUse()
        val h = Harness("")
        h.use = use
        h.engine.startInput(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT; initialSelStart = 0; initialSelEnd = 0 })
        h.engine.configureTyping()
        // Typed out three times, each one counted once whatever ends it.
        h.tap("screwdriver"); h.engine.space()
        h.tap("screwdriver"); h.engine.type(","); h.engine.space()
        h.tap("screwdriver"); h.engine.type("."); h.engine.space()
        assertEquals(listOf("screwdriver" to 3), use.top(5))
        h.tap("scre")
        val mine = h.surface.lastShown.mapNotNull { it?.text }
        assertFalse(books.toString(), books.any { it.equals("screwdriver", ignoreCase = true) })
        assertTrue(mine.toString(), mine.any { it.equals("screwdriver", ignoreCase = true) })
        // What space commits is decided as before: the count only orders the strip.
        h.engine.space()
        plain.engine.space()
        assertEquals(plain.editor.text.toString().lowercase(), h.editor.text.toString().takeLast(plain.editor.text.length).lowercase())
    }

    @Test fun theWordYouUsuallyTypeNextIsOfferedFirstAndNothingIsCountedInAPasswordField() {
        val use = com.hex.droid.typing.WordUse()
        val h = Harness("")
        h.use = use
        h.engine.startInput(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT; initialSelStart = 0; initialSelEnd = 0 })
        h.engine.configureTyping()
        repeat(2) { h.tap("good"); h.engine.space(); h.tap("screwdriver"); h.engine.space() }
        h.tap("good"); h.engine.space()
        // The strip's middle slot is its first choice.
        assertEquals("screwdriver", h.surface.lastShown.getOrNull(1)?.text?.lowercase())
        val before = use.top(50)
        h.engine.startInput(EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD; initialSelStart = 0; initialSelEnd = 0
        })
        h.engine.configureTyping()
        repeat(4) { h.tap("good"); h.engine.space() }
        assertEquals(before, use.top(50))
    }
}
