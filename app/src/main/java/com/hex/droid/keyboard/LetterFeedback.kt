package com.hex.droid.keyboard

import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.hex.droid.R
import com.hex.droid.speech.LetterCase
import com.hex.droid.typing.isAutomatic
import com.hex.droid.typing.languagesOf
import com.hex.droid.useInter
import kotlin.math.roundToInt

/** Both callouts live inside the input window. No popup takes focus away from the editor. */
internal class LetterFeedback(private val host: ViewGroup, private val paints: KeyPaints) {
    private val context = host.context
    private fun dp(n: Int) = (context.resources.displayMetrics.density * n).roundToInt()
    private fun face(color: Int, radius: Int, border: Boolean = false) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
        if (border) setStroke(dp(1), paints.popupRim)
    }
    private var panel: LinearLayout? = null
    // While a held key's list is open the keys behind it fade, as Gboard's do, so the list's edges never
    // sit against half a key.
    private val scrim = View(context).apply {
        setBackgroundColor(context.getColor(R.color.keyboard)); alpha = 0.67f
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private var dimmed = false
    // The options shown, nearest the key first; a held key's options are chosen by sliding.
    private var rows: List<List<String>> = emptyList()
    private var row = 0
    private var index = 0
    private var left = 0
    private var bottom = 0
    private var cell = 0
    private var holding = false
    private val pad get() = dp(3)
    private val rowHeight get() = dp(36)
    val choosing get() = holding
    fun selected() = rows.getOrNull(row)?.getOrNull(index)
    fun clear() {
        panel?.let { host.overlay.remove(it) }; panel = null; rows = emptyList(); holding = false
        if (dimmed) { host.overlay.remove(scrim); dimmed = false }
    }
    /** A key the keys were drawn again without, while its finger was down, has nothing to show a pop-up over. */
    private fun inHost(key: View): Boolean {
        var parent = key.parent
        while (parent != null) { if (parent === host) return true; parent = parent.parent }
        return false
    }
    /** The key's pop-up: one option shows the letter above the finger; more are a held key's list in one
     * row, the first under the finger and the rest reading away from the nearer edge. */
    fun present(key: View, options: List<String>) = show(key, listOf(options), 0, options.size > 1)
    /** A held key's options in rows, the first row nearest the key, with [default] of it under the finger;
     * held with a single option, that option still types on lifting. */
    fun hold(key: View, options: List<List<String>>, default: Int = 0, ordered: Boolean = false) = show(key, options, default, true, ordered)
    /** [ordered]: a one-row list keeps its order left to right wherever the key is (SwiftKey layout's period, whose
     * flicks pick by direction), instead of reading away from the nearer edge. */
    private fun show(key: View, options: List<List<String>>, default: Int, hold: Boolean, ordered: Boolean = false) {
        clear()
        if (host.width <= 0 || options.firstOrNull().isNullOrEmpty() || !inHost(key)) return
        val r = Rect(0, 0, key.width, key.height); host.offsetDescendantRectToMyCoords(key, r)
        val reverse = !ordered && hold && options.size == 1 && options[0].size > 1 && r.centerX() > host.width * .52
        rows = if (reverse) listOf(options[0].reversed()) else options
        holding = hold; row = 0
        index = (if (reverse) rows[0].lastIndex - default else default).coerceIn(0, rows[0].lastIndex)
        val columns = rows.maxOf { it.size }
        val edge = dp(4)
        cell = if (hold) minOf(key.width.coerceIn(dp(28), dp(38)), (host.width - 2 * (edge + pad)) / columns) else key.width + dp(6)
        val w = cell * columns + 2 * pad; val h = rowHeight * rows.size + 2 * pad
        left = (r.centerX() - pad - cell * index - cell / 2).coerceIn(edge, host.width - w - edge)
        val y = (r.top - h - dp(2)).coerceAtLeast(0)
        bottom = y + h
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = face(paints.popup, 10, true); setPadding(pad, pad, pad, pad)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        for (line in rows.asReversed()) bar.addView(LinearLayout(context).apply {
            for (s in line) addView(TextView(context).apply {
                text = s; gravity = Gravity.CENTER; setTextColor(paints.ink)
                useInter(500); includeFontPadding = false; maxLines = 1
                setAutoSizeTextTypeUniformWithConfiguration(10, if (hold) 21 else 27, 1, android.util.TypedValue.COMPLEX_UNIT_DIP)
            }, LinearLayout.LayoutParams(cell, -1))
        }, LinearLayout.LayoutParams(-1, rowHeight))
        panel = bar; highlight()
        bar.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        bar.layout(left, y, left + w, y + h)
        if (hold) { scrim.layout(0, 0, host.width, host.height); host.overlay.add(scrim); dimmed = true }
        host.overlay.add(bar)
    }
    /** The finger moved to ([x], [y]) in the host's coordinates: the option under it, the nearest row's below the list. */
    fun move(x: Float, y: Float) {
        if (!holding) return
        val nextRow = ((bottom - pad - y) / rowHeight).toInt().coerceIn(0, rows.lastIndex)
        val next = ((x - left - pad) / cell).toInt().coerceIn(0, rows[nextRow].lastIndex)
        if (row != nextRow || index != next) { row = nextRow; index = next; highlight() }
    }
    private fun highlight() {
        val bar = panel ?: return
        for ((r, line) in rows.withIndex()) {
            val cells = bar.getChildAt(rows.lastIndex - r) as LinearLayout
            for (i in line.indices) {
                val label = cells.getChildAt(i) as TextView
                val on = holding && r == row && i == index
                label.background = if (on) face(paints.choice, 7) else null
                label.setTextColor(if (on) paints.choiceInk else paints.ink)
            }
        }
    }
    companion object {
        // Latin keys offer only alternatives. A tap already types the letter itself.
        private val accents = mapOf('e' to "èéêëēėę", 'a' to "àáâäæãåā", 'i' to "ìíîïīį",
            'o' to "ôöòóœøōõ", 'u' to "ûüùúū", 'y' to "ÿ", 'n' to "ñń", 'c' to "çćč",
            's' to "ßśš", 'z' to "žźż", 'l' to "ł", 'ñ' to "n")
        /** Apple's Arabic callouts (iOS 26.5 simulator, iPhone Hex's Arabic): ا has أ إ آ, ي and ى have ئ, و has ؤ,
         * ه has ة, ء has the four seats, and ل has لا. A letter not listed holds nothing. */
        private val arabicHolds = mapOf(
            'ا' to listOf("ا", "أ", "إ", "آ"),
            'ي' to listOf("ي", "ئ"),
            'ى' to listOf("ى", "ئ"),
            'و' to listOf("و", "ؤ"),
            'ه' to listOf("ه", "ة"),
            'ء' to listOf("ء", "أ", "إ", "ؤ", "ئ"),
            'ل' to listOf("ل", "لا"),
        )
        /** How often each language writes its accents, in 100,000 words of its typing model's: what Automatic's holds are
         * ordered by. Español's own come first whatever these say, and English has none. */
        private val accentUses = mapOf(
            "pt" to mapOf('ã' to 4121, 'ç' to 3202, 'á' to 2351, 'é' to 2189, 'í' to 1551, 'ó' to 929, 'ê' to 771, 'õ' to 685,
                'ú' to 645, 'à' to 416, 'â' to 184, 'ô' to 184),
            "fr" to mapOf('é' to 10603, 'à' to 2048, 'è' to 1640, 'ê' to 782, 'ç' to 293, 'ô' to 236, 'î' to 182, 'â' to 166,
                'ù' to 134, 'û' to 113, 'œ' to 106, 'ï' to 46, 'ë' to 15, 'ü' to 3, 'æ' to 1, 'ÿ' to 1),
            "it" to mapOf('à' to 1195, 'è' to 994, 'ò' to 557, 'ù' to 446, 'é' to 303, 'ì' to 246, 'î' to 1),
        )
        fun options(c: Char, language: String): List<String> {
            // Türkçe's I is ı's capital and İ is i's, so a shifted key still finds its own holds.
            val lower = LetterCase.lower(c, language)
            // Labs › Keyboard › Arabic layout: the hamza seats and the forms Arabic writes a letter in, as Apple's
            // Arabic keyboard holds them (iPhone Hex's Arabic, #2433). Arabic has no capitals, and لا is a form of
            // its own rather than two letters.
            if (language == "ar") return arabicHolds[lower].orEmpty()
            // Automatic: Español's holds, á é í ó ú first, with the accents its other languages write next, the commonest
            // first, and the rest after them.
            if (isAutomatic(language)) {
                val spanish = options(lower, "es")
                val written = languagesOf(language).mapNotNull(accentUses::get)
                val uses = spanish.associateWith { accent -> written.sumOf { it[accent[0]] ?: 0 } }
                val first = if (lower in "aeiou") spanish.take(1) else emptyList()
                return (first + spanish.filter { uses.getValue(it) > 0 }.sortedByDescending(uses::getValue) + spanish).distinct()
                    .map { if (c == lower) it else if (it == "ß") "ẞ" else it.uppercase() }
            }
            val raw = when (language) {
                // English favours Spanish's acute vowels too, keeping the rest of its own set.
                "en" -> when (lower) {
                    'a' -> "áàâäæãåā"; 'e' -> "éèêëēėę"; 'i' -> "íìîïīį"; 'o' -> "óôöòœøōõ"; 'u' -> "úüûùū"; else -> accents[lower]
                }
                "es" -> when (lower) {
                    'a' -> "áàäâãåąæāª"; 'e' -> "éèëêęėē"; 'i' -> "íïìîįī"; 'o' -> "óòöôõøœōº"; 'u' -> "úüùûū"; else -> accents[lower]
                }
                "nb" -> when (lower) {
                    'a' -> "àáâäãā"; 'o' -> "ôöòóœōõ"; 'æ' -> "ä"; 'ø' -> "ö"; else -> accents[lower]
                }
                // Gboard's French and Italian long-press lists (Pixel 8 emulator, black box), most used first;
                // the apostrophe key holds the typographic quotes Gboard offers there.
                "fr" -> when (lower) {
                    'a' -> "àâæáäãåāª"; 'e' -> "éèêëēęė"; 'i' -> "îïìíīįĩ"; 'o' -> "ôœöòóõøōº"; 'u' -> "ùûüúūũ"
                    'y' -> "ÿ"; 'c' -> "çćč"; 'n' -> "ñ"; 's' -> "ß"; '\'' -> "'’‘‚‹›"; else -> null
                }
                "it" -> when (lower) {
                    'a' -> "àáâäæãåāª"; 'e' -> "èéêëęėē"; 'i' -> "ìíîïĩīį"; 'o' -> "òóôöõøœōº"; 'u' -> "ùúûüũū"
                    'c' -> "çčć"; 'n' -> "ñ"; 's' -> "ß"; else -> null
                }
                "de" -> when (lower) {
                    'a' -> "àáâæãåā"; 'o' -> "ôòóœøōõ"; 'u' -> "ûùúū"; else -> accents[lower]
                }
                // Labs › Keyboard › Compact German layout: no umlaut keys, so each umlaut is its letter's first hold.
                KeyboardLetters.COMPACT_GERMAN -> when (lower) {
                    'a' -> "äàáâæãåā"; 'o' -> "öôòóœøōõ"; 'u' -> "üûùúū"; else -> accents[lower]
                }
                // iPhone Hex's Portuguese long presses (KeyboardLanguage.swift), Portugal's and Brazil's
                // letters first; other letters hold nothing.
                "pt" -> when (lower) {
                    'a' -> "áãàâäåæª"; 'e' -> "éêèęėēë"; 'i' -> "íîìïįī"; 'o' -> "ôóõòöœøōº"; 'u' -> "úüùûū"
                    'c' -> "ç"; 'n' -> "ñ"; else -> null
                }
                // ЙЦУКЕН's two letters without keys of their own, held as on iPhone Hex.
                "ru" -> when (lower) { 'е' -> "её"; 'ь' -> "ьъ"; else -> null }
                // iPhone Hex's Hungarian holds (KeyboardLanguage.swift), the same on QWERTZ and QWERTY: its own
                // accents first (ó ö ő on o, ú ü ű on u), then the neighbouring Latin ones. Its
                // consonants hold nothing.
                "hu", KeyboardLetters.HUNGARIAN_QWERTY -> when (lower) {
                    'a' -> "áàâäæãåąā"; 'e' -> "éèêëěėęē"; 'i' -> "íîïìįī"; 'o' -> "óöőôòõœøō"; 'u' -> "úüűûùū"
                    else -> null
                }
                // iPhone Hex's Svenska holds (KeyboardLanguage.swift), Apple's Swedish options: each letter's own
                // accents, Ö holding Ø and Ä holding Æ, and the other consonants nothing. No danish ä on a, since
                // Swedish has ä's own key.
                "sv" -> when (lower) {
                    'a' -> "áàâãāạæ"; 'e' -> "êëéèēẽėęǝẹ"; 'i' -> "ïíìîĩīị"; 'o' -> "őọȯøōôóœòõ"
                    'u' -> "ụūûúüùũů"; 'y' -> "ẏȳŷýÿỳỹẙɏ"; 't' -> "ŧțṱṯþ"; 's' -> "ßśšŝṣș"
                    'd' -> "đðḓď"; 'g' -> "ǥǧģ"; 'k' -> "ǩḵķ"; 'l' -> "ł"; 'ö' -> "ø"; 'ä' -> "æ"
                    'z' -> "žʒǯ"; 'c' -> "çčĉ"; 'n' -> "ñňṋṉŋ"
                    else -> null
                }
                // Türkçe: the circumflex first, then the other i, then loanwords' accents. ğ, ü, ş, ö and ç have
                // keys of their own, so they hold nothing and no vowel or consonant offers them again.
                "tr" -> when (lower) {
                    'a' -> "âäàáãåæ"; 'e' -> "êëèéə"; 'ı' -> "iîïìí"; 'i' -> "îıïìí"; 'o' -> "ôœòóõø"
                    'u' -> "ûùúū"; 'c' -> "ćč"; 's' -> "ßśš"; 'n' -> "ñń"; 'y' -> "ÿ"; 'z' -> "žźż"; 'l' -> "ł"
                    else -> null
                }
                else -> accents[lower]
            }
            return raw.orEmpty().map { (if (c.isUpperCase()) (if (it == 'ß') 'ẞ' else LetterCase.upper(it, language)) else it).toString() }
        }

        /** Lifting without sliding types the first option. On Latin letters [accentFirst] puts the layout's
         * accents before the corner hint. A visible digit always takes the place of the letter's symbol. */
        fun holds(c: Char, language: String, digit: Char?, symbolsOnLetters: Boolean = false,
                  topRow: Boolean = false, currency: Char? = null, swiftKey: Boolean = false,
                  accentFirst: Boolean = true): List<String> {
            val accents = options(c, language)
            val symbol = when {
                swiftKey -> swiftKeySymbol(c, topRow, currency)
                symbolsOnLetters -> letterSymbol(c, topRow, currency)
                else -> null
            }
            val hint = (digit ?: symbol)?.toString() ?: return accents
            if (accents.isEmpty()) return listOf(hint)
            return if (accentFirst && Character.UnicodeScript.of(c.code) == Character.UnicodeScript.LATIN) accents + hint
                else listOf(hint) + accents
        }

        // Gboard's optional hints on the second and third letter rows, keyed
        // by letter so every layout keeps them wherever it draws that letter. A row-1 letter with none of
        // its own keeps the digit Hex already offers. Español's tenth home-row key, ñ, holds Gboard's /.
        private val letterSymbols = mapOf('a' to '@', 's' to '#', 'd' to '$', 'f' to '_', 'g' to '&',
            'h' to '-', 'j' to '+', 'k' to '(', 'l' to ')', 'ñ' to '/', 'z' to '*', 'x' to '"', 'c' to '\'',
            'v' to ':', 'b' to ';', 'n' to '!', 'm' to '?')
        // Gboard's top row, which the number row leaves without digits. Keyed by letter too, but offered
        // only while the letter is drawn on row 1, so AZERTY's q/w and QWERTZ's y keep none where their
        // layouts draw them lower. Türkçe Q draws dotless ı where QWERTY draws i, so it holds i's symbol; its
        // shifted I already finds it as i.
        private val topRowSymbols = mapOf('q' to '%', 'w' to '\\', 'e' to '|', 'r' to '=', 't' to '[',
            'y' to ']', 'u' to '<', 'i' to '>', 'ı' to '>', 'o' to '{', 'p' to '}')
        fun letterSymbol(c: Char, topRow: Boolean = false, currency: Char? = null): Char? {
            val lower = c.lowercaseChar()
            // A local currency replaces Gboard's $ on d, as it does on the first symbols page.
            if (lower == 'd' && currency != null) return currency
            return letterSymbols[lower] ?: (if (topRow) topRowSymbols[lower] else null)
        }

        // Labs › Keyboard › SwiftKey layout: Microsoft SwiftKey's held symbols (English QWERTY, Android), keyed by
        // letter as Gboard's are. The top row's are offered only while the number row shows the digits; otherwise
        // row 1 keeps its digit, as SwiftKey's does.
        private val swiftKeySymbols = mapOf('a' to '@', 's' to '#', 'd' to '&', 'f' to '*', 'g' to '-',
            'h' to '+', 'j' to '=', 'k' to '(', 'l' to ')', 'z' to '_', 'x' to '$', 'c' to '"',
            'v' to '\'', 'b' to ':', 'n' to ';', 'm' to '/')
        private val swiftKeyTopRow = mapOf('q' to '%', 'w' to '^', 'e' to '~', 'r' to '|', 't' to '[',
            'y' to ']', 'u' to '<', 'i' to '>', 'ı' to '>', 'o' to '{', 'p' to '}')
        /** A letter's SwiftKey symbol; [topRow] while the letter is drawn on row 1 beside the number row. A local
         * currency takes $'s place on x, as it does on the 123 page. */
        fun swiftKeySymbol(c: Char, topRow: Boolean = false, currency: Char? = null): Char? {
            val lower = c.lowercaseChar()
            if (lower == 'x' && currency != null) return currency
            return swiftKeySymbols[lower] ?: (if (topRow) swiftKeyTopRow[lower] else null)
        }

        // Superscripts are the first choice, even for digits with no fraction. Symbols
        // displaced from the old pages stay on related keys (math, legal marks and ticks).
        private val symbols = mapOf('1' to "¹½⅓¼⅕⅙⅐⅛⅑⅒", '2' to "²⅔⅖", '3' to "³⅗¾⅜", '4' to "⁴⅘", '5' to "⁵⅝⅚",
            '6' to "⁶", '7' to "⁷⅞", '8' to "⁸", '9' to "⁹", '0' to "⁰∅ⁿ",
            '#' to "№§", '$' to "¢€£₹¥₱₺", '-' to "_—–·", '+' to "±", '(' to "<[{",
            '÷' to "√πΔ", '○' to "©®™", '□' to "✓", '،' to ",", '؛' to ";", '؟' to "¿‽?",
            ')' to ">]}", '*' to "†★‡", '"' to "”„“«»", '\'' to "’‚‘‹›", '!' to "¡", '?' to "¿‽", '.' to "…",
            '%' to "‰℅", '^' to "↑←↓→", '=' to "≠∞≈", '<' to "≤«‹⟨", '>' to "≥⟩»›", '•' to "♪♣♠♥♦")
        /** A symbol key's held options. With a Labs local currency in [currency]'s place, that key offers the
         * $ it replaced first and the list has no duplicate of itself. العربية's ١ to ٠ also offer the Latin
         * digit they stand for, so a code or a number can still be typed in Hex's Arabic digits' layout. */
        fun symbolHolds(c: Char, currency: Char? = null): List<String> {
            arabicDigits[c]?.let { digit ->
                val options = symbols.getValue(digit)
                return (options.take(1) + digit + options.drop(1)).map { it.toString() }
            }
            val held = if (currency != null && c == currency) "\$" + symbols.getValue('$') else symbols[c].orEmpty()
            return held.filter { it != currency }.map { it.toString() }
        }

        /** العربية's Eastern Arabic digits as the Latin ones they stand for, held after the superscript. */
        private val arabicDigits = "١٢٣٤٥٦٧٨٩٠".withIndex().associate { (i, c) -> c to "1234567890"[i] }

        /** Nearest row first. The initial selection is comma, aligned with the period key. */
        val periodHolds = listOf(listOf("(", ")", "#", "!", ",", "?"), listOf("-", ":", "@", "'", "/", ";"),
            listOf("·", "_", "&", "%", "\"", "+"))
        const val PERIOD_DEFAULT = 4
        val arabicPeriodHolds = periodHolds.map { row -> row.map { if (it == ",") "،" else it } }

        /** SwiftKey flicks start on period. A stationary hold selects comma. */
        val swiftKeyPeriodHolds = listOf(listOf("!", ",", ".", "?"))
        const val SWIFTKEY_PERIOD_DEFAULT = 1
        const val SWIFTKEY_FLICK_START = 2
    }
}
