package com.hex.droid.keyboard

import com.hex.droid.keyboard.StripState.Hex
import com.hex.droid.keyboard.StripState.Row
import com.hex.droid.typing.Suggestion
import org.junit.Assert.*
import org.junit.Test

class StripStateTest {
    private val next = Suggestion("world", Suggestion.Kind.Next)
    private val state = StripState()

    @Test fun theMarkAndRecordingControlsShareOneEdgeAcrossRows() {
        for (left in listOf(true, false)) {
            state.suggest(emptyList())
            // A fresh copy replaces the tools within Toolbar. Neither moves the outer controls.
            for (row in listOf(state.layout(hexLeft = left), state.layout(tools = false, hexLeft = left),
                state.layout(choosing = true, hexLeft = left), state.layout(note = true, hexLeft = left),
                state.layout(notice = true, hexLeft = left), state.layout(undo = true, hexLeft = left),
                state.layout(inline = true, hexLeft = left), state.layout(compact = true, hexLeft = left))) {
                assertEquals(Hex.Normal, row.hex)
                assertEquals(left, row.hexLeft)
            }
            state.suggest(listOf(next))
            assertEquals(StripState.Layout(Row.Suggestions, Hex.Small, true, false, left), state.layout(hexLeft = left))
            assertEquals(Hex.Hidden, state.layout(hexLeft = left, emojiDictates = true).hex)
            assertEquals(Hex.Hidden, state.layout(hexLeft = left, holdSpace = HoldSpace.Dictation).hex)
            for (compact in listOf(false, true)) {
                assertEquals(StripState.Layout(Row.Dictation, Hex.Normal, false, false, left),
                    state.layout(idle = false, compact = compact, hexLeft = left))
                assertEquals(Hex.Hidden, state.layout(secure = true, compact = compact, hexLeft = left).hex)
                assertEquals(Hex.Hidden, state.layout(secure = true, inline = true, compact = compact, hexLeft = left).hex)
            }
            assertEquals(StripState.Layout(Row.Suggestions, Hex.Normal, false, false, left),
                state.layout(compact = true, hexLeft = left))
            state.back()
            assertEquals(StripState.Layout(Row.Toolbar, Hex.Normal, false, false, left), state.layout(hexLeft = left))
        }
    }

    @Test fun allKindsOfReadingReplaceTheToolbarAndLeaveOnlyBackAndTheDictationFallback() {
        assertEquals(Row.Toolbar, state.layout().row)
        for (kind in Suggestion.Kind.entries) {
            state.suggest(listOf(null, next.copy(kind = kind), null))
            assertEquals(StripState.Layout(Row.Suggestions, Hex.Small, back = true, shortcut = false), state.layout())
            assertEquals(StripState.Layout(Row.Suggestions, Hex.Hidden, back = true, shortcut = false),
                state.layout(tools = false, holdSpace = HoldSpace.Dictation))
        }
        state.suggest(listOf(null, null, null))
        assertEquals(Row.Toolbar, state.layout().row)
        assertEquals(Row.Hint, state.layout(tools = false).row)
    }

    @Test fun theCompactHexKeyReturnsWhenTheEmojiHoldIsUnavailableOnSymbols() {
        state.suggest(listOf(next))
        for (hold in HoldSpace.entries) {
            assertEquals(Hex.Hidden, state.layout(holdSpace = hold, emojiDictates = true).hex)
            assertEquals(if (hold == HoldSpace.Dictation) Hex.Hidden else Hex.Small,
                state.layout(holdSpace = hold, emojiDictates = false).hex)
        }
    }

    @Test fun backSurvivesRedrawsAndMenuUntilTheSlotsOrContextChange() {
        state.suggest(listOf(next))
        state.back()
        assertEquals(Row.Menu, state.layout(choosing = true).row)
        state.suggest(listOf(next.copy()))
        assertEquals(StripState.Layout(Row.Toolbar, Hex.Normal, back = false, shortcut = false), state.layout())
        assertEquals(Row.Toolbar, state.layout(tools = false).row)
        state.suggest(listOf(next.copy(kind = Suggestion.Kind.Typed)))
        assertEquals(Row.Suggestions, state.layout().row)
        state.back()
        state.suggest(listOf(next.copy(text = "worlds", kind = Suggestion.Kind.Typed)))
        assertEquals(Row.Suggestions, state.layout().row)
        state.back()
        state.contextChanged()
        assertEquals(Row.Suggestions, state.layout().row)
    }

    @Test fun statusAndAutofillRowsKeepPriorityOverBothStates() {
        state.suggest(listOf(next))
        repeat(2) {
            assertEquals(Row.Dictation, state.layout(idle = false, note = true, notice = true, undo = true).row)
            assertEquals(Row.Menu, state.layout(choosing = true, notice = true).row)
            assertEquals(Row.Note, state.layout(note = true, notice = true, undo = true).row)
            assertEquals(Row.Notice, state.layout(notice = true, undo = true, inline = true).row)
            assertEquals(Row.Undo, state.layout(undo = true, inline = true).row)
            assertEquals(Row.Inline, state.layout(inline = true, secure = true).row)
            assertFalse(state.layout(inline = true).shortcut)
            assertFalse(state.layout(notice = true).back)
            state.back()
        }
    }

    @Test fun passwordHintDoesNotBlockTheToolbarOrExposeDictation() {
        state.suggest(listOf(next))
        assertEquals(StripState.Layout(Row.Toolbar, Hex.Hidden, back = false, shortcut = true),
            state.layout(secure = true, hint = true))
        assertEquals(Row.Toolbar, state.layout(learns = false).row)
        assertEquals(Row.Inline, state.layout(inline = true, secure = true, hint = true).row)
    }

    @Test fun typingCanResumeAfterADictationNote() {
        assertEquals(Row.Note, state.layout(note = true, notice = true, inline = true).row)
        state.suggest(listOf(next.copy(kind = Suggestion.Kind.Typed)))
        assertEquals(Row.Suggestions, state.layout(note = true, hint = true).row)
        state.back()
        assertEquals(Row.Toolbar, state.layout(note = true, hint = true).row)
    }

    @Test fun hardwareStripHasNoBackOrToolbarAndKeepsItsNormalHexKey() {
        assertEquals(Row.Hint, state.layout(compact = true).row)
        state.suggest(listOf(next))
        assertEquals(StripState.Layout(Row.Suggestions, Hex.Normal, back = false, shortcut = false),
            state.layout(compact = true, holdSpace = HoldSpace.Dictation))
    }
}
