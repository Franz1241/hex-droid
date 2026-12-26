package com.hex.droid.typing

import com.hex.droid.typing.SpatialDecoder.Tap

/** A bounded edit walk of HXTM's sorted prefix ranges. Unlike the spatial beam, a bad first tap
 * cannot evict the right prefix. With no edits left only the exact suffix (and its accents) is
 * visited. No dictionary copy, strings or partial paths are built on the way down. */
internal class TapEdits(private val model: TypingModel) {
    // A base key can write its accented letters. An explicitly typed ñ still reads as ñ.
    private val variants = Array(model.alphabet + 1) { key ->
        (1..model.alphabet).filter { c -> model.spells(c) && (c == key || model.bases[c] == key) }.toIntArray()
    }

    fun search(typed: String, taps: List<Tap>, previous: Int, swears: Boolean, found: (Int, Double) -> Unit) {
        val letters = IntArray(typed.length) { model.code(typed[it]) }
        val context = model.neverSuggest.restrictedContext(previous)
        val edits = if (letters.size >= 8) 2 else 1
        // A single wrong letter carries less evidence in a short word. Keep the ordering of
        // distant keys, but bound their penalty, unlike the Gaussian for ordinary neighbouring taps.
        val penalty = (8 - letters.size).coerceAtLeast(-3) * 0.6
        fun walk(lo: Int, hi: Int, depth: Int, at: Int, left: Int, cost: Double) {
            if (at == letters.size && model.length(lo) == depth && model.writes(lo) &&
                !model.neverSuggest.blocks(lo, swears, context)) {
                // An extra edit needs additional evidence, even for a frequent word.
                found(lo, if (edits - left == 2) cost + 2.0 else cost)
            }
            if (left == 0) {
                if (at == letters.size) return
                for (c in variants[letters[at]]) {
                    val child = model.child(lo, hi, depth, c)
                    if (child != 0L) walk((child ushr 32).toInt(), child.toInt(), depth + 1, at + 1, 0, cost + taps[at].cost[c])
                }
                return
            }
            if (at < letters.size && !taps[at].held) {
                // One extra tap, including a repeat.
                walk(lo, hi, depth, at + 1, left - 1, cost + SpatialDecoder.EDIT_COST + penalty)
                if (at + 1 < letters.size && !taps[at + 1].held && letters[at] != letters[at + 1]) {
                    for (a in variants[letters[at + 1]]) {
                        val first = model.child(lo, hi, depth, a)
                        if (first == 0L) continue
                        for (b in variants[letters[at]]) {
                            val second = model.child((first ushr 32).toInt(), first.toInt(), depth + 1, b)
                            if (second != 0L) walk((second ushr 32).toInt(), second.toInt(), depth + 2, at + 2,
                                left - 1, cost + 5.0 + taps[at + 1].cost[a] + taps[at].cost[b])
                        }
                    }
                }
            }
            // Only edges that exist. The first word can be the prefix itself.
            var start = if (model.length(lo) == depth) lo + 1 else lo
            while (start < hi) {
                val c = model.byte(start, depth)
                val end = model.bound(start + 1, hi, depth, c + 1)
                if (model.spells(c)) {
                    // One missing letter.
                    walk(start, end, depth + 1, at, left - 1, cost + SpatialDecoder.EDIT_COST + penalty)
                    if (at < letters.size && c != model.apostrophe) {
                        val distance = taps[at].cost[c]
                        if (c == letters[at] || model.bases[c] == letters[at])
                            walk(start, end, depth + 1, at + 1, left, cost + distance)
                        else if (distance.isFinite()) {
                            val slip = 5.5 + 2.0 * distance / (distance + 75.0) + penalty
                            walk(start, end, depth + 1, at + 1, left - 1, cost + minOf(distance, slip))
                        }
                    }
                }
                start = end
            }
        }
        walk(0, model.size, 0, 0, edits, 0.0)
    }
}
