package com.hex.droid.keyboard

import com.hex.droid.typing.Suggestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Only one shortcut to each action. A masked chip can open no page, so Clipboard stays beside it. */
class ClipboardKeysTest {
    @Test fun noDuplicateClipboardControlsAcrossAllStripSettings() {
        val flags = listOf(true, false)
        val clip = CopiedClip("recent", 1L)
        for (history in flags) for (tools in flags) for (keys in flags) for (offer in flags)
            for (secure in flags) for (hasClip in flags) for (recent in flags) for (suggestions in flags) {
                val state = StripState()
                if (suggestions) state.suggest(listOf(Suggestion("word", Suggestion.Kind.Word)))
                val layout = state.layout(secure = secure, tools = tools)
                val busy = layout.row != StripState.Row.Toolbar
                val fresh = JustCopied.offer(offer, history, tools, busy, { secure }) { if (recent) clip else null }
                val buttons = KeyboardTools.tools(tools, busy = busy || fresh != null, secure = { secure },
                    emoji = { true }, canUndo = { false }, clipboard = { hasClip }, history = { history })
                val side = ClipboardKeys.key(keys, free = layout.shortcut && buttons.isEmpty(), secure = { secure },
                    history = { history }, clipboard = { hasClip })
                val shown = buildList {
                    if (fresh != null) add("chip")
                    if (StripTool.Paste in buttons) add("Paste")
                    if (StripTool.Clipboard in buttons) add("Clipboard")
                    if (side != null) add(side.name)
                }
                val expected = when {
                    suggestions && !secure -> emptyList()
                    tools && history && offer && recent -> if (secure) listOf("chip", "Clipboard") else listOf("chip")
                    history -> listOf("Clipboard")
                    hasClip && (tools || keys) -> listOf("Paste")
                    keys && !tools && !secure -> listOf("Copy")
                    else -> emptyList()
                }
                assertEquals("history=$history tools=$tools keys=$keys offer=$offer secure=$secure " +
                    "clip=$hasClip recent=$recent suggestions=$suggestions", expected, shown)
            }
    }

    @Test fun onlyAnAvailablePasteShortcutChecksTheSystemClipboard() {
        val unused = { error("unexpected read") }
        assertNull(ClipboardKeys.key(true, false, unused, unused, unused))
        assertNull(ClipboardKeys.key(false, true, unused, { false }, unused))
        assertNull(ClipboardKeys.key(true, true, { true }, { false }, { false }))
        assertEquals(ClipKey.Paste, ClipboardKeys.key(true, true, { true }, { false }, { true }))
        assertEquals(ClipKey.Clipboard, ClipboardKeys.key(true, true, { true }, { true }, unused))
        assertEquals(ClipKey.Clipboard, ClipboardKeys.key(true, true, { false }, { true }, unused))
    }

    @Test fun copyTakesTheSelectionFirst() {
        var asked = 0
        assertEquals("word", ClipboardKeys.copied("word") { asked++; "the whole field" })
        assertEquals(0, asked)
    }

    @Test fun copyTakesTheWholeFieldWithNothingSelected() {
        assertEquals("the whole field", ClipboardKeys.copied(null) { "the whole field" })
        assertEquals("the whole field", ClipboardKeys.copied("") { "the whole field" })
    }

    @Test fun anEmptyFieldCopiesNothing() {
        assertNull(ClipboardKeys.copied(null) { "" })
        assertNull(ClipboardKeys.copied(null) { null })
    }
}
