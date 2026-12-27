package com.hex.droid.typing

import android.content.Context
import java.io.File

/** Typing › Put words I use first: how often you commit each word, and each word after another, counted on this phone
 * so the strip can offer your usual words ahead of the books' ([TypingWord.suggestions], [TypingWord.predictions]).
 * It only reorders what the strip offers: no correction is decided by it. Only words a dictionary knows are counted,
 * in lowercase, and nothing from a password, email, URL or incognito field (the keyboard reports nothing there).
 * Typing › What Hex has learned shows the counts and removes them. */
internal class WordUse {
    private class Count(var count: Int, var last: Int)
    private val words = HashMap<String, Count>()
    private val pairs = HashMap<String, HashMap<String, Count>>()
    private var pairCount = 0
    private var tick = 0
    /** Something was counted or removed since [encode] last ran. */
    @Volatile var changed = false; private set

    /** [word] was committed, after [previous] when one word and a space came right before it. */
    @Synchronized fun used(word: String, previous: String? = null) {
        val w = key(word) ?: return
        tick++
        bump(words, w)
        if (words.size > MAX_WORDS) trim(words, MAX_WORDS * 9 / 10)
        val p = previous?.let(::key)
        if (p != null) {
            val row = pairs.getOrPut(p) { HashMap() }
            if (w !in row) pairCount++
            bump(row, w)
            if (pairCount > MAX_PAIRS) trimPairs()
        }
        changed = true
    }
    private fun bump(map: HashMap<String, Count>, word: String) {
        val c = map.getOrPut(word) { Count(0, tick) }
        c.count = minOf(c.count + 1, MAX_COUNT); c.last = tick
    }
    // The least used go first, the longest unused among them.
    private fun trim(map: HashMap<String, Count>, keep: Int) {
        val drop = map.entries.sortedWith(compareBy({ it.value.count }, { it.value.last })).take(map.size - keep).map { it.key }
        for (word in drop) map.remove(word)
    }
    private fun trimPairs() {
        val all = pairs.flatMap { (p, row) -> row.map { Triple(p, it.key, it.value) } }
            .sortedWith(compareBy({ it.third.count }, { it.third.last }))
        for ((p, w, _) in all.take(pairCount - MAX_PAIRS * 9 / 10)) {
            pairs[p]?.let { row -> row.remove(w); if (row.isEmpty()) pairs.remove(p) }
            pairCount--
        }
    }

    /** Your most used words that start with [prefix] and are longer, used at least [MIN_WORD] times, most used first. */
    @Synchronized fun completions(prefix: String, limit: Int): List<String> {
        if (prefix.isEmpty() || words.isEmpty()) return emptyList()
        return words.entries.filter { it.value.count >= MIN_WORD && it.key.length > prefix.length && it.key.startsWith(prefix) }
            .sortedWith(order).take(limit).map { it.key }
    }
    /** The words you most often type after [previous], at least [MIN_PAIR] times each, most used first. */
    @Synchronized fun next(previous: String, limit: Int): List<String> {
        val row = pairs[previous.lowercase()] ?: return emptyList()
        return row.entries.filter { it.value.count >= MIN_PAIR }.sortedWith(order).take(limit).map { it.key }
    }
    /** Your most used words with their counts, for the page that shows them. */
    @Synchronized fun top(limit: Int): List<Pair<String, Int>> =
        words.entries.filter { it.value.count >= MIN_WORD }.sortedWith(order).take(limit).map { it.key to it.value.count }
    @get:Synchronized val size get() = words.size

    /** [word] is forgotten, with every pair it is part of. */
    @Synchronized fun forget(word: String) {
        val w = word.lowercase()
        words.remove(w)
        pairs.remove(w)?.let { pairCount -= it.size }
        val emptied = ArrayList<String>()
        for ((p, row) in pairs) if (row.remove(w) != null) { pairCount--; if (row.isEmpty()) emptied.add(p) }
        for (p in emptied) pairs.remove(p)
        changed = true
    }
    @Synchronized fun clear() { words.clear(); pairs.clear(); pairCount = 0; changed = true }

    @Synchronized fun encode(): String = buildString {
        changed = false
        for ((w, c) in words) append("w\t").append(w).append('\t').append(c.count).append('\t').append(c.last).append('\n')
        for ((p, row) in pairs) for ((w, c) in row)
            append("p\t").append(p).append('\t').append(w).append('\t').append(c.count).append('\t').append(c.last).append('\n')
    }
    @Synchronized fun decode(text: String) {
        words.clear(); pairs.clear(); pairCount = 0; tick = 0
        for (line in text.lineSequence()) {
            val f = line.split('\t')
            val count = f.getOrNull(f.size - 2)?.toIntOrNull() ?: continue
            val last = f.last().toIntOrNull() ?: continue
            if (count < 1) continue
            when {
                f.size == 4 && f[0] == "w" && key(f[1]) == f[1] -> words[f[1]] = Count(minOf(count, MAX_COUNT), last)
                f.size == 5 && f[0] == "p" && key(f[1]) == f[1] && key(f[2]) == f[2] -> {
                    if (pairs.getOrPut(f[1]) { HashMap() }.put(f[2], Count(minOf(count, MAX_COUNT), last)) == null) pairCount++
                }
                else -> continue
            }
            tick = maxOf(tick, last)
        }
        changed = false
    }

    /** The word just committed, the one before it, and a mark of where it ends. */
    data class Last(val word: String, val previous: String?, val anchor: String)

    companion object {
        const val MIN_WORD = 3
        const val MIN_PAIR = 2
        const val MAX_WORDS = 2000
        const val MAX_PAIRS = 3000
        const val MAX_COUNT = 100_000
        private val order = compareByDescending<Map.Entry<String, Count>> { it.value.count }
            .thenBy { it.key.length }.thenBy { it.key }

        private fun letter(c: Char) = c.isLetter() || c == '\''
        /** A word as it is counted: lowercase, 2 to 32 letters and apostrophes, starting and ending with a letter. */
        fun key(word: String): String? {
            val w = word.replace('\u2019', '\'').lowercase()
            return w.takeIf { it.length in 2..TypingWord.MAX_LENGTH && it.all(::letter) && it.first().isLetter() && it.last().isLetter() }
        }

        /** The word that ends [before] (the text before the cursor, whatever marks and spaces follow the word), with
         * the word one space before it, if any; null when no word ends there or it is part of a handle, path or number. */
        fun last(before: String): Last? {
            val text = before.replace('\u2019', '\'')
            var end = text.length
            while (end > 0 && !letter(text[end - 1]) && !text[end - 1].isDigit()) end--
            var start = end
            while (start > 0 && letter(text[start - 1])) start--
            if (start == end) return null
            if (start > 0 && (text[start - 1].isDigit() || text[start - 1] in "@/.#_-:")) return null
            val word = key(text.substring(start, end)) ?: return null
            var previous: String? = null
            if (start >= 2 && text[start - 1] == ' ') {
                var s = start - 1
                while (s > 0 && letter(text[s - 1])) s--
                if (s < start - 1 && (s == 0 || text[s - 1].isWhitespace())) previous = key(text.substring(s, start - 1))
            }
            return Last(word, previous, text.substring(maxOf(0, end - 48), end))
        }
    }
}

/** [WordUse] kept in this app's private files (`word-use.tsv`), one for the process: the keyboard counts into it and
 * the settings page reads and clears it. It is not part of the settings export. */
internal object WordUseStore {
    private const val FILE = "word-use.tsv"
    private var loaded: WordUse? = null

    @Synchronized fun get(context: Context): WordUse = loaded ?: WordUse().also { use ->
        try { File(context.filesDir, FILE).takeIf { it.isFile }?.let { use.decode(it.readText()) } } catch (_: java.io.IOException) {}
        loaded = use
    }
    /** Writes the counts if they changed. Call off the main thread. */
    @Synchronized fun save(context: Context) {
        val use = loaded?.takeIf { it.changed } ?: return
        try {
            val file = File(context.filesDir, FILE)
            val temp = File(context.filesDir, "$FILE.tmp")
            temp.writeText(use.encode())
            if (!temp.renameTo(file)) temp.delete()
        } catch (_: java.io.IOException) {}
    }
}
