package com.hex.droid.typing

import android.content.Context
import android.content.SharedPreferences
import java.security.MessageDigest
import java.util.Base64
import java.util.Locale
import com.hex.droid.keyboard.ClipLifetime
import com.hex.droid.keyboard.CustomHeight
import com.hex.droid.keyboard.HardwareShortcut
import com.hex.droid.keyboard.HeldDeleteWords
import com.hex.droid.keyboard.HoldDelay
import com.hex.droid.keyboard.KeyClick
import com.hex.droid.keyboard.KeyClickTheme
import com.hex.droid.keyboard.KeyVibration
import com.hex.droid.keyboard.KeyboardHeight
import com.hex.droid.keyboard.KeyboardLetters
import com.hex.droid.keyboard.KeyColor
import com.hex.droid.keyboard.HoldSpace
import com.hex.droid.speech.Spoken

internal class TypingPreferences(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences("typing", Context.MODE_PRIVATE))
    init {
        // The old steps were relative to a different grid. Retire just that key once. A saved
        // custom percentage (even with its slider off) is independent of the named step.
        if (prefs.contains("keyboardHeight")) prefs.edit().remove("keyboardHeight").apply()
        // Remove the old gates together. The saved language stays independent of the key arrangement,
        // so Automatic can still use a preferred variant when it follows German or Hungarian speech.
        val obsolete = listOf("arabicLayout", "koreanLayout", "compactGerman", "hungarianQwerty")
        if (obsolete.any(prefs::contains)) {
            val variants = buildSet {
                if (prefs.getBoolean("compactGerman", false)) add(KeyboardLetters.COMPACT_GERMAN)
                if (prefs.getBoolean("hungarianQwerty", false)) add(KeyboardLetters.HUNGARIAN_QWERTY)
            }
            val edit = prefs.edit()
            // A disabled gate left a dormant pin on disk. Keep Automatic in effect in that case.
            val disabled = when (pinnedLayout) {
                Spoken.Arabic -> !prefs.getBoolean("arabicLayout", true)
                Spoken.Korean -> !prefs.getBoolean("koreanLayout", true)
                else -> false
            }
            if (disabled) edit.remove(LAYOUT)
            if (variants.isNotEmpty()) edit.putStringSet(LAYOUT_VARIANTS, variants)
            obsolete.forEach(edit::remove)
            edit.apply()
        }
    }

    val pinnedLayout: Spoken?
        get() = Spoken.matching(prefs.getString(LAYOUT, null))?.takeUnless { it == Spoken.Automatic }
    val layoutVariants: Set<String> get() = prefs.getStringSet(LAYOUT_VARIANTS, null).orEmpty()

    /** Both the language and its preferred keys change in one edit. Other languages keep their keys. */
    fun chooseLayout(language: Spoken?, variant: String? = null) {
        val edit = prefs.edit().putString(LAYOUT, language?.layoutCode)
        val alternative = when (language) {
            Spoken.German -> KeyboardLetters.COMPACT_GERMAN
            Spoken.Hungarian -> KeyboardLetters.HUNGARIAN_QWERTY
            else -> null
        }
        if (alternative != null) edit.putStringSet(LAYOUT_VARIANTS,
            if (alternative == variant) layoutVariants + alternative else layoutVariants - alternative)
        edit.apply()
    }

    /** Auto-capitalisation: shift comes on where the field asks for a capital. On by default. */
    var autoCapitalize: Boolean
        get() = prefs.getBoolean("autoCapitalize", true)
        set(value) { prefs.edit().putBoolean("autoCapitalize", value).apply() }
    var autocorrect: Boolean
        get() = prefs.getBoolean("autocorrect", true)
        set(value) { prefs.edit().putBoolean("autocorrect", value).apply() }
    var suggestSwearWords: Boolean
        get() = prefs.getBoolean(SUGGEST_SWEAR_WORDS, false)
        set(value) { prefs.edit().putBoolean(SUGGEST_SWEAR_WORDS, value).apply() }
    var spatial: Boolean
        get() = prefs.getBoolean("spatial", true)
        set(value) { prefs.edit().putBoolean("spatial", value).apply() }
    /** Swipe typing: slide through a word's letters to type it. On by default, as on iPhone and Gboard. */
    var swipe: Boolean
        get() = prefs.getBoolean("swipe", true)
        set(value) { prefs.edit().putBoolean("swipe", value).apply() }
    var popups: Boolean
        get() = prefs.getBoolean("popups", true)
        set(value) { prefs.edit().putBoolean("popups", value).apply() }
    var haptics: Boolean
        get() = prefs.getBoolean("haptics", true)
        set(value) { prefs.edit().putBoolean("haptics", value).apply() }
    /** Hold a letter for: a Latin letter's accents precede its corner hint by default. */
    var accentFirst: Boolean
        get() = prefs.getBoolean(ACCENT_FIRST, true)
        set(value) { prefs.edit().putBoolean(ACCENT_FIRST, value).apply() }
    /** Symbols on letter keys: letters without a digit also offer their symbol. */
    var letterSymbols: Boolean
        get() = prefs.getBoolean("letterSymbols", false)
        set(value) { prefs.edit().putBoolean("letterSymbols", value).apply() }
    /** Number row: the digits above the letters. On by default. */
    var numberRow: Boolean
        get() = prefs.getBoolean(NUMBER_ROW, true)
        set(value) { prefs.edit().putBoolean(NUMBER_ROW, value).apply() }
    /** Local currency: the phone's own currency on the ?123 page and d's held symbol
     * instead of $. Off by default. */
    var localCurrency: Boolean
        get() = prefs.getBoolean(LOCAL_CURRENCY, false)
        set(value) { prefs.edit().putBoolean(LOCAL_CURRENCY, value).apply() }
    /** Emoji suggestions: the word being typed's emoji in the strip, on by default. */
    var emojiSuggestions: Boolean
        get() = prefs.getBoolean(EMOJI_SUGGESTIONS, true)
        set(value) { prefs.edit().putBoolean(EMOJI_SUGGESTIONS, value).apply() }
    /** Emoji search: a search bar atop the emoji panel, the keys typing into it. On by default. */
    var emojiSearch: Boolean
        get() = prefs.getBoolean(EMOJI_SEARCH, true)
        set(value) { prefs.edit().putBoolean(EMOJI_SEARCH, value).apply() }
    /** Emoji favourites: a row above the picker's grid with the emoji you pin, then the ones you use
     * most. Off by default. */
    var emojiFavourites: Boolean
        get() = prefs.getBoolean(EMOJI_FAVOURITES, false)
        set(value) { prefs.edit().putBoolean(EMOJI_FAVOURITES, value).apply() }
    /** Emoji favourites' pins, in the order they were pinned ([EmojiFavourites]); kept while the setting
     * is off, and only emoji, never what you wrote. */
    var pinnedEmoji: List<String>
        get() = prefs.getString(PINNED_EMOJI, null)?.split(",")?.filter { it.isNotEmpty() }.orEmpty()
        set(value) { prefs.edit().putString(PINNED_EMOJI, value.joinToString(",")).apply() }
    /** Keyboard tools: emoji, clipboard or paste, settings and undo in the strip, on by default. */
    var keyboardTools: Boolean
        get() = prefs.getBoolean(KEYBOARD_TOOLS, true)
        set(value) { prefs.edit().putBoolean(KEYBOARD_TOOLS, value).apply() }
    /** Smart quotes: typographic ’ ‘ “ ” for the quote keys, suggestions and
     * dictation, off by default. */
    var smartQuotes: Boolean
        get() = prefs.getBoolean(SMART_QUOTES, false)
        set(value) { prefs.edit().putBoolean(SMART_QUOTES, value).apply() }
    /** Delete swiped words letter by letter: delete right after a swipe removes one letter
     * instead of taking the word back, as iPhone Hex's experiment (#2323). Off by default. */
    var swipeDeleteLetters: Boolean
        get() = prefs.getBoolean(SWIPE_DELETE_LETTERS, false)
        set(value) { prefs.edit().putBoolean(SWIPE_DELETE_LETTERS, value).apply() }
    /** Delete words when held: a held Delete removes whole words, slowly at first and faster the
     * longer it is held ([com.hex.droid.keyboard.HeldDeleteWords]), as SwiftKey's does (#3007). Off by default. */
    var deleteWords: Boolean
        get() = prefs.getBoolean(DELETE_WORDS, false)
        set(value) { prefs.edit().putBoolean(DELETE_WORDS, value).apply() }
    /** Delete words when held › Initial delay: the gap after the first word, in ms (#3032). Kept
     * while the setting is off. */
    var deleteWordsDelay: Int
        get() = HeldDeleteWords.clampDelay(prefs.getInt(DELETE_WORDS_DELAY, HeldDeleteWords.FIRST_GAP))
        set(value) { prefs.edit().putInt(DELETE_WORDS_DELAY, HeldDeleteWords.clampDelay(value)).apply() }
    /** Delete words when held › Acceleration: how much shorter each next gap is, in % (#3032). Kept
     * while the setting is off. */
    var deleteWordsSpeedup: Int
        get() = HeldDeleteWords.clampSpeedup(prefs.getInt(DELETE_WORDS_SPEEDUP, HeldDeleteWords.SPEEDUP))
        set(value) { prefs.edit().putInt(DELETE_WORDS_SPEEDUP, HeldDeleteWords.clampSpeedup(value)).apply() }
    /** Hold space to move the cursor (#2963), read as [holdSpace]'s choice while none was made, so
     * someone who turned it on keeps the trackpad. The picker takes precedence. */
    private val legacyHoldSpaceCursor: Boolean
        get() = prefs.getBoolean(SPACE_HOLD_CURSOR, false)
    /** SwiftKey words: the words imported from another keyboard's export ([ImportedWords])
     * join your own words in suggestions. Off by default; the imported list stays on the phone while off. */
    var importedWords: Boolean
        get() = prefs.getBoolean(USE_IMPORTED_WORDS, false)
        set(value) { prefs.edit().putBoolean(USE_IMPORTED_WORDS, value).apply() }
    /** Punctuation after autocorrect: a clause mark typed right after an autocorrection or a text
     * replacement on space takes the space it typed, as one does after a pick (#2813). Off by default. */
    var marksTakeFixSpace: Boolean
        get() = prefs.getBoolean(MARKS_TAKE_FIX_SPACE, false)
        set(value) { prefs.edit().putBoolean(MARKS_TAKE_FIX_SPACE, value).apply() }
    /** Space after punctuation: outside URL fields, a clause mark that takes a pick's space (or, with
     * Punctuation after autocorrect, a fix's) puts it back after itself ("here", ",", gives "here, "), and a space typed
     * straight after is swallowed as one after a pick is (#3000). Off by default. */
    var marksKeepSpace: Boolean
        get() = prefs.getBoolean(MARKS_KEEP_SPACE, false)
        set(value) { prefs.edit().putBoolean(MARKS_KEEP_SPACE, value).apply() }
    /** Click when a hold opens: with Haptics on, a held key plays a key press's click the moment its
     * symbols or accents open (#3006). Off by default. */
    var holdClick: Boolean
        get() = prefs.getBoolean(HOLD_CLICK, false)
        set(value) { prefs.edit().putBoolean(HOLD_CLICK, value).apply() }
    /** Tick while sliding: with Haptics on, a space bar slide (or the Hold space trackpad) ticks for
     * each character the cursor moves, and a Delete slide for each word its selection gains or loses (#3453). */
    var slideTicks: Boolean
        get() = prefs.getBoolean(SLIDE_TICKS, true)
        set(value) { prefs.edit().putBoolean(SLIDE_TICKS, value).apply() }
    /** Closing quotes take the space: a " or ” typed while a quote is open in the paragraph takes
     * the space before it, however it got there (#3001). Off by default. */
    var closingQuoteTakesSpace: Boolean
        get() = prefs.getBoolean(CLOSING_QUOTE_TAKES_SPACE, false)
        set(value) { prefs.edit().putBoolean(CLOSING_QUOTE_TAKES_SPACE, value).apply() }
    /** SwiftKey layout: held letter symbols, a one-row period with flicks, dictation on the
     * emoji key and the 123 and {&= pages (#3021). Off by default. */
    var swiftKeyLayout: Boolean
        get() = prefs.getBoolean(SWIFTKEY_LAYOUT, false)
        set(value) { prefs.edit().putBoolean(SWIFTKEY_LAYOUT, value).apply() }
    /** Learn new words: a spelling no dictionary knows that you keep as typed (its chip tapped over a
     * correction, or the correction undone), or leave as typed [TypingMemory.LEARN_AFTER] times, joins Android's
     * personal dictionary ([LearnedWords], #3020). On by default. */
    var learnWords: Boolean
        get() = prefs.getBoolean(LEARN_WORDS, true)
        set(value) { prefs.edit().putBoolean(LEARN_WORDS, value).apply() }
    /** Put words I use first: the strip offers the words and next words you type most ahead of the books'
     * ([WordUse]). On by default. */
    var learnUse: Boolean
        get() = prefs.getBoolean(LEARN_USE, true)
        set(value) { prefs.edit().putBoolean(LEARN_USE, value).apply() }
    /** Adaptive touch: the decoder reads taps with your own key centres once it has learned them
     * ([AdaptiveTouch], kept by [AdaptiveTouchStore]). Off by default. */
    var adaptiveTouch: Boolean
        get() = prefs.getBoolean(ADAPTIVE_TOUCH, false)
        set(value) { prefs.edit().putBoolean(ADAPTIVE_TOUCH, value).apply() }
    /** Looser fast taps: a tap that comes quickly after the last key is read with a wider spread
     * ([FastTaps], #3232). Off by default. */
    var fastTaps: Boolean
        get() = prefs.getBoolean(FAST_TAPS, false)
        set(value) { prefs.edit().putBoolean(FAST_TAPS, value).apply() }
    /** How much wider Looser fast taps reads the fastest taps, as it tuned itself on this phone (0…0.8). */
    var fastTapsGain: Double
        get() = prefs.getFloat(FAST_TAPS_GAIN, FastTaps.START_GAIN.toFloat()).toDouble()
        set(value) { prefs.edit().putFloat(FAST_TAPS_GAIN, value.toFloat()).apply() }
    /** Forgets what Looser fast taps tuned: the gain starts again at [FastTaps.START_GAIN], and nothing is kept. */
    fun forgetFastTapsGain() { prefs.edit().remove(FAST_TAPS_GAIN).apply() }
    /** Letters over the space bar as spaces: several taps on the bottom row's lower half over the space
     * bar in one word, and one ending it, read as the spaces the thumb missed ([SpatialDecoder.decide], #3233). Off by
     * default. */
    var letterSpaces: Boolean
        get() = prefs.getBoolean(LETTER_SPACES, false)
        set(value) { prefs.edit().putBoolean(LETTER_SPACES, value).apply() }
    /** Whole word one key off: a spelling no dictionary knows is also read with all its taps moved by
     * one key ([ShiftedHand], #3378). Off by default. */
    var shiftedWords: Boolean
        get() = prefs.getBoolean(SHIFTED_WORDS, false)
        set(value) { prefs.edit().putBoolean(SHIFTED_WORDS, value).apply() }
    /** Clipboard history: the last texts and images copied, kept on this phone and offered on the
     * Clipboard page ([com.hex.droid.keyboard.ClipboardHistory]). On by default; off, the clipboard is never read for it.
     * It was a lab, off by default, under the same key: a phone that never touched it has nothing saved and gets the new
     * default, and one that turned it off (or on) by hand keeps that choice. */
    var clipboardHistory: Boolean
        get() = prefs.getBoolean(CLIPBOARD_HISTORY, true)
        set(value) {
            // Saved together: a history file from before the switch was last moved is never read again, even if Android
            // stops Hex before the file is deleted.
            if (value != clipboardHistory) {
                val edit = prefs.edit().putBoolean(CLIPBOARD_HISTORY, value).putInt(CLIP_ERA, clipEra + 1)
                if (!value && prefs.contains(SCREENSHOTS_SINCE)) edit.remove(SCREENSHOTS_SINCE)
                edit.apply()
            }
        }
    /** The start of the current opt-in. Catch-up must never import shots from before it. */
    var screenshotsSince: Long
        get() = prefs.getLong(SCREENSHOTS_SINCE, 0L)
        set(value) { prefs.edit().putLong(SCREENSHOTS_SINCE, value).apply() }
    /** Which stretch of Clipboard history being on this is; its file carries the number it was written under. */
    val clipEra: Int get() = prefs.getInt(CLIP_ERA, 0)
    /** Forget unpinned clips after: Never until another is picked; kept while the history is off. */
    var clipLifetime: ClipLifetime
        get() = ClipLifetime.of(prefs.getString(CLIP_LIFETIME, null))
        set(value) { prefs.edit().putString(CLIP_LIFETIME, value.key).apply() }
    /** Offer what I just copied: with Clipboard history and Keyboard tools on, the item copied in the
     * last 2 minutes shows once as a chip in the tools' place ([com.hex.droid.keyboard.JustCopied], #3188). On by default. */
    var offerCopied: Boolean
        get() = prefs.getBoolean(OFFER_COPIED, true)
        set(value) { prefs.edit().putBoolean(OFFER_COPIED, value).apply() }
    /** Clipboard keys: hold the clipboard button to copy, with a Paste shortcut when history is off
     * ([com.hex.droid.keyboard.ClipboardKeys], #4353). Off by default. */
    var clipboardKeys: Boolean
        get() = prefs.getBoolean(CLIPBOARD_KEYS, false)
        set(value) { prefs.edit().putBoolean(CLIPBOARD_KEYS, value).apply() }
    /** Password manager suggestions: Android's inline autofill suggestions in the
     * strip, off by default. Hex shows the service's own chips and never reads them. */
    var passwordManagerSuggestions: Boolean
        get() = prefs.getBoolean(PASSWORD_MANAGER_SUGGESTIONS, false)
        set(value) { prefs.edit().putBoolean(PASSWORD_MANAGER_SUGGESTIONS, value).apply() }
    /** Hex key on the left: the strip's Hex key, ✕ and the recording bar at its left end instead
     * of its right, for the other hand (#2800). Off by default. */
    var hexKeyLeft: Boolean
        get() = prefs.getBoolean(HEX_KEY_LEFT, false)
        set(value) { prefs.edit().putBoolean(HEX_KEY_LEFT, value).apply() }
    /** Hold space: what a still hold of the space bar does ([HoldSpace]). Its slide to move the
     * cursor and a press that types a space are unchanged. The old switch only applies before a choice is made. */
    var holdSpace: HoldSpace
        get() = HoldSpace.of(prefs.getString(HOLD_SPACE, null), legacyHoldSpaceCursor)
        set(value) { prefs.edit().putString(HOLD_SPACE, value.key).apply() }
    /** Volume in the Hex menu: a Volume row that opens Android's own volume panel (#2868).
     * Off by default. */
    var volumeInMenu: Boolean
        get() = prefs.getBoolean(VOLUME_IN_MENU, false)
        set(value) { prefs.edit().putBoolean(VOLUME_IN_MENU, value).apply() }
    /** Recent languages first: the Hex menu's Language page lists the languages last picked there
     * first, after Automatic (#3603). Off by default. */
    var recentLanguagesFirst: Boolean
        get() = prefs.getBoolean(RECENT_LANGUAGES_FIRST, false)
        set(value) { prefs.edit().putBoolean(RECENT_LANGUAGES_FIRST, value).apply() }
    /** Until the new switch is used, honour Silent keys. The old volume switch only selected a level. */
    var soundOnKeypress: Boolean
        get() = prefs.getBoolean(SOUND_ON_KEYPRESS, !prefs.getBoolean("silentKeys", false))
        set(value) { prefs.edit().putBoolean(SOUND_ON_KEYPRESS, value).apply() }
    var keyClickTheme: KeyClickTheme
        get() = KeyClickTheme.matching(prefs.getString(KEY_CLICK_THEME, null))
        set(value) { prefs.edit().putString(KEY_CLICK_THEME, value.folder).apply() }
    /** Keep the old slider value, including its original 50% default if the volume lab was enabled. */
    var keyClickPercent: Int
        get() = KeyClick.clamp(prefs.getInt(KEY_CLICK_PERCENT,
            if (prefs.getBoolean("keyClickVolume", false)) 50 else KeyClick.DEFAULT))
        set(value) { prefs.edit().putInt(KEY_CLICK_PERCENT, KeyClick.clamp(value)).apply() }
    /** Keypress vibration strength: typing taps at [keyVibrationPercent] of the vibrator's range
     * instead of its default tap, on phones with amplitude control (#3319). Off by default. */
    var keyVibration: Boolean
        get() = prefs.getBoolean(KEY_VIBRATION, false)
        set(value) { prefs.edit().putBoolean(KEY_VIBRATION, value).apply() }
    /** Keypress vibration strength's slider, [KeyVibration.MIN]–[KeyVibration.MAX]%; kept while
     * the setting is off. */
    var keyVibrationPercent: Int
        get() = KeyVibration.clamp(prefs.getInt(KEY_VIBRATION_PERCENT, KeyVibration.DEFAULT))
        set(value) { prefs.edit().putInt(KEY_VIBRATION_PERCENT, KeyVibration.clamp(value)).apply() }
    /** The percent typing taps play at, or null for the usual tap (the setting off). */
    val vibrationPercent: Int? get() = if (keyVibration) keyVibrationPercent else null
    /** Voice-only mode: a "voice" subtype other keyboards switch to for dictation
     * alone, off by default. */
    var voiceOnly: Boolean
        get() = prefs.getBoolean(VOICE_ONLY, false)
        set(value) { prefs.edit().putBoolean(VOICE_ONLY, value).apply() }
    /** Voice bar from the Hex menu: the Hex menu's Voice only collapses the keys into a dictation
     * bar in the same field, and its Show keyboard brings them back (#2869). Off by default. */
    var voiceBarFromMenu: Boolean
        get() = prefs.getBoolean(VOICE_BAR_FROM_MENU, false)
        set(value) { prefs.edit().putBoolean(VOICE_BAR_FROM_MENU, value).apply() }
    /** Open as the voice bar: with Voice bar from the Hex menu on, each showing of the keyboard starts
     * as the dictation bar, and Show keyboard brings the keys back until it closes (#3578). Off by default. */
    var voiceBarFirst: Boolean
        get() = prefs.getBoolean(VOICE_BAR_FIRST, false)
        set(value) { prefs.edit().putBoolean(VOICE_BAR_FIRST, value).apply() }
    /** Height: Normal until another step is chosen. */
    var height: KeyboardHeight
        get() = KeyboardHeight.of(prefs.getString(HEIGHT, null))
        set(value) { prefs.edit().putString(HEIGHT, value.key).apply() }
    /** Custom height: the rows at [customHeightPercent] of Normal's step instead of [height]'s (#4077).
     * Off by default. */
    var customHeight: Boolean
        get() = prefs.getBoolean(CUSTOM_HEIGHT, false)
        set(value) { prefs.edit().putBoolean(CUSTOM_HEIGHT, value).apply() }
    /** Custom height's slider, [CustomHeight.MIN]–[CustomHeight.MAX]%: the chosen [height]'s until it
     * is moved, and kept while the setting is off. */
    var customHeightPercent: Int
        get() = CustomHeight.clamp(prefs.getInt(CUSTOM_HEIGHT_PERCENT, height.percent))
        set(value) { prefs.edit().putInt(CUSTOM_HEIGHT_PERCENT, CustomHeight.clamp(value)).apply() }
    /** The rows' step as a share of Normal's: [height]'s, or the slider's with the setting on. */
    val heightShare: Float get() = if (customHeight) customHeightPercent / 100f else height.share
    /** Hold delay: Default (today's timing) until another step is chosen. */
    var holdDelay: HoldDelay
        get() = HoldDelay.of(prefs.getString(HOLD_DELAY, null))
        set(value) { prefs.edit().putString(HOLD_DELAY, value.key).apply() }
    /** Hold delay › Custom's slider, [HoldDelay.CUSTOM_MIN]–[HoldDelay.CUSTOM_MAX] ms (#4070); kept
     * while another step is chosen. */
    var holdDelayCustom: Int
        get() = HoldDelay.clampCustom(prefs.getInt(HOLD_DELAY_CUSTOM, HoldDelay.Custom.millis.toInt()))
        set(value) { prefs.edit().putInt(HOLD_DELAY_CUSTOM, HoldDelay.clampCustom(value)).apply() }
    /** How long a key is held before its accents or symbols show, at the chosen [holdDelay]. */
    val holdKeysMillis: Long get() = holdDelay.keys(holdDelayCustom)
    /** How long the space bar is held before its hold acts, from Android's [system] touch-and-hold delay. */
    fun holdSpaceMillis(system: Long): Long = holdDelay.space(system, holdDelayCustom)
    /** Key colors: the keys in [keyColor]'s colours, off by default. */
    var keyColors: Boolean
        get() = prefs.getBoolean(KEY_COLORS, false)
        set(value) { prefs.edit().putBoolean(KEY_COLORS, value).apply() }
    /** Key colors › Color: Automatic until a theme is chosen; kept while the setting is off. */
    var keyColor: KeyColor
        get() = KeyColor.of(prefs.getString(KEY_COLOR, null))
        set(value) { prefs.edit().putString(KEY_COLOR, value.key).apply() }
    /** The colours the keys are drawn in: [keyColor] while the setting is on, else Automatic. */
    val drawnKeyColor get() = if (keyColors) keyColor else KeyColor.Automatic
    /** Hardware keyboard: with a Bluetooth or USB keyboard attached, Hex keeps a strip with the mic
     * and the suggestions instead of letting Android hide the whole input view, and reads the physical keys' typing
     * through its own autocorrect ([com.hex.droid.keyboard.HardwareKeyboard]). Off by default; off, no physical key is
     * read and the input view is Android's to hide. */
    var hardwareKeyboard: Boolean
        get() = prefs.getBoolean(HARDWARE_KEYBOARD, false)
        set(value) { prefs.edit().putBoolean(HARDWARE_KEYBOARD, value).apply() }
    /** Hardware keyboard › Dictation shortcut (#4262): the physical keyboard's chord that starts and
     * stops a dictation, Ctrl+Space until another is picked; kept while the setting is off. */
    var hardwareShortcut: HardwareShortcut
        get() = HardwareShortcut.of(prefs.getString(HARDWARE_SHORTCUT, null))
        set(value) { prefs.edit().putString(HARDWARE_SHORTCUT, value.key).apply() }
    /** Hardware keyboard › Hold the shortcut to talk (#4262): a dictation the shortcut started while
     * held past the hold delay finishes when it is let go; a tap still leaves it hands-free. Off by default. */
    var hardwareShortcutHold: Boolean
        get() = prefs.getBoolean(HARDWARE_SHORTCUT_HOLD, false)
        set(value) { prefs.edit().putBoolean(HARDWARE_SHORTCUT_HOLD, value).apply() }
    /** Test keyboard on Home: the practice field moves from Keyboard to Home (#2801). Off by default. */
    var testKeyboardOnHome: Boolean
        get() = prefs.getBoolean(TEST_KEYBOARD_ON_HOME, false)
        set(value) { prefs.edit().putBoolean(TEST_KEYBOARD_ON_HOME, value).apply() }

    // Corrections turned down before they were kept readable: only a hash of each pair, which still counts.
    private fun pair(language: String, original: String, replacement: String): String {
        val bytes = (language + "\u0000" + TypingMemory.plain(original) + "\u0000" + TypingMemory.plain(replacement)).toByteArray()
        return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes))
    }
    /** The corrections you undid, newest last, readable so Typing › What Hex has learned can show and delete them. */
    var rejections: List<TypingMemory.Rejected>
        get() = TypingMemory.rejected(prefs.getString(REJECTIONS, null))
        set(value) { prefs.edit().putString(REJECTIONS, TypingMemory.encodeRejected(value)).apply() }
    /** A fix turned down twice. Automatic's are kept as its own whichever languages it types, and one turned down on a
     * layout of any of them counts there too. */
    fun blocked(language: String, original: String, replacement: String): Boolean {
        val languages = listOf(language.substringBefore(':')) + if (isAutomatic(language)) languagesOf(language) else emptyList()
        return TypingMemory.blocks(rejections, languages, original, replacement) ||
            languages.any { prefs.getInt(pair(it, original, replacement), 0) >= TypingMemory.BLOCK_AFTER }
    }
    fun undo(language: String, original: String, replacement: String) {
        rejections = TypingMemory.reject(rejections, language.substringBefore(':'), original, replacement)
    }
    /** How many corrections were turned down before the list was readable, and forgetting them. */
    val unreadableRejections: Int get() = prefs.all.count { (key, value) -> hashed(key, value) }
    fun forgetUnreadableRejections() {
        val edit = prefs.edit()
        for ((key, value) in prefs.all) if (hashed(key, value)) edit.remove(key)
        edit.apply()
    }
    private fun hashed(key: String, value: Any?) = value is Int && key.length == 44 && key.endsWith("=")

    /** Unknown spellings left as typed and still being counted, oldest first. */
    var seenWords: List<TypingMemory.Seen>
        get() = TypingMemory.seen(prefs.getString(SEEN_WORDS, null))
        set(value) { prefs.edit().putString(SEEN_WORDS, TypingMemory.encodeSeen(value)).apply() }
    /** [word] was left as typed once more in [language]: how many times now. */
    fun seen(language: String, word: String): Int {
        val (list, count) = TypingMemory.see(seenWords, language, word)
        if (count > 0) seenWords = list
        return count
    }
    /** [word] is no longer counted: it was learned, or taken off the list. */
    fun unsee(word: String, language: String? = null) {
        val list = seenWords
        val next = TypingMemory.unsee(list, language, word)
        if (next.size != list.size) seenWords = next
    }
    /** Words taken back out of the dictionary: never added again by counting, only when you keep one yourself. */
    var forgottenWords: List<String>
        get() = TypingMemory.forgotten(prefs.getString(FORGOTTEN_WORDS, null))
        set(value) { prefs.edit().putString(FORGOTTEN_WORDS, value.joinToString("\n")).apply() }
    fun forgets(word: String) = TypingMemory.plain(word) in forgottenWords
    fun forgetWord(word: String) { forgottenWords = TypingMemory.forget(forgottenWords, word); unsee(word) }
    fun keepWord(word: String) {
        val list = forgottenWords
        if (TypingMemory.plain(word) in list) forgottenWords = list - TypingMemory.plain(word)
        unsee(word)
    }
    companion object {
        const val SUGGEST_SWEAR_WORDS = "suggestSwearWords"
        const val ACCENT_FIRST = "accentFirst"
        const val NUMBER_ROW = "numberRow"
        const val LOCAL_CURRENCY = "localCurrency"
        const val EMOJI_SUGGESTIONS = "emojiSuggestions"
        const val EMOJI_SEARCH = "emojiSearch"
        const val EMOJI_FAVOURITES = "emojiFavourites"
        const val PINNED_EMOJI = "pinnedEmoji"
        const val KEYBOARD_TOOLS = "keyboardTools"
        const val SMART_QUOTES = "smartQuotes"
        const val SWIPE_DELETE_LETTERS = "swipeDeleteLetters"
        const val DELETE_WORDS = "deleteWords"
        const val DELETE_WORDS_DELAY = "deleteWordsDelay"
        const val DELETE_WORDS_SPEEDUP = "deleteWordsSpeedup"
        const val SPACE_HOLD_CURSOR = "spaceHoldCursor"
        const val MARKS_TAKE_FIX_SPACE = "marksTakeFixSpace"
        const val MARKS_KEEP_SPACE = "marksKeepSpace"
        const val HOLD_CLICK = "holdClick"
        const val SLIDE_TICKS = "slideTicks"
        const val CLOSING_QUOTE_TAKES_SPACE = "closingQuoteTakesSpace"
        const val SWIFTKEY_LAYOUT = "swiftKeyLayout"
        const val LAYOUT = "layout"
        const val LAYOUT_VARIANTS = "layoutVariants"
        const val LEARN_WORDS = "learnWords"
        const val LEARN_USE = "learnUse"
        const val REJECTIONS = "rejections"
        const val SEEN_WORDS = "seenWords"
        const val FORGOTTEN_WORDS = "forgottenWords"
        const val ADAPTIVE_TOUCH = "adaptiveTouch"
        const val FAST_TAPS = "fastTaps"
        const val FAST_TAPS_GAIN = "fastTapsGain"
        const val LETTER_SPACES = "letterSpaces"
        const val SHIFTED_WORDS = "shiftedWords"
        const val USE_IMPORTED_WORDS = "importedWords"
        /** A counter [ImportedWords] bumps whenever the imported list changes, so the keyboard reads it again. */
        const val IMPORTED_WORDS = "importedWordsRevision"
        /** How many imported words are kept, saved with them. */
        const val IMPORTED_WORDS_COUNT = "importedWordsCount"
        const val PASSWORD_MANAGER_SUGGESTIONS = "passwordManagerSuggestions"
        const val CLIPBOARD_HISTORY = "clipboardHistory"
        const val SCREENSHOTS_SINCE = "screenshotsSince"
        const val CLIP_LIFETIME = "clipboardLifetime"
        const val CLIP_ERA = "clipboardEra"
        const val OFFER_COPIED = "offerCopied"
        const val CLIPBOARD_KEYS = "clipboardKeys"
        const val VOICE_ONLY = "voiceOnly"
        const val VOICE_BAR_FROM_MENU = "voiceBarFromMenu"
        const val VOICE_BAR_FIRST = "voiceBarFirst"
        const val HEIGHT = "samsungKeyboardHeight"
        const val CUSTOM_HEIGHT = "customKeyboardHeight"
        const val CUSTOM_HEIGHT_PERCENT = "customKeyboardHeightPercent"
        const val HOLD_DELAY = "holdDelay"
        const val HOLD_DELAY_CUSTOM = "holdDelayCustom"
        const val HEX_KEY_LEFT = "hexKeyLeft"
        const val HOLD_SPACE = "holdSpace"
        const val VOLUME_IN_MENU = "volumeInMenu"
        const val RECENT_LANGUAGES_FIRST = "recentLanguagesFirst"
        const val SOUND_ON_KEYPRESS = "soundOnKeypress"
        const val KEY_CLICK_THEME = "keyClickTheme"
        const val KEY_CLICK_PERCENT = "keyClickPercent"
        const val KEY_VIBRATION = "keyVibration"
        const val KEY_VIBRATION_PERCENT = "keyVibrationPercent"
        const val KEY_COLORS = "keyColors"
        const val KEY_COLOR = "keyColor"
        const val HARDWARE_KEYBOARD = "hardwareKeyboard"
        const val HARDWARE_SHORTCUT = "hardwareShortcut"
        const val HARDWARE_SHORTCUT_HOLD = "hardwareShortcutHold"
        const val TEST_KEYBOARD_ON_HOME = "testKeyboardOnHome"
    }
}
