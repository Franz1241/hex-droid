package com.hex.droid.typing

import java.nio.ByteBuffer

/** The verb stems, feminine adjectives, diminutive stems and short held-accent completions in
 * es.derived (build-spanish-derived.py). Search the mapped rows only for matching endings.
 * The swipe reader can also search the same stems when a gesture fits an ending. */
internal class SpanishDerived(val data: ByteBuffer) {
    private val entries = Spellings(data)
    data class Form(val text: String, val cost: Int)

    fun diminutive(word: String): Boolean {
        val end = if (word.endsWith('s')) word.lastIndex else word.length
        if (end < 4 || word[end - 1] !in "ao" || !word.regionMatches(end - 3, "it", 0, 2)) return false
        val gender = entries.of("d" + word.substring(0, end - 3)) ?: return false
        return word[end - 1] in gender
    }

    /** The word spelled as typed or with its missing acute. A held accent must match exactly. */
    fun form(word: String): Form? {
        if (word.length < 4 || word.last() !in "aeos") return null
        if (word.endsWith("mente")) return adverb(word.dropLast(5))
        for (size in minOf(MAX_SUFFIX, word.length - 2) downTo 2) {
            val tail = word.takeLast(size)
            if (tail !in suffixes) continue
            return verb(word.dropLast(size), tail) ?: continue
        }
        return null
    }

    /** One attested choice as soon as a marked stem is recognizable. Otherwise wait for
     * the first letter of the suffix, then look only at possible splits of that suffix. */
    fun completions(prefix: String): List<String> {
        if (prefix.length < 3) return emptyList()
        val marked = prefix.any { it in ACUTE }
        if (marked) entries.of("p$prefix")?.let { return listOf(it) }
        if (!marked && prefix.length < 5) return emptyList()
        for (size in minOf(MAX_SUFFIX - 1, prefix.length - 2) downTo 1) {
            val tail = prefix.takeLast(size)
            if ("mente".startsWith(tail)) adverb(prefix.dropLast(size))?.let { return listOf(it.text) }
            val options = partial[tail] ?: continue
            val stem = prefix.dropLast(size)
            val choices = ArrayList<String>(2)
            for (suffix in options) {
                choices.add(verb(stem, suffix)?.text ?: continue)
                if (choices.size == 2) break
            }
            if (choices.isNotEmpty()) return choices
        }
        return emptyList()
    }

    private fun adverb(stem: String): Form? {
        val entry = entries.of("m" + plain(stem)) ?: return null
        val adjective = entry.substring(3)
        if (stem != adjective && stem.any { it in ACUTE }) return null
        return Form(adjective + "mente", entry.substring(0, 3).toInt())
    }

    private fun verb(stem: String, suffix: String): Form? {
        // Restore the letter lost before the first pronoun to find the conjugated form.
        val bare = plain(stem)
        val nosotros = bare.endsWith("mo") && dropsS(suffix)
        val vosotros = suffix.startsWith("os") && bare.last() in "aei"
        val base = when {
            nosotros -> bare + "s"
            vosotros -> bare + "d"
            else -> bare
        }
        val entry = entries.of("v$base") ?: return null
        val kind = entry[0].uppercaseChar()
        val double = suffix.length >= 4
        if (kind == 'N' && nosotros != dropsS(suffix)) return null
        if (kind == 'D' && base != "id" && vosotros != suffix.startsWith("os")) return null
        if (vosotros && (kind != 'D' || base == "id")) return null
        if (nosotros && kind != 'N') return null
        if (suffix == "se" && kind in "TND") return null
        if (entry[0].isLowerCase() && suffix.endsWithAnyDirectObject()) return null
        // The final letter encodes the stressed vowel's index. A single pronoun on a
        // final-stressed verb makes a llana (dele, hacerlo), except for hiatus (oírlo, salíos).
        val marked = entry[1] == '+' || double || vosotros && bare.endsWith('i')
        val written = if (marked) {
            val i = entry[5] - 'a'
            bare.replaceRange(i, i + 1, ACUTE[VOWELS.indexOf(bare[i])].toString())
        } else bare
        if (stem != bare && stem != written) return null
        return Form(written + suffix, entry.substring(2, 5).toInt() + if (double) 8 else 0)
    }

    private fun String.endsWithAnyDirectObject() = endsWith("lo") || endsWith("la") || endsWith("los") || endsWith("las")

    fun dropsS(suffix: String) = suffix.startsWith("nos") || suffix.startsWith("se") || suffix.startsWith("os")

    private fun plain(word: String): String {
        if (word.none { it in ACUTE }) return word
        return buildString {
            for (c in word) append(if (c in ACUTE) VOWELS[ACUTE.indexOf(c)] else c)
        }
    }

    companion object {
        private const val ACUTE = "áéíóú"
        private const val VOWELS = "aeiou"
        const val MAX_SUFFIX = 6
        private val first = listOf("me", "te", "se", "nos", "os")
        private val last = listOf("lo", "la", "le", "los", "las", "les")
        val suffixes = (first + listOf("le", "la", "lo", "les", "las", "los") + first.flatMap { a -> last.map { a + it } }).toSet()
        // Wait for the first letter of the next pronoun. Each partial suffix needs
        // at most one lookup per distinct clitic class, even on a missing stem.
        private val partial = suffixes.flatMap { word -> (1 until word.length).map { word.take(it) to word } }
            .filter { (prefix, word) -> prefix !in suffixes && (prefix.length > 2 || word.length <= 3) }
            .groupBy({ it.first }, { it.second })
    }
}
