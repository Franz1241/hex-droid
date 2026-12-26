package com.hex.droid.keyboard

/** The single clipboard shortcut beside the Hex key. */
internal enum class ClipKey { Copy, Paste, Clipboard }

internal object ClipboardKeys {
    /** Clipboard history supplies its own shortcut. With history off, Clipboard keys supplies Paste if possible
     * or Copy otherwise. A password field can paste, but cannot supply the text of a copy. */
    fun key(enabled: Boolean, free: Boolean, secure: () -> Boolean, history: () -> Boolean, clipboard: () -> Boolean): ClipKey? {
        if (!free) return null
        val kept = history()
        if (!enabled && !kept) return null
        return when {
            kept -> ClipKey.Clipboard
            clipboard() -> ClipKey.Paste
            secure() -> null
            else -> ClipKey.Copy
        }
    }

    /** What Copy puts on the clipboard: the selection, or the whole field when nothing is selected ([whole] is read
     * only then); null when there is nothing to copy. */
    fun copied(selected: CharSequence?, whole: () -> CharSequence?): String? =
        selected?.takeIf { it.isNotEmpty() }?.toString() ?: whole()?.takeIf { it.isNotEmpty() }?.toString()
}
