package com.hex.droid.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo
import com.hex.droid.R
import com.hex.droid.speech.Spoken
import com.hex.droid.typing.AUTOMATIC
import com.hex.droid.typing.languagesOf

/** The enter key: the editor's own label, else one of the standard actions, else plain return. */
internal data class EnterKey(val label: String?, val action: Int) {
    companion object {
        const val RETURN = EditorInfo.IME_ACTION_NONE
        fun from(info: EditorInfo?): EnterKey {
            val options = info?.imeOptions ?: 0
            if (options and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return EnterKey(null, RETURN)
            return EnterKey(info?.actionLabel?.toString(), options and EditorInfo.IME_MASK_ACTION)
        }
    }
}

/** A dedicated mark immediately before space in address fields. */
internal enum class FieldKind(val mark: String?) {
    Text(null), Email("@"), Url("/");
    companion object {
        fun of(inputType: Int): FieldKind {
            if (inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return Text
            return when (inputType and InputType.TYPE_MASK_VARIATION) {
                InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> Email
                InputType.TYPE_TEXT_VARIATION_URI -> Url
                else -> Text
            }
        }
    }
}

/** What a web address field's period key types. */
internal const val DOMAIN = ".com"

internal enum class BottomKey { Mode, Emoji, Mark, Space, Period, Enter }

/** What the keys show: one page of one layout, with shift, the enter key and the field's kind. */
internal data class KeyboardPage(
    val language: Spoken,
    val symbols: Boolean,
    val more: Boolean,
    val shifted: Boolean,
    val locked: Boolean,
    val enter: EnterKey,
    val kind: FieldKind = FieldKind.Text,
    val pad: Pad? = null,
    /** Show digits on the letters page. Symbols always offer digits. */
    val numberRow: Boolean = false,
    /** Local currency takes the dollar slot on page one and on held letters. */
    val currency: Char? = null,
    /** Optional SwiftKey letter holds, period flicks and alternative symbol pages. */
    val swiftKey: Boolean = false,
    /** Labs › Keyboard › Compact German layout: German's letters without the ü, ö and ä keys, held on u, o and a. */
    val compactGerman: Boolean = false,
    /** Labs › Keyboard › Hungarian QWERTY layout: Hungarian's letters on QWERTY instead of QWERTZ, the same holds. */
    val hungarianQwerty: Boolean = false,
    /** Settings › Keyboard › Hold a letter for: accents or the corner hint first. */
    val accentFirst: Boolean = true,
    /** The Automatic layout's code, which names the languages it types ("auto:en,es,pt"): their accents are held. */
    val automatic: String = AUTOMATIC,
) {
    /** Which letters the keys draw and hold: [KeyboardLetters.COMPACT_GERMAN] for German with Compact German layout
     * on, [KeyboardLetters.HUNGARIAN_QWERTY] for Hungarian with Hungarian QWERTY layout on, [automatic] for Automatic, else the layout's own code. */
    val letterLayout: String get() = when {
        compactGerman && language.layoutCode == "de" -> KeyboardLetters.COMPACT_GERMAN
        hungarianQwerty && language.layoutCode == "hu" -> KeyboardLetters.HUNGARIAN_QWERTY
        language == Spoken.Automatic -> automatic
        else -> language.layoutCode
    }

    val lines: List<String> get() = when {
        !symbols -> KeyboardLetters.rows(letterLayout)
        swiftKey && more -> KeyboardLetters.swiftKeySymbols(currency)
        swiftKey -> KeyboardLetters.swiftKeyNumbers(currency)
        more -> KeyboardLetters.symbols(currency)
        else -> KeyboardLetters.numbers(currency, arabic)
    }

    val arabic: Boolean get() = letterLayout == "ar"
    /** Back to the active script, independent of the system UI language. */
    val lettersLabel: Int get() = when (language) {
        Spoken.Russian -> R.string.keyboard_letters_label_russian
        Spoken.Korean -> R.string.keyboard_letters_label_korean
        Spoken.Arabic -> R.string.keyboard_letters_label_arabic
        else -> R.string.keyboard_letters_label
    }

    val digitSet: String get() = KeyboardLetters.digits(letterLayout)
    val digits: String? get() = when {
        pad != null -> null
        symbols -> if (swiftKey) null else digitSet
        else -> if (numberRow) digitSet else null
    }

    /** Share the letters' available height with the other pages, even with Number row off. */
    fun bands(row: KeyBand) = row.divide(if (numberRow) 4 else 3, if (digits != null) 4 else 3)

    val mainLanguages: List<String> get() = if (language == Spoken.Automatic)
        languagesOf(automatic).take(2).map { it.uppercase() } else emptyList()

    val bottomMarks: String get() = if (swiftKey && symbols && more) KeyboardLetters.SWIFTKEY_BOTTOM else ""
    val fieldMark: String? get() = when {
        !symbols -> kind.mark
        swiftKey && !more -> ","
        else -> null
    }

    /** A web address field's letters page has ".com" where the period is: the ending most addresses take. The plain
     * period is what holding the key selects ([periodHolds]). */
    val domainKey: Boolean get() = !symbols && pad == null && kind == FieldKind.Url
    val periodText: String get() = if (domainKey) DOMAIN else "."
    /** What holding the period shows on the letters: the usual marks, with the period in the comma's place (the one a
     * still hold selects) where the key itself types ".com". */
    fun periodHolds(usual: List<List<String>>): List<List<String>> =
        if (domainKey) usual.map { row -> row.map { if (it == "," || it == "،") "." else it } } else usual

    /** Ten cells. SwiftKey's second symbols page adds its four marks after space. */
    val bottom: List<Pair<BottomKey, Float>> get() = buildList {
        add(BottomKey.Mode to KeyboardMetrics.MODE)
        if (!symbols || !swiftKey) add(BottomKey.Emoji to 1f)
        if (fieldMark != null) add(BottomKey.Mark to 1f)
        val period = if (bottomMarks.isNotEmpty()) 0f else if (domainKey) KeyboardMetrics.DOMAIN else 1f
        val used = sumOf { it.second.toDouble() }.toFloat()
        add(BottomKey.Space to 10f - used - KeyboardMetrics.ENTER - period - bottomMarks.length)
        if (period > 0) add(BottomKey.Period to period)
        add(BottomKey.Enter to KeyboardMetrics.ENTER)
    }

    /** Row 1's digit corner hint, or none while the number row already shows the digit, and none on Arabic's
     * letters: Arabic's row-1 keys hold their hamza seats and forms first, as Apple's Arabic keyboard's do. */
    fun hint(row: Int, index: Int): Char? =
        if (digits != null || arabic) null else KeyboardLetters.digit(row, index, digitSet)
}

/** Fixed sizes in dp for the strip, tools and pads. Key rows scale with width ([KeyRows]). */
internal object KeyboardMetrics {
    const val SIDE = 1.9f
    const val GAP = 5.33f
    const val STRIP_LANDSCAPE = 38f
    const val BOTTOM_LANDSCAPE = 2f
    const val CORNER = 7f
    /** The Hex key's target at the strip's trailing end: its centre is where Gboard's mic is. */
    const val HEX_KEY = 42.7f
    /** The Hex key's circle when pressed or dictating, and the recording bar's height. */
    const val PILL = 34f
    const val MARK = 24f
    const val MENU_ROWS = 4
    /** A slide on space moves the cursor one character after this much travel, then one more each step
     * (Gboard: about 45 px and 33 px on a 2.625 density Pixel 8). */
    const val CURSOR_START = 17f
    const val CURSOR_STEP = 12.6f
    /** A slide left from delete selects a word after this much travel, one more each step; a press
     * that went further than the cancel distance deletes nothing on its own (Gboard: about 140 px,
     * 95 px, and under 107 px on the Pixel 8). Held still, delete repeats every 50 ms after 400 ms. */
    const val DELETE_START = 53f
    const val DELETE_STEP = 36f
    const val DELETE_CANCEL = 32f
    const val DELETE_REPEAT_DELAY = 400L
    const val DELETE_REPEAT_EVERY = 50L
    /** A key held this long shows what it holds (Gboard's long press: between 300 and 350 ms). */
    const val HOLD_MS = 300L
    /** A key held still this long dictates, as the Hex key does (SwiftKey layout's emoji key). */
    const val TALK_HOLD_MS = 350L
    /** Gboard's pads: 53.3 dp keys on the letters' 58.9 dp rows (a 5.7 dp gap between rows). */
    const val PAD_ROW_GAP = 5.7f
    /** Gboard ticks again as a key lifts when it was held at least this long. */
    const val RELEASE_TICK_MS = 200L

    const val MODE = 1.5f
    const val ENTER = 1.5f
    /** The ".com" key of a web address field, in cells. */
    const val DOMAIN = 1.5f
    /** The emoji grid's cell, as Gboard's (a 45 dp row pitch, nine across in portrait). */
    const val EMOJI_CELL = 45f
    const val EMOJI_CELL_LANDSCAPE = 38f
    /** The emoji picker's own category bar above the grid, and a category's title in it. */
    const val EMOJI_HEADER = 42f
    const val EMOJI_TITLE = 24f
    /** Gboard's emoji panel stands this much taller than its keyboard (Pixel 8 emulator: 325 px). */
    const val EMOJI_GROW = 124f

    /** Cells across the letter rows: the longer of rows 1 and 2. */
    fun columns(lines: List<String>) = maxOf(lines[0].length, lines[1].length)
    /** Shift and delete (or the symbol pages' switch) beside row 3's keys, in that row's cells. */
    fun sideWidth(page: KeyboardPage, lines: List<String>): Float =
        if (page.symbols) 1.5f else (columns(lines) - lines[2].length) / 2f
}
