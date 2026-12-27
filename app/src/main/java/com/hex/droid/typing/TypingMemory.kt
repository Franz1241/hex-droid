package com.hex.droid.typing

/** What typing teaches Hex besides the words in Android's personal dictionary, kept as lists the owner can read and
 * delete (Typing › What Hex has learned): the unknown spellings it has seen left as typed and is still counting, the
 * corrections turned down, and the words taken back out of the dictionary, which it never adds on its own again.
 * Pure text handling; [TypingPreferences] stores each list as one string. Nothing here ever comes from a password,
 * email, URL or incognito field: the keyboard reports nothing from them. */
internal object TypingMemory {
    /** A spelling no dictionary knows, left as typed [count] times. At [LEARN_AFTER] it joins the dictionary. */
    data class Seen(val language: String, val word: String, val count: Int)
    /** A correction undone [count] times; from [BLOCK_AFTER] it is no longer made. */
    data class Rejected(val language: String, val original: String, val replacement: String, val count: Int) {
        val blocked get() = count >= BLOCK_AFTER
    }

    /** Left as typed this many times, an unknown spelling is learned: once could be a typo nothing was close to. */
    const val LEARN_AFTER = 3
    const val BLOCK_AFTER = 2
    const val MAX_SEEN = 200
    const val MAX_REJECTED = 500
    const val MAX_FORGOTTEN = 500

    private fun storable(text: String) = text.isNotEmpty() && text.none { it == '\t' || it == '\n' || it == '\r' }

    fun seen(stored: String?): List<Seen> = stored.orEmpty().lineSequence().mapNotNull { line ->
        val parts = line.split('\t')
        val count = parts.getOrNull(2)?.toIntOrNull() ?: return@mapNotNull null
        if (parts.size != 3 || parts[1].isEmpty() || count < 1) null else Seen(parts[0], parts[1], count)
    }.toList()
    fun encodeSeen(list: List<Seen>) = list.joinToString("\n") { "${it.language}\t${it.word}\t${it.count}" }

    /** [list], oldest first, after [word] was left as typed once more in [language]: counted with its earlier sightings
     * whatever their capitals (the newest spelling is the one kept), moved to the end, the oldest dropped past
     * [MAX_SEEN]. The second value is its count now. */
    fun see(list: List<Seen>, language: String, word: String): Pair<List<Seen>, Int> {
        if (!storable(word) || !storable(language)) return list to 0
        val old = list.firstOrNull { it.language == language && it.word.equals(word, ignoreCase = true) }
        val entry = Seen(language, word, (old?.count ?: 0) + 1)
        return ((list - setOfNotNull(old)) + entry).takeLast(MAX_SEEN) to entry.count
    }
    fun unsee(list: List<Seen>, language: String?, word: String) =
        list.filterNot { (language == null || it.language == language) && it.word.equals(word, ignoreCase = true) }

    fun rejected(stored: String?): List<Rejected> = stored.orEmpty().lineSequence().mapNotNull { line ->
        val parts = line.split('\t')
        val count = parts.getOrNull(3)?.toIntOrNull() ?: return@mapNotNull null
        if (parts.size != 4 || parts[1].isEmpty() || parts[2].isEmpty() || count < 1) null
        else Rejected(parts[0], parts[1], parts[2], count)
    }.toList()
    fun encodeRejected(list: List<Rejected>) =
        list.joinToString("\n") { "${it.language}\t${it.original}\t${it.replacement}\t${it.count}" }

    /** A correction's two sides as they are compared: lowercase, a curly apostrophe as the straight one. */
    fun plain(text: String) = text.lowercase(java.util.Locale.ROOT).replace('\u2019', '\'')

    /** [list] after the correction of [original] into [replacement] was undone once more. */
    fun reject(list: List<Rejected>, language: String, original: String, replacement: String): List<Rejected> {
        val from = plain(original); val to = plain(replacement)
        if (!storable(from) || !storable(to) || !storable(language)) return list
        val old = list.firstOrNull { it.language == language && it.original == from && it.replacement == to }
        val entry = Rejected(language, from, to, ((old?.count ?: 0) + 1).coerceAtMost(BLOCK_AFTER))
        return ((list - setOfNotNull(old)) + entry).takeLast(MAX_REJECTED)
    }
    fun blocks(list: List<Rejected>, languages: Collection<String>, original: String, replacement: String): Boolean {
        val from = plain(original); val to = plain(replacement)
        return list.any { it.blocked && it.language in languages && it.original == from && it.replacement == to }
    }

    fun forgotten(stored: String?): List<String> = stored.orEmpty().lineSequence().filter { it.isNotEmpty() }.toList()
    fun forget(list: List<String>, word: String): List<String> {
        val lower = plain(word)
        return if (!storable(lower)) list else ((list - lower) + lower).takeLast(MAX_FORGOTTEN)
    }
}
