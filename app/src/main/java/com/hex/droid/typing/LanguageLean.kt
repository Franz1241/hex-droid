package com.hex.droid.typing

import java.nio.ByteBuffer
import java.util.Locale
import kotlin.math.exp
import kotlin.math.ln

/** The layout and model that write several languages at once ([com.hex.droid.speech.Spoken.Automatic]). Its code says
 * which, the main ones first: "auto:en,es,pt" ([automatic]). */
internal const val AUTOMATIC = "auto"
/** The languages the Automatic model has words of, in the order Hex offers them. */
internal val AUTOMATIC_LANGUAGES = listOf("en", "es", "pt", "fr", "it")
/** The Automatic layout's code for [languages]: the first two are the ones written most, the rest guests. */
internal fun automatic(languages: List<String>) = AUTOMATIC + ":" + languages.joinToString(",")
/** Whether a layout's or typing model's [code] is the Automatic one's, whatever its languages. */
internal fun isAutomatic(code: String) = code == AUTOMATIC || code.startsWith("$AUTOMATIC:")
/** The languages a layout's or typing model's [code] writes: its own, or each of the Automatic one's. */
internal fun languagesOf(code: String): List<String> =
    if (isAutomatic(code)) code.substringAfter(':', "").split(',').filter { it.isNotEmpty() } else listOf(code)
/** Whether a layout's or typing model's [code] writes [language]. */
internal fun speaks(code: String, language: String) = code == language || (isAutomatic(code) && language in languagesOf(code))

/** How likely each of the Automatic model's languages is for the word being typed, from the words before it
 * ([LanguageShares.lean]); [NONE] in a model of one language, where it changes nothing.
 *
 * A lean is plain numbers worked out from the text and passed along with the word before, never kept in the model: a
 * swipe is read off the main thread, and a moved cursor or a replay must read the same words the same way. */
internal class LanguageLean private constructor(private val steps: IntArray, private val languages: List<String>) {
    /** The probability of the language in place [at] of the model's own order; 0 for one not chosen. */
    fun of(at: Int) = steps[at] / STEPS
    /** Whether the text is likelier in [language] than in any other. */
    fun reads(language: String): Boolean {
        val at = languages.indexOf(language)
        return at >= 0 && steps.indices.all { it == at || steps[it] < steps[at] }
    }
    /** The probability of [language], 0 when the model doesn't write it. */
    fun of(language: String) = languages.indexOf(language).let { if (it < 0) 0.0 else of(it) }
    override fun equals(other: Any?) = other is LanguageLean && steps.contentEquals(other.steps)
    override fun hashCode() = steps.contentHashCode()
    override fun toString() = languages.indices.filter { steps[it] > 0 }.joinToString(" ") { "${languages[it]} ${of(it)}" }

    companion object {
        /** Steps of a fiftieth: a few hundred different leans, so completions ranked for one are found again. */
        private const val STEPS = 50.0
        val NONE = LanguageLean(IntArray(0), emptyList())
        /** [likelihood] of each language (any scale, 0 for one not chosen), never certain: each main language keeps a
         * tenth and each guest a fiftieth, since the next word may always be any of theirs. */
        fun of(likelihood: DoubleArray, main: BooleanArray, languages: List<String>): LanguageLean {
            val total = likelihood.sum()
            return LanguageLean(IntArray(likelihood.size) {
                if (likelihood[it] <= 0) 0 else Math.round(likelihood[it] / total * STEPS).toInt()
                    .coerceIn(if (main[it]) 5 else 1, 45)
            }, languages)
        }
    }
}

/** Whose words the Automatic model's are: `auto.langs`, for each word and each language, which share of the word's
 * probabilities, one per language, is that language's, 0 to 255.
 *
 * `auto.hextm` holds P1(w) + P2(w) + … over all its languages. What a word costs in the mix a text is written in, Σ πl Pl(w),
 * is that cost and -ln Σ πl share_l(w) more: exactly, whichever languages are chosen, and infinite for a word only
 * languages left out have ([writes]).
 *
 * Its first line names the languages and the letters each writes. */
internal class LanguageShares(data: ByteBuffer, words: Int, chosen: List<String>) {
    private val shares: ByteBuffer
    val languages: List<String>
    /** The letters the chosen languages write. */
    val letters: Set<Char>
    // The chosen languages' places in [languages], in the order chosen.
    private val columns: IntArray
    private val count: Int
    private val triples: Int
    private val main: BooleanArray
    private val prior: DoubleArray
    /** The lean before any word says otherwise: the first two languages alike, the guests a little. */
    val base: LanguageLean

    init {
        val head = StringBuilder(); var at = 0
        val line = ArrayList<Byte>()
        while (data.get(at) != 10.toByte()) line.add(data.get(at++))
        head.append(String(line.toByteArray(), Charsets.UTF_8))
        val fields = head.split('\t').map { it.split(' ', limit = 2) }
        languages = fields.map { it[0] }
        count = fields.size
        triples = words * count
        require(data.limit() - at - 1 == triples + KEYS * KEYS * KEYS)
        shares = data.duplicate().apply { position(at + 1) }.slice()
        val known = chosen.filter { it in languages }.distinct().ifEmpty { languages.take(2) }
        columns = IntArray(known.size) { languages.indexOf(known[it]) }
        letters = columns.flatMap { fields[it][1].toList() }.toSet()
        main = BooleanArray(count) { languages[it] in known.take(MAIN) }
        prior = DoubleArray(count) { if (main[it]) 1.0 else if (languages[it] in known) GUEST else 0.0 }
        base = LanguageLean.of(prior, main, languages)
    }

    /** [word]'s share of the language in place [column], in no particular unit. */
    fun percentShare(word: Int, column: Int) = share(word, column)
    /** How likely [word] is before any text says which language is being written, against its frequency cost's. */
    fun mass(word: Int) = weight(word, base)
    private fun share(word: Int, column: Int) = shares.get(word * count + column).toInt() and 255
    /** A new inflection or name can be missing from the dictionary even though every three
     * consecutive keys, including the start and ending, are common in one selected language.
     * The tail of auto.langs stores one language mask per triple. */
    fun plausible(word: String): Boolean {
        var mask = -1
        var pair = 0
        for (i in 0..word.length) {
            val key = when (val c = word.getOrNull(i)) {
                null -> 0
                'ñ' -> 27
                in 'a'..'z' -> c - 'a' + 1
                else -> return true
            }
            val triple = pair * KEYS + key
            if (i > 0) {
                mask = mask and shares.get(triples + triple).toInt()
                if (mask == 0) return false
            }
            pair = triple % (KEYS * KEYS)
        }
        return any(mask)
    }
    /** Whether a chosen language has [word]. */
    fun writes(word: Int): Boolean { for (c in columns) if (share(word, c) != 0) return true; return false }
    fun has(word: Int, language: String) = languages.indexOf(language).let { it >= 0 && share(word, it) != 0 }
    private fun weight(word: Int, lean: LanguageLean): Double {
        var sum = 0.0
        for (c in columns) sum += lean.of(c) * share(word, c)
        return sum / 255
    }
    /** What [lean] adds to a word's frequency cost, in nats, never less than nothing. */
    fun cost(word: Int, lean: LanguageLean): Double = weight(word, lean).let { if (it <= 0) Double.POSITIVE_INFINITY else maxOf(0.0, -ln(it)) }
    /** Whether a chosen language is one of [owners], a bit for each place. */
    fun any(owners: Int): Boolean { for (c in columns) if (owners ushr c and 1 != 0) return true; return false }
    /** What the word pair [first] [second] costs in the mix [lean] says, in nats: as likely as the model's [pair] in the
     * languages that have it ([owners], a bit for each place), and in the others as [second], [alone] likely in the
     * model, is without it. Each counts for as likely as [first] is its word. */
    fun pairCost(first: Int, second: Int, lean: LanguageLean, pair: Double, owners: Int, alone: Double): Double {
        var likelihood = 0.0; var total = 0.0
        for (c in columns) {
            val own = lean.of(c) * share(first, c); if (own == 0.0) continue
            total += own
            likelihood += own * if (owners ushr c and 1 != 0) pair else BACKOFF * alone * share(second, c) / 255
        }
        return if (likelihood > 0) -ln(likelihood / total) else Double.POSITIVE_INFINITY
    }
    /** The language [word] is after text leaning [lean], or null when no chosen one has it. The text counts twice over: a
     * lean stops short of certain so that no word is ruled out, but "pie" after "a slice of" is English's all the same. */
    fun language(word: Int, lean: LanguageLean): String? {
        var best = -1; var most = 0.0
        for (c in columns) {
            val pi = lean.of(c)
            val here = pi * pi * share(word, c)
            if (here > most) { most = here; best = c }
        }
        return languages.getOrNull(best)
    }

    /** The lean of the text [before] a word: its last [WORDS] words that [model] has, the nearest weighing most. */
    fun lean(model: TypingModel, before: String): LanguageLean {
        val odds = DoubleArray(count)
        var weight = 1.0
        var end = before.length
        repeat(WORDS) {
            while (end > 0 && !before[end - 1].isLetter()) end--
            var start = end
            while (start > 0 && before[start - 1].let { it.isLetter() || it == '\'' || it == '\u2019' }) start--
            if (start == end) return@repeat
            val text = before.substring(start, end).lowercase(Locale.ROOT).replace('\u2019', '\'').trimStart('\'')
            // "l'heure" is no word of the model, but "heure" says as much.
            val word = model.index(text).let { if (it < 0 && '\'' in text) model.index(text.substringAfter('\'')) else it }
            end = start
            if (word < 0) return@repeat
            var total = 0.0
            for (c in columns) total += share(word, c)
            for (c in columns) odds[c] += weight * ln(share(word, c) / total + DOUBT)
            weight *= DECAY
        }
        val most = columns.maxOf { odds[it] }
        return LanguageLean.of(DoubleArray(count) { prior[it] * exp(odds[it] - most) }, main, languages)
    }

    companion object {
        /** How many languages count as written most; the others are guests. */
        const val MAIN = 2
        private const val KEYS = 28 // boundary, a…z, ñ
        /** What a word is worth after another it makes no stored pair with ([TypingModel.languageCost]'s 0.92 nats). */
        private val BACKOFF = exp(-0.92)
        /** A guest's odds against a main language before any word. */
        const val GUEST = 0.08
        private const val WORDS = 6
        private const val DECAY = 0.7
        /** Keeps one word from settling it alone. */
        private const val DOUBT = 0.05
    }
}
