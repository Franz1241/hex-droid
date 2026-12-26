package com.hex.droid.keyboard

import com.hex.droid.typing.Suggestion

/** A button the strip shows in its empty line (Labs › Keyboard › Keyboard tools), left to right. */
internal enum class StripTool { Emoji, Paste, Clipboard, Settings, Undo }

/** Which tools the strip shows when free. Emoji needs the letters page,
 * where the keys' own emoji key is. Clipboard history replaces Paste. Without history, Paste needs a clip.
 * Undo needs an autocorrection still to revert. The field, page and editor are asked only once the setting is on
 * and the strip is free, so off, nothing but the setting is read. */
internal object KeyboardTools {
    fun tools(enabled: Boolean, busy: Boolean, secure: () -> Boolean, emoji: () -> Boolean,
              canUndo: () -> Boolean, clipboard: () -> Boolean, history: () -> Boolean): List<StripTool> {
        if (!enabled || busy) return emptyList()
        val password = secure()
        val letters = emoji()
        val kept = history()
        val paste = !kept && clipboard()
        val undo = !password && canUndo()
        return StripTool.entries.filter {
            (it != StripTool.Emoji || letters) && (it != StripTool.Paste || paste) && (it != StripTool.Clipboard || kept) &&
                (it != StripTool.Undo || undo)
        }
    }

    /** Whether an empty field's line goes to the tools instead of the sentence starters it would
     * otherwise offer: the lab is on and the field has no text before the cursor or after it. The
     * text after the cursor is read only once the lab is on and nothing comes before. */
    fun showsInEmptyField(enabled: Boolean, before: String, after: () -> String?): Boolean =
        enabled && before.isEmpty() && after().isNullOrEmpty()
}

/** Back dismisses these readings. Redrawing the same slots (e.g. on a clipboard notification)
 * leaves them dismissed. A new field or cursor position starts a fresh context. */
internal class StripState {
    var slots: List<Suggestion?> = emptyList()
        private set
    var dismissed = false
        private set

    fun suggest(next: List<Suggestion?>) {
        if (slots != next) dismissed = false
        slots = next
    }
    fun back() { dismissed = true }
    fun contextChanged() { dismissed = false }

    enum class Row { Dictation, Menu, Note, Notice, Undo, Inline, Suggestions, Toolbar, Hint }
    enum class Hex { Normal, Small, Hidden }
    data class Layout(val row: Row, val hex: Hex, val back: Boolean, val shortcut: Boolean, val hexLeft: Boolean = false)

    fun layout(idle: Boolean = true, choosing: Boolean = false, note: Boolean = false, notice: Boolean = false,
               undo: Boolean = false, inline: Boolean = false, secure: Boolean = false, learns: Boolean = true,
               compact: Boolean = false, tools: Boolean = true, hint: Boolean = false,
               holdSpace: HoldSpace = HoldSpace.Languages, emojiDictates: Boolean = false, hexLeft: Boolean = false): Layout {
        val readings = !secure && (learns || compact) && slots.any { it != null }
        val row = when {
            !idle -> Row.Dictation
            choosing -> Row.Menu
            // A dictation note shares Undo and takes precedence over notices and autofill.
            // Once typing resumes it must not block suggestions for the rest of the field.
            note && (undo || !readings) -> Row.Note
            notice && !note -> Row.Notice
            undo -> Row.Undo
            inline && !note -> Row.Inline
            readings && !dismissed -> Row.Suggestions
            compact || hint && !secure && !dismissed -> Row.Hint
            tools || dismissed -> Row.Toolbar
            else -> Row.Hint
        }
        val back = row == Row.Suggestions && !compact
        val hex = when {
            secure && idle -> Hex.Hidden
            !back -> Hex.Normal
            holdSpace == HoldSpace.Dictation || emojiDictates -> Hex.Hidden
            else -> Hex.Small
        }
        return Layout(row, hex, back, !compact && (row == Row.Hint || row == Row.Undo || secure && row == Row.Toolbar), hexLeft)
    }
}
