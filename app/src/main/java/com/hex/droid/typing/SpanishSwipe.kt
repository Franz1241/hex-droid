package com.hex.droid.typing

import java.nio.ByteBuffer
import kotlin.math.sqrt

/** Search the mapped stems in es.derived without building the cross product with the endings.
 * A bit per sample says where the gesture passed each key. Read an ending backwards from the lift,
 * then a stem forwards from touch-down. The two must fit in order. Only build a spelling when
 * the quick shape score of the whole path is good enough to try a full alignment. */
internal class SpanishSwipe(private val rules: SpanishDerived, private val x: DoubleArray, private val y: DoubleArray,
                           private val start: DoubleArray, private val end: DoubleArray, private val length: Double,
                           private val key: IntArray, private val samplesX: DoubleArray, private val samplesY: DoubleArray) {
    private val visits = LongArray(x.size) { k ->
        var mask = 0L
        for (i in samplesX.indices) {
            val dx = samplesX[i] - x[k]; val dy = samplesY[i] - y[k]
            if (dx * dx + dy * dy <= 1.0) mask = mask or (1L shl i)
        }
        mask
    }
    private class Ending(val text: String, val keys: IntArray, val before: Long)
    private fun endings(options: Collection<String>): List<Ending> = options.mapNotNull { suffix ->
        val last = key[suffix.last().code]
        if (last < 0 || end[last] > EDGE) return@mapNotNull null
        val keys = IntArray(suffix.length) { key[suffix[it].code] }
        var before = -1L
        for (i in keys.indices.reversed()) {
            val k = keys[i]
            if (k < 0) return@mapNotNull null
            val found = visits[k] and before
            if (found == 0L) return@mapNotNull null
            before = java.lang.Long.highestOneBit(found) - 1
        }
        Ending(suffix, keys, before)
    }

    /** [quick] and [score] see the same keys, including any elision, with repeats run together.
     * The arrays below belong to this gesture only and are reused for every candidate. */
    fun search(quick: (IntArray, Int, Double) -> Double,
               score: (IntArray, Int, Double, SpanishDerived.Form, Double, Char) -> Unit) {
        val data = rules.data
        val letters = CharArray(64)
        val path = IntArray(64)
        val distances = DoubleArray(64)
        // Reject paths with keys in the right order but far from their expected
        // distance along the gesture before resampling or looking up a spelling.
        fun fits(n: Int, total: Double): Boolean {
            val scale = samplesX.lastIndex / total
            var error = 0.0
            for (i in 1 until n - 1) {
                val at = (distances[i] * scale + 0.5).toInt()
                val dx = x[path[i]] - samplesX[at]; val dy = y[path[i]] - samplesY[at]
                val d = dx * dx + dy * dy
                if (d > 4.0) return false
                error += d
            }
            return error < n
        }
        fun scan(group: Char, options: Collection<String>) {
            val matches = endings(options)
            if (matches.isEmpty()) return
            for (initial in INITIALS) {
                val first = key[initial.code]
                if (first < 0 || start[first] > EDGE) continue
                var at = firstRow(data, group, initial)
                while (at < data.limit() && data.get(at).toInt() == group.code && letter(data, at + 1) == initial) {
                    var pos = at + 1
                    var size = 0
                    while (data.get(pos).toInt() != 9) {
                        val c = letter(data, pos)
                        letters[size++] = c
                        pos += if (c.code < 128) 1 else 2
                    }
                    val kind = if (group == 'v') data.get(pos + 1).toInt().toChar().uppercaseChar() else group
                    while (data.get(pos++).toInt() != 10) Unit
                    at = pos

                    // The last s of -mos or d of -d can disappear before the pronoun.
                    val movable = kind == 'N' || kind == 'D' && size > 2
                    val prefix = if (movable) size - 1 else size
                    var after = -1L
                    var n = 0
                    var distance = 0.0
                    for (i in 0 until prefix) {
                        val k = key[letters[i].code]
                        if (n > 0 && k == path[n - 1]) continue
                        val found = if (k < 0) 0L else visits[k] and after
                        if (found == 0L) { after = 0L; break }
                        after = -java.lang.Long.lowestOneBit(found)
                        if (n > 0) distance += span(path[n - 1], k)
                        distances[n] = distance
                        path[n++] = k
                    }
                    if (after == 0L || distance > length * 1.35) continue
                    for (ending in matches) {
                        if (after and ending.before == 0L) continue
                        // A vosotros command takes os, not a singular reflexive te.
                        // Don't let e.g. ved + te compete with Italian vedete.
                        if (kind == 'D' && ending.text.startsWith("te")) continue
                        val drop = movable && if (kind == 'N') rules.dropsS(ending.text) else ending.text.startsWith("os")
                        var m = n
                        var total = distance
                        if (movable && !drop) {
                            val k = key[letters[prefix].code]
                            if (k < 0) continue
                            total += span(path[m - 1], k)
                            distances[m] = total
                            path[m++] = k
                        }
                        for (k in ending.keys) if (k != path[m - 1]) {
                            total += span(path[m - 1], k)
                            distances[m] = total
                            path[m++] = k
                        }
                        if (total < length * 0.75 || total > length * 1.35 || !fits(m, total)) continue
                        val fit = quick(path, m, total)
                        if (fit >= 42.0) continue
                        val word = String(letters, 0, if (drop) prefix else size) + ending.text
                        val form = if (group == 'd') {
                            if (!rules.diminutive(word)) continue
                            SpanishDerived.Form(word, 128)
                        } else rules.form(word) ?: continue
                        score(path, m, total, form, fit, kind)
                    }
                }
            }
        }
        scan('v', SpanishDerived.suffixes)
        scan('d', DIMINUTIVES)
        scan('m', ADVERB)
    }

    private fun span(a: Int, b: Int): Double {
        val dx = x[a] - x[b]; val dy = y[a] - y[b]
        return sqrt(dx * dx + dy * dy)
    }

    companion object {
        const val EDGE = 3.8
        const val INITIALS = "abcdefghijklmnopqrstuvwxyzñ"
        private val DIMINUTIVES = listOf("ito", "ita", "itos", "itas")
        private val ADVERB = listOf("mente")

        // Plain stem columns use ASCII, ñ or ü (UTF-8 C3 B1 / C3 BC).
        private fun letter(data: ByteBuffer, at: Int): Char {
            val b = data.get(at).toInt()
            return if (b >= 0) b.toChar() else (0xc0 or (data.get(at + 1).toInt() and 0x3f)).toChar()
        }

        /** Lower bound of the two-letter prefix in the sorted TSV. */
        private fun firstRow(data: ByteBuffer, group: Char, initial: Char): Int {
            var lo = 0; var hi = data.limit()
            while (lo < hi) {
                var at = (lo + hi) ushr 1
                while (at > lo && data.get(at - 1).toInt() != 10) at--
                val c = data.get(at).toInt()
                if (c < group.code || c == group.code && letter(data, at + 1) < initial) {
                    while (data.get(at++).toInt() != 10) Unit
                    lo = at
                } else hi = at
            }
            return lo
        }
    }
}
