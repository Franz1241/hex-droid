package com.hex.droid.typing

import android.content.res.AssetManager
import java.io.File
import java.io.FileInputStream
import java.io.Reader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.concurrent.ConcurrentHashMap

/** HXTM v3: sorted letter-code spellings, quantized unigram costs and CSR bigram rows.
 * All large tables stay in the read-only file mapping, including when mapped inside the APK. */
internal class TypingModel private constructor(private val data: ByteBuffer, val language: String,
                                              private val validWords: ByteBuffer?, list: Reader,
                                              val capitals: Capitals? = null, val spellings: Spellings? = null,
                                              private val shares: LanguageShares? = null,
                                              val spanish: SpanishDerived? = null) : Lexicon {
    /** Whether the model writes [code]: its own language, or one of those chosen for the Automatic model. */
    fun speaks(code: String) = code == language || code in languages
    /** Whether this is the Automatic model, of several languages at once. */
    val automatic get() = shares != null
    /** The languages it writes, the main ones first. */
    val languages = languagesOf(language)
    /** The languages past the two main ones: words of theirs are known, and read as theirs once the text is. */
    val guests: List<String> = if (shares == null) emptyList() else languages.drop(LanguageShares.MAIN)
    /** Which of the Automatic model's languages [before], the text before a word, leans to ([LanguageLean]). */
    fun lean(before: String) = shares?.lean(this, before) ?: LanguageLean.NONE
    /** The lean before any text. */
    val base get() = shares?.base ?: LanguageLean.NONE
    /** Only offer new Spanish readings in Spanish text or with Spanish as a main language
     * before any evidence. Exact spellings count as known whenever Spanish is enabled. */
    fun spanishFor(lean: LanguageLean) = spanish?.takeIf {
        !automatic || lean.reads("es") || lean == base && "es" !in guests
    }
    /** Whether a language the model writes has [word]: always, but in the Automatic model of languages left out. */
    fun writes(word: Int) = shares?.writes(word) ?: true
    fun plausible(spelling: String): Boolean {
        val languages = shares ?: return false
        if (spelling.all { it in 'a'..'z' || it == 'ñ' }) return languages.plausible(spelling)
        return languages.plausible(buildString {
            for (c in spelling) append(if (c == 'ñ') c else character(bases[code(c)]))
        })
    }
    /** The language [word] is after text leaning [lean]; the model's own when it has one. */
    fun languageOf(word: Int, lean: LanguageLean): String? = if (shares == null) language else shares.language(word, lean)
    /** Whether the model has [word] as a word of [code], one of the languages it writes. */
    fun has(word: String, code: String): Boolean {
        val i = index(word)
        return i >= 0 && speaks(code) && (shares == null || shares.has(i, code))
    }
    /** -ln P(word) in [code], one of the Automatic model's languages, by its own books: null when they don't have it. */
    fun wordCost(word: String, code: String): Double? {
        val column = shares?.languages?.indexOf(code) ?: return null
        val at = index(word)
        val share = if (at < 0) 0 else shares.percentShare(at, column)
        return if (share > 0) unigramCost(at) - kotlin.math.ln(share / 255.0)
            else validText(word)?.let { tagged(it, column) }?.takeIf { it in 0 until UNCOUNTED }?.let { it * 0.125 }
    }
    /** The percent of [word]'s uses that have a capital, or -1 when the capitals list doesn't have it. The Automatic model
     * weighs each language's by [lean]: "julio" is a name in English and a month in Spanish. */
    fun capitalPercent(word: String, lean: LanguageLean = base): Int {
        if (shares == null || capitals == null) return capitals?.percent(word) ?: -1
        val listed = capitals.entry(word) ?: return -1
        val at = index(word)
        var total = 0.0; var capital = 0.0; var most = -1
        val entries = if (at < 0) validText(word) else null
        for (code in languages) {
            val column = shares.languages.indexOf(code)
            val percent = tagged(listed, column)
            if (at >= 0) {
                val share = lean.of(column) * shares.percentShare(at, column)
                total += share; capital += share * (if (percent >= 0) percent else UNLISTED_CAPITAL)
            } else if (percent >= 0) most = maxOf(most, percent)
            // A name outside the model, unless another language knows it as an ordinary word.
            else if (entries != null && tagged(entries, column) != -1) return -1
        }
        val percent = if (at < 0) most else Math.round(capital / total).toInt()
        return if (percent >= 50) percent else -1
    }
    /** [word]'s own spelling ("ChatGPT"), when it is English's here. */
    fun ownSpelling(word: String, lean: LanguageLean = base): String? {
        val own = spellings?.of(word) ?: return null
        if (shares == null) return own
        val at = index(word)
        return own.takeIf { at < 0 || languageOf(at, lean) == "en" || capitalPercent(word, lean) >= 95 }
    }
    private fun u8(pos: Int) = data.get(pos).toInt() and 255
    private fun int(pos: Int) = data.getInt(pos)
    val words = int(8)
    val pairs = int(12)
    private val blobBytes = int(16)
    val alphabet = int(20)
    private val chars = CharArray(alphabet + 1)
    val bases = IntArray(alphabet + 1)
    private val codes = HashMap<Char, Int>()
    private val starts = 28 + 8 * alphabet
    private val uni = starts + 4 * (words + 1)
    private val rows = (uni + words + 3) and -4
    private val seconds = rows + 4 * (words + 1)
    private val bi = seconds + 4 * pairs
    private val blob = bi + pairs
    val apostrophe get() = code('\'')
    fun code(c: Char) = codes[c] ?: 0
    fun character(code: Int) = chars[code]
    init {
        require(int(0) == 0x4d545848 && int(4) == 3 && words in 1..SECOND && pairs in 0..2000000 &&
            blobBytes > 0 && blob.toLong() + blobBytes == data.limit().toLong())
        val lang = (24..27).map { u8(it) }.filter { it != 0 }.map { it.toChar() }.joinToString("")
        require(lang == language.substringBefore(':') && int(starts) == 0 && int(starts + 4 * words) == blobBytes &&
            int(rows) == 0 && int(rows + 4 * words) == pairs)
        for (i in 0 until alphabet) {
            val p = 28 + i * 8
            val code = u8(p + 4)
            require(code in 1..alphabet && u8(p + 5) in 1..alphabet && int(p) in 1..65535)
            chars[code] = int(p).toChar(); codes[chars[code]] = code; bases[code] = u8(p + 5)
        }
    }
    init {
        // A letter only languages left out write is no letter here.
        if (shares != null) for (code in 1..alphabet) if (chars[code] !in shares.letters) codes.remove(chars[code])
    }
    /** Whether letter [code] is one the model's languages write. */
    fun spells(code: Int) = shares == null || codes.containsKey(chars[code])
    private fun start(word: Int) = int(starts + 4 * word)
    override val size get() = words
    override fun length(word: Int) = start(word + 1) - start(word)
    fun byte(word: Int, depth: Int): Int {
        val pos = start(word) + depth
        return if (pos < start(word + 1)) u8(blob + pos) else -1
    }
    fun text(word: Int): String = buildString {
        for (at in start(word) until start(word + 1)) append(chars[u8(blob + at)])
    }
    fun frequencyCost(word: Int) = u8(uni + word)
    /** -ln P(word), in nats. */
    fun unigramCost(word: Int) = frequencyCost(word) * 0.125
    /** -ln P(word | prev) from the stored pair, in nats, or -1 when the model, or no language it writes, has such a pair. */
    fun pairCost(prev: Int, word: Int): Double = pair(prev, word).let { if (it >= 0) u8(bi + it) * 0.125 else -1.0 }
    // The word a stored pair's slot goes on to, and in the Automatic model the languages that have the pair, a bit each.
    private fun second(slot: Int) = int(seconds + 4 * slot) and SECOND
    private fun owners(slot: Int) = int(seconds + 4 * slot) ushr SECOND_BITS
    /** The word's letter codes into [out], at most its size; returns how many there are. Reads the mapping only. */
    fun codes(word: Int, out: IntArray): Int {
        val from = start(word); val n = minOf(start(word + 1) - from, out.size)
        for (i in 0 until n) out[i] = u8(blob + from + i)
        return n
    }
    /** -ln P(word | prev), in nats: the stored pair, or the word alone at the backoff's cost. In the Automatic model
     * [lean] weighs both by the languages the text before is in, and a word of none of them costs infinitely. */
    fun languageCost(prev: Int, word: Int, lean: LanguageLean = base): Double {
        var backoff = 0.92 + frequencyCost(word) * 0.125
        if (shares != null) backoff += shares.cost(word, lean)
        val pair = pair(prev, word)
        val cost = if (pair < 0) backoff else minOf(backoff, if (shares == null) u8(bi + pair) * 0.125 else leaned(prev, pair, lean))
        // Whole steps, as a model of one language's costs are: "está" two nats likelier than "esta" is two in the mix too.
        return if (shares == null || !cost.isFinite()) cost else Math.round(cost * STEPS) / STEPS
    }
    // What the stored pair in [slot] costs in the mix of languages [lean] says.
    private fun leaned(prev: Int, slot: Int, lean: LanguageLean): Double {
        val word = second(slot)
        return shares!!.pairCost(prev, word, lean, frequency[u8(bi + slot)], owners(slot), frequency[u8(uni + word)])
    }
    // The stored pair's slot, or -1.
    private fun pair(prev: Int, word: Int): Int {
        if (prev < 0) return -1
        var a = int(rows + 4 * prev); val end = int(rows + 4 * (prev + 1)); var b = end
        while (a < b) {
            val m = (a + b) ushr 1
            if (second(m) < word) a = m + 1 else b = m
        }
        return if (a < end && second(a) == word && (shares == null || shares.any(owners(a)))) a else -1
    }
    /** -ln P(word | previous) with the unigram backoff, or null when the model lacks the word. */
    fun cost(word: String, previous: String?, lean: LanguageLean = base): Double? {
        val w = index(word)
        return if (w < 0) null else languageCost(previous?.let(::index) ?: -1, w, lean)
    }
    fun hasPair(first: String, second: String): Boolean {
        val a = index(first); val b = index(second)
        return a >= 0 && b >= 0 && pair(a, b) >= 0
    }
    fun bound(lo: Int, hi: Int, depth: Int, target: Int): Int {
        var a = lo; var b = hi
        while (a < b) {
            val m = (a + b) ushr 1
            if (byte(m, depth) < target) a = m + 1 else b = m
        }
        return a
    }
    // Binary-search the mapped lexicon. Only the first three levels of boundaries are cached;
    // there is no in-memory copy of the word list.
    private val shallow = ConcurrentHashMap<Int, IntArray>()
    override fun child(lo: Int, hi: Int, depth: Int, c: Int): Long {
        val a: Int; val b: Int
        if (hi - lo == 1) return if (byte(lo, depth) == c) (lo.toLong() shl 32) or hi.toLong() else 0
        if (depth < 3 && hi - lo > 8) {
            val bounds = shallow.getOrPut(lo * 3 + depth) {
                val result = IntArray(alphabet + 2)
                var at = lo
                for (i in 1..alphabet + 1) { at = bound(at, hi, depth, i); result[i] = at }
                result
            }
            a = bounds[c]; b = bounds[c + 1]
        } else {
            a = bound(lo, hi, depth, c)
            if (a == hi || byte(a, depth) != c) return 0
            b = bound(a + 1, hi, depth, c + 1)
        }
        return if (a < b) (a.toLong() shl 32) or b.toLong() else 0
    }
    val neverSuggest = NeverSuggest(this, list)
    fun context(spelling: String) = neverSuggest.context(spelling, index(spelling))
    /** The three likeliest allowed words after `previous`; [fill] tops a short list up with the
     * commonest words. */
    fun nextWords(previous: Int, swears: Boolean, fill: Boolean = true, lean: LanguageLean = base): List<String> {
        if (previous < 0) return completions("", swears, previous, lean).map { text(it) }
        val best = ArrayList<Int>(4)
        val leaned = if (shares == null) null else HashMap<Int, Double>()
        for (at in int(rows + 4 * previous) until int(rows + 4 * (previous + 1))) {
            if (neverSuggest.blocks(second(at), swears, previous)) continue
            if (leaned != null) {
                if (!shares!!.any(owners(at))) continue
                val cost = leaned(previous, at, lean)
                val i = best.indexOfFirst { leaned.getValue(it) > cost }
                if (i >= 0) best.add(i, at) else if (best.size < 3) best.add(at) else continue
                leaned[at] = cost
                if (best.size > 3) best.removeAt(3)
                continue
            }
            val cost = u8(bi + at)
            val i = best.indexOfFirst { u8(bi + it) > cost }
            if (i >= 0) best.add(i, at) else if (best.size < 3) best.add(at)
            if (best.size > 3) best.removeAt(3)
        }
        val result = best.mapTo(ArrayList()) { text(second(it)) }
        if (fill && result.size < 3) for (i in completions("", swears, previous, lean)) { val w = text(i); if (w !in result) result.add(w); if (result.size == 3) break }
        return result
    }
    /** The two likeliest words that complete a 1–3 letter `prefix` after `previous` (a word index, or
     * -1), by the word pairs with the unigram backoff, at most 8 letters longer (iOS
     * TypingDecoderModel.completions(of:after:), #2125). Walks only the prefix's range and the previous
     * word's pair row, which share their sort order. */
    fun completionsAfter(prefix: String, previous: Int, swears: Boolean, lean: LanguageLean = base): IntArray {
        if (prefix.length !in 1..3) return IntArray(0)
        val r = range(prefix)
        if (r == 0L) return IntArray(0)
        val lo = (r ushr 32).toInt(); val hi = r.toInt()
        var link = 0; var end = 0
        if (previous >= 0) {
            link = int(rows + 4 * previous); end = int(rows + 4 * (previous + 1))
            var upper = end
            while (link < upper) {
                val mid = (link + upper) ushr 1
                if (second(mid) < lo) link = mid + 1 else upper = mid
            }
        }
        val context = neverSuggest.restrictedContext(previous)
        val best = IntArray(2) { -1 }; val ranks = IntArray(2) { Int.MAX_VALUE }
        var next = if (link < end) second(link) else hi
        for (i in lo until hi) {
            var unigram = u8(uni + i)
            // What a word costs alone is the least it costs in a mix of languages: most never get further.
            if (i != next && (unigram + 7) * 256 >= ranks[1]) continue
            if (shares != null && !shares.writes(i)) {
                if (i == next) { link++; next = if (link < end) second(link) else hi }
                continue
            }
            if (shares != null) unigram = eighths(unigram * 0.125 + shares.cost(i, lean))
            var cost = unigram + 7 // 0.92 nats of unigram backoff, in eighths of a nat.
            if (i == next) {
                cost = minOf(cost, if (shares == null) u8(bi + link) else eighths(leaned(previous, link, lean)))
                link++
                next = if (link < end) second(link) else hi
            }
            val rank = cost * 256 + unigram
            if (rank >= ranks[1] || length(i) !in (prefix.length + 1)..(prefix.length + 8)) continue
            if (neverSuggest.blocks(i, swears, context)) continue
            if (rank < ranks[0]) { best[1] = best[0]; ranks[1] = ranks[0]; best[0] = i; ranks[0] = rank }
            else { best[1] = i; ranks[1] = rank }
        }
        return best.filter { it >= 0 }.toIntArray()
    }
    // exp(-cost) for each stored cost byte (cost = byte / 8 nats).
    private val frequency = DoubleArray(256) { kotlin.math.exp(-it / 8.0) }
    @Volatile private var wordStart: DoubleArray? = null
    @Volatile private var lastContinuation: Pair<String, DoubleArray?>? = null
    /** How much of the word list's frequency goes on from `prefix` with each letter, by letter code
     * (iOS TypingDecoderModel.continuations): null when no word starts with it, or every one ends
     * there. The word start's, the costliest (every word), and the last prefix's are kept. */
    fun continuations(prefix: String): DoubleArray? {
        if (prefix.isEmpty()) wordStart?.let { return it }
        lastContinuation?.let { if (it.first == prefix) return it.second }
        val r = range(prefix)
        val mass = if (r == 0L) null else {
            val depth = prefix.length
            val out = DoubleArray(alphabet + 1)
            var any = false
            for (i in (r ushr 32).toInt() until r.toInt()) {
                val code = byte(i, depth)
                if (code <= 0 || code == apostrophe) continue
                out[code] += frequency[u8(uni + i)] * (shares?.mass(i) ?: 1.0)
                any = true
            }
            out.takeIf { any }
        }
        if (prefix.isEmpty()) wordStart = mass else lastContinuation = prefix to mass
        return mass
    }
    private fun range(prefix: String): Long {
        var a = 0; var b = words
        for (i in prefix.indices) {
            val c = code(prefix[i]); if (c == 0) return 0
            a = bound(a, b, i, c); b = bound(a, b, i, c + 1)
            if (a == b) return 0
        }
        return (a.toLong() shl 32) or b.toLong()
    }
    // Public, newline-delimited lowercase spellings outside the word-pair model, sorted by their UTF-8
    // bytes (`<lang>.valid`), each alone (English) or with a tab and its cost in eighths of a nat. Find a
    // literal in the mapped bytes without allocating a heap dictionary or calling an IME service.
    // -1 when it isn't listed, its cost, or [UNCOUNTED].
    private fun validEntry(word: String): Int {
        val line = validLine(word)
        if (line < 0) return -1
        val data = validWords!!
        val key = (line ushr 32).toInt(); val end = line.toInt()
        if (key == end) return UNCOUNTED
        var cost = 0
        for (i in key + 1 until end) cost = cost * 10 + (data.get(i) - 48)
        return cost
    }
    // What the list says of a word in the Automatic model: each language that has it, by its letter, and its cost there
    // ("ab121": English's without a count, and Spanish's), or null.
    private fun validText(word: String): String? {
        val line = validLine(word)
        if (line < 0) return null
        val from = (line ushr 32).toInt() + 1
        return String(CharArray(line.toInt() - from) { validWords!!.get(from + it).toInt().toChar() })
    }
    // [word]'s line, as (where its tab or end is shl 32) or its end; -1 when it isn't listed.
    private fun validLine(word: String): Long {
        val data = validWords ?: return -1
        val bytes = word.encodeToByteArray()
        var lo = 0; var hi = data.limit()
        while (lo < hi) {
            var at = (lo + hi) ushr 1
            while (at > lo && data.get(at - 1) != 10.toByte()) at--
            var end = at
            while (data.get(end) != 10.toByte()) end++
            var key = at
            while (key < end && data.get(key) != 9.toByte()) key++
            var cmp = 0
            for (i in 0 until minOf(bytes.size, key - at)) {
                cmp = (data.get(at + i).toInt() and 0xff) - (bytes[i].toInt() and 0xff)
                if (cmp != 0) break
            }
            if (cmp == 0) cmp = (key - at) - bytes.size
            if (cmp == 0) return (key.toLong() shl 32) or end.toLong()
            if (cmp < 0) lo = end + 1 else hi = at
        }
        return -1
    }
    fun validLiteral(word: String): Boolean {
        if (shares == null) return validEntry(word) >= 0
        val listed = validText(word) ?: return false
        return languages.any { tagged(listed, shares.languages.indexOf(it)) != -1 }
    }
    /** What a listed spelling outside the model costs as a word, -ln P with the model's backoff, from
     * how often the books use it; null when it isn't listed or its list has no counts (English). */
    fun validCost(word: String, lean: LanguageLean = base): Double? {
        if (shares == null) return validEntry(word).takeIf { it in 0..255 }?.let { 0.92 + it * 0.125 }
        val listed = validText(word) ?: return null
        var likelihood = 0.0
        for (code in languages) {
            val column = shares.languages.indexOf(code)
            val cost = tagged(listed, column)
            if (cost == UNCOUNTED) return null
            if (cost >= 0) likelihood += lean.of(column) * kotlin.math.exp(-cost * 0.125)
        }
        return if (likelihood > 0) 0.92 - kotlin.math.ln(likelihood) else null
    }
    /** What a real word outside the model costs when its list doesn't say how rare it is. The Automatic model's is English's,
     * and a slip in another language's word is often one of those, so it counts for less there. */
    fun knownCost(lean: LanguageLean): Double =
        if (shares == null) 15.0 else 17.3 - kotlin.math.ln(lean.of("en").takeIf { it > 0 } ?: 0.5)
    // Italian -ità on plain keys (verita, novita) can also be parsed as Spanish -ita.
    // Leave those homographs to the regular multilingual accent scorer.
    fun diminutive(word: String) = spanish?.diminutive(word) == true &&
        !(word.endsWith("ita") && speaks("it") && has(word.dropLast(1) + "à", "it"))
    /** Whether a spelling outside the model is a real word: one the language's validity list has
     * (SCOWL for English, the books' attested spellings for the others), or a name the capitals
     * list has, or a recognized Spanish derivative. */
    fun known(word: String) = validLiteral(word) || capitalPercent(word) >= 0 || diminutive(word) || spanish?.form(word)?.text == word
    fun index(word: String): Int {
        val r = range(word); val a = (r ushr 32).toInt()
        return if (r != 0L && length(a) == word.length && writes(a)) a else -1
    }
    // Common prefixes get reused on consecutive words. No corpus-sized heap trie.
    private data class Prefix(val text: String, val swears: Boolean, val context: Int, val lean: LanguageLean)
    private val prefixCache = object : LinkedHashMap<Prefix, IntArray>(96, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<Prefix, IntArray>?) = size > 96
    }
    @Synchronized fun completions(prefix: String, swears: Boolean, previous: Int, lean: LanguageLean = base): IntArray {
        val key = Prefix(prefix, swears, neverSuggest.restrictedContext(previous), lean)
        return prefixCache.getOrPut(key) { rankCompletions(key) }
    }
    private fun rankCompletions(key: Prefix): IntArray {
        val r = range(key.text)
        val best = IntArray(3) { -1 }; val costs = IntArray(3)
        for (word in (r ushr 32).toInt() until r.toInt()) {
            var f = frequencyCost(word)
            // A language penalty can only increase this cost. Ties keep the earlier spelling.
            if (best[2] >= 0 && f >= costs[2]) continue
            if (neverSuggest.blocks(word, key.swears, key.context)) continue
            if (shares != null) {
                if (!shares.writes(word)) continue
                f = eighths(f * 0.125 + shares.cost(word, key.lean))
            }
            for (i in best.indices) {
                if (best[i] == -1 || f < costs[i]) {
                    for (j in best.lastIndex downTo i+1) { best[j] = best[j-1]; costs[j] = costs[j-1] }
                    best[i] = word; costs[i] = f; break
                }
            }
        }
        val count = best.indexOf(-1)
        return if (count < 0) best else best.copyOf(count)
    }
    companion object {
        private const val UNCOUNTED = 256
        // A stored pair's second word is its index, and above it the Automatic model's languages that have the pair.
        private const val SECOND_BITS = 19
        private const val SECOND = (1 shl SECOND_BITS) - 1
        // The Automatic model's costs in nats, to a sixteenth.
        private const val STEPS = 16.0
        /** A model word a language's capitals list lacks is written with a capital less than half the time. */
        private const val UNLISTED_CAPITAL = 20
        private fun eighths(nats: Double) = if (nats.isFinite()) Math.round(nats * 8).toInt() else 1000
        // The number after the language in place [column] in a sidecar's entry ("ab121c98", a letter per language),
        // [UNCOUNTED] for one with none; -1 when the language isn't there.
        private fun tagged(entry: String, column: Int): Int {
            var at = entry.indexOf('a' + column)
            if (at < 0) return -1
            if (++at == entry.length || !entry[at].isDigit()) return UNCOUNTED
            var value = 0
            while (at < entry.length && entry[at].isDigit()) value = value * 10 + (entry[at++] - '0')
            return value
        }
        private val sharedAssets = HashMap<String, TypingModel>()
        /** Process-shared read-only asset model, so the keyboard and SpeechModel share one mapping of en.hextm. Of the
         * Automatic one, only the languages last asked for are kept. */
        @Synchronized fun sharedAsset(assets: AssetManager, language: String): TypingModel {
            if (isAutomatic(language)) sharedAssets.keys.removeAll { isAutomatic(it) && it != language }
            return sharedAssets.getOrPut(language) { asset(assets, language) }
        }
        // English's brand spellings are the Automatic model's too, while it writes English.
        private fun spellingsOf(language: String) = (if (isAutomatic(language) && speaks(language, "en")) "en" else language) + ".spellings"
        private fun mapped(channel: FileChannel, offset: Long, size: Long): ByteBuffer {
            require(size in 1L..32_000_000L)
            return channel.map(FileChannel.MapMode.READ_ONLY, offset, size).order(ByteOrder.LITTLE_ENDIAN)
        }
        private fun open(model: ByteBuffer, language: String, valid: ByteBuffer?, list: Reader, capitals: ByteBuffer?,
                         spellings: ByteBuffer?, langs: ByteBuffer?, derived: ByteBuffer?): TypingModel {
            require(model.limit() >= 36 && model.getInt(20) in 1..250)
            for (sidecar in listOfNotNull(valid, capitals, spellings, derived)) require(sidecar.get(sidecar.limit() - 1) == 10.toByte())
            return TypingModel(model, language, valid, list, capitals?.let(::Capitals), spellings?.let(::Spellings),
                langs?.let { LanguageShares(it, model.getInt(8), languagesOf(language)) }, derived?.let(::SpanishDerived))
        }
        /** [language]'s model; the Automatic one's for the languages its code names ("auto:en,es"). */
        fun asset(assets: AssetManager, language: String): TypingModel {
            fun read(name: String) = assets.openFd("typing/" + name).use { fd ->
                FileInputStream(fd.fileDescriptor).use { mapped(it.channel, fd.startOffset, fd.declaredLength) }
            }
            val names = assets.list("typing").orEmpty()
            val name = language.substringBefore(':')
            val capitals = if (name + ".capitals" in names) read(name + ".capitals") else null
            val valid = if (name + ".valid" in names) read(name + ".valid") else null
            val spellings = spellingsOf(language).takeIf { it in names }?.let(::read)
            val langs = if (name + ".langs" in names) read(name + ".langs") else null
            val derived = if (speaks(language, "es")) read("es.derived") else null
            return assets.open("typing/never-suggest.tsv").bufferedReader().use { list ->
                open(read(name + ".hextm"), language, valid, list, capitals, spellings, langs, derived)
            }
        }
        fun file(file: File, language: String): TypingModel {
            fun read(f: File) = FileInputStream(f).use { mapped(it.channel, 0, f.length()) }
            val name = language.substringBefore(':')
            val valid = File(file.parentFile, name + ".valid").takeIf { it.isFile }?.let(::read)
            val capitals = File(file.parentFile, name + ".capitals").takeIf { it.isFile }?.let(::read)
            val spellings = File(file.parentFile, spellingsOf(language)).takeIf { it.isFile }?.let(::read)
            val langs = File(file.parentFile, name + ".langs").takeIf { it.isFile }?.let(::read)
            val derived = File(file.parentFile, "es.derived").takeIf { speaks(language, "es") && it.isFile }?.let(::read)
            return File(file.parentFile, "never-suggest.tsv").bufferedReader().use { list ->
                open(read(file), language, valid, list, capitals, spellings, langs, derived)
            }
        }
    }
}
