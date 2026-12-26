package com.hex.droid.keyboard

import com.hex.droid.typing.Suggestion

/** Keeps a candidate under the same finger as the word grows (#3017). Only what was typed,
 * the fix and the emoji have fixed places. Reserve the middle for a possible fix by putting
 * the likeliest completion of an unknown word on the right. */
internal class SteadyStrip {
    private var shown: List<Suggestion?>? = null
    private var token = ""

    /** Another strip took the line (next words, a swipe's readings, nothing): the next word starts afresh. */
    fun forget() { shown = null; token = "" }

    /** [slots], in the typing model's order, for the word [token] being typed, as the strip shows them left
     * to right ([Suggestion.SLOTS], null for an empty slot). [typed] reserves the left slot for
     * a literal in fields where the keyboard offers corrections. */
    fun arrange(token: String, slots: List<Suggestion>, typed: Suggestion? = null): List<Suggestion?> {
        val last = shown
        val same = last != null && sameWord(this.token, token)
        // Only beside a word: an empty strip stays empty (the tools can show there), and an emoji alone stays alone.
        val placed = if (typed != null && slots.none { it.kind == Suggestion.Kind.Typed } &&
            slots.any { it.kind != Suggestion.Kind.Emoji }) withTyped(typed, slots)
            else Suggestion.place(slots)
        val out = if (same) keep(last.orEmpty(), placed) else placed
        shown = out; this.token = token
        return out
    }

    private companion object {
        val FIXED = setOf(Suggestion.Kind.Typed, Suggestion.Kind.Fix, Suggestion.Kind.Emoji)

        /** The same word, a letter typed or deleted since: one is the start of the other. */
        fun sameWord(a: String, b: String) = a.isNotEmpty() && b.isNotEmpty() &&
            (a.startsWith(b, ignoreCase = true) || b.startsWith(a, ignoreCase = true))

        /** An unknown word: what was typed on the left and the likeliest completion on the right, where a fix
         * won't take it; the next one waits in the middle a fix comes to. With an emoji in the last slot, the
         * likeliest completion has only the middle. */
        fun withTyped(typed: Suggestion, slots: List<Suggestion>): List<Suggestion?> {
            val emoji = slots.firstOrNull { it.kind == Suggestion.Kind.Emoji }
            val words = slots.filter { it.kind != Suggestion.Kind.Emoji }
            return if (emoji != null) listOf(typed, words.getOrNull(0), emoji)
            else listOf(typed, words.getOrNull(1), words.getOrNull(0))
        }

        /** [next] with each word that [last] showed back in its slot, unless what was typed, the fix or the
         * emoji now has it. The rest take their own place if it is free, else the first free one, likeliest first. */
        fun keep(last: List<Suggestion?>, next: List<Suggestion?>): List<Suggestion?> {
            val out = arrayOfNulls<Suggestion>(Suggestion.SLOTS)
            for (i in out.indices) next.getOrNull(i)?.takeIf { it.kind in FIXED }?.let { out[i] = it }
            // Without what was typed the likeliest word is in the middle and the next on the left (Suggestion.place).
            val order = if (next.any { it?.kind == Suggestion.Kind.Typed }) listOf(0, 1, 2) else listOf(1, 0, 2)
            val moved = ArrayList<Pair<Int, Suggestion>>()
            for (i in order) {
                val s = next.getOrNull(i)?.takeIf { it.kind !in FIXED } ?: continue
                val was = last.indexOfFirst { it != null && it.kind != Suggestion.Kind.Typed &&
                    it.kind != Suggestion.Kind.Emoji && it.text.equals(s.text, ignoreCase = true) }
                if (was in out.indices && out[was] == null) out[was] = s else moved.add(i to s)
            }
            for ((i, s) in moved) {
                val at = if (out[i] == null) i else out.indices.firstOrNull { out[it] == null } ?: continue
                out[at] = s
            }
            return out.toList()
        }
    }
}
