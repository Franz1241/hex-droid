package com.hex.droid.keyboard

/** Offer what I just copied: the item copied in the last 2 minutes, as a chip in the strip's
 * empty line where Keyboard tools would show. It reads only what Clipboard history already kept, never the clipboard, so
 * every copy Clipboard history skips (sensitive, Hex's own, a password or no-learning field) is never offered. */
internal object JustCopied {
    /** How long after its copy a clip is offered. */
    const val FRESH_MS = 2 * 60 * 1000L

    /** The newest kept item when it was copied in the last [FRESH_MS] before [now], and after [offered], the newest copy
     * already tapped, dismissed or typed past: each copy is offered once. A clock set back offers nothing, and neither
     * does an older clip in place of one that was already used. */
    fun fresh(items: List<CopiedClip>, now: Long, offered: Long): CopiedClip? =
        items.maxByOrNull { it.copiedAt }?.takeIf { it.copiedAt > offered && now - it.copiedAt in 0 until FRESH_MS }

    /** Whether the strip offers a copy now: the lab, Clipboard history and Keyboard tools on, the strip free for the
     * tools ([busy] false). The field and the kept clips are read only once all of that holds,
     * so with the lab off nothing but the settings is read. */
    fun offer(enabled: Boolean, history: Boolean, tools: Boolean, busy: Boolean, secure: () -> Boolean,
              fresh: () -> CopiedClip?): CopiedClip? =
        if (!enabled || !history || !tools || busy) null else fresh()?.takeIf { ClipboardRules.canPaste(it, secure()) }

    /** Null means the generic Paste label, including for accessibility. */
    fun preview(clip: CopiedClip, secure: Boolean): String? =
        if (secure || clip.image != null) null else ClipboardRules.preview(clip.text).lineSequence().first()
}
