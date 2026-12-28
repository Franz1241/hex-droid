package com.hex.droid.speech

import android.app.LocaleManager
import android.content.Context
import android.content.res.Resources
import android.os.Build
import java.util.Locale

internal enum class Style { Polished, Casual, Notes, Verbatim }
/** A keyboard layout's language: its keys, accents and typing model. Dictation languages are
 * [DictationLanguage]; a language can be dictated without a layout of its own, and a layout can have keys
 * without a typing model of its own yet ([hasModel] false): Русский's ЙЦУКЕН, Magyar's QWERTZ, Svenska's
 * QWERTY, Türkçe's Q and Arabic type literally. Korean composes syllables without a typing model. */
internal enum class Spoken(val code: String, val label: String, val hasModel: Boolean = true) {
    English("en", "English"), Spanish("es", "Español"), German("de", "Deutsch"), Norwegian("no", "Norsk"),
    French("fr", "Français"), Italian("it", "Italiano"), Portuguese("pt", "Português"),
    Russian("ru", "Русский", hasModel = false), Hungarian("hu", "Magyar", hasModel = false),
    Swedish("sv", "Svenska", hasModel = false), Turkish("tr", "Türkçe", hasModel = false),
    // Several languages at once on Spanish's keys: one typing model of them all (auto.hextm) read for the ones in
    // Languages I use ([LanguagesISpeak.typed]), so none's words are another's typos and the language is never switched.
    // Never listed or pinned: it is what the keys are while no layout is.
    Automatic("auto", "Automatic"),
    // Apple's Arabic keyboard's rows and holds, as iPhone Hex draws them (iOS KeyboardLanguage.swift, #2433):
    // Arabic writes without capitals, so shift types the same letters, and its digits are Eastern Arabic.
    Arabic("ar", "العربية", hasModel = false),
    // Apple's Korean 두벌식 rows, as iPhone Hex draws them (#2339): shift doubles ㅂㅈㄷㄱㅅ and gives ㅒ ㅖ.
    Korean("ko", "한국어", hasModel = false);

    // Whisper calls Bokmål "no"; the keyboard and its model use BCP 47 "nb".
    val layoutCode get() = if (this == Norwegian) "nb" else code
    companion object {
        fun matching(code: String?): Spoken? = when (code) {
            "no", "nb", "nn" -> Norwegian
            // English + Español, a layout of its own before Automatic wrote both.
            "enes" -> Automatic
            else -> entries.firstOrNull { it.code == code }
        }
        fun available(): List<Spoken> = entries - Automatic
    }
}

/** What Whisper is asked to transcribe ([code], Whisper's name for it) and the layout the
 * keyboard follows while it is the dictation language, when there is one. */
internal enum class DictationLanguage(val code: String, val label: String, val layout: Spoken?) {
    English("en", "English", Spoken.English), Spanish("es", "Español", Spoken.Spanish),
    German("de", "Deutsch", Spoken.German), Norwegian("no", "Norsk", Spoken.Norwegian),
    French("fr", "Français", Spoken.French), Italian("it", "Italiano", Spoken.Italian), Dutch("nl", "Nederlands", null),
    // One entry for Brazil and Portugal: Whisper has a single "pt", and Hex has no regional rules. Its typing
    // model is Brazil's, with Portugal's spellings among its real words (benchmark/typing/README.md).
    Portuguese("pt", "Português", Spoken.Portuguese),
    // Polish has no layout of its own yet: its letters are held on the English keys. Russian has its ЙЦУКЕН
    // keys, Hungarian its QWERTZ, Swedish its QWERTY and Turkish its Q, but none of them has a typing model yet, so
    // their letters type as tapped.
    Polish("pl", "Polski", null), Russian("ru", "Русский", Spoken.Russian), Hungarian("hu", "Magyar", Spoken.Hungarian),
    Swedish("sv", "Svenska", Spoken.Swedish), Turkish("tr", "Türkçe", Spoken.Turkish),
    // One entry for Mandarin in either script: Whisper has a single "zh". No layout or typing model: the text goes in as
    // the model writes it, and Polished closes it with "。" (SpokenText's ideographic ending).
    Chinese("zh", "中文", null),
    // Indonesian is typed on the English keys, with no typing model of its own yet, as Polski is. Its name is the one
    // Android gives it in its own language.
    Indonesian("id", "Indonesia", null);

    companion object {
        fun matching(code: String?): DictationLanguage? = when (code) {
            "no", "nb", "nn" -> Norwegian
            // Android's Locale still names Indonesian by its legacy ISO 639 code, "in".
            "in" -> Indonesian
            else -> entries.firstOrNull { it.code == code }
        }
        /** The languages a layout writes that Hex dictates: one, or two for a phone that had chosen English + Español. */
        fun of(keyboard: Spoken?): List<DictationLanguage> =
            if (keyboard == Spoken.Automatic) listOf(English, Spanish) else entries.filter { keyboard != null && it.layout == keyboard }
        /** Automatic: the keyboard's layout when one is chosen there, as iPhone dictation follows the
         * keyboard's language (of a layout's two, the one the phone lists first), else the first of the phone's
         * languages Hex dictates, else English. */
        fun automatic(keyboard: Spoken?, system: List<String>): DictationLanguage {
            val own = of(keyboard)
            val phone = system.mapNotNull(::matching)
            return phone.firstOrNull { it in own } ?: own.firstOrNull() ?: phone.firstOrNull() ?: English
        }
        /** Recent languages first: how many hand-picked languages lead the Hex menu's Language page. */
        const val RECENT_LIMIT = 3
        /** The order with Recent languages first: [recent] (newest first), then every other language in its usual order. */
        fun recentFirst(recent: List<DictationLanguage>): List<DictationLanguage> = (recent + entries).distinct()
        /** [recent] once [picked] was chosen by hand: it moves to the front, kept once, at most [RECENT_LIMIT]. */
        fun recorded(recent: List<DictationLanguage>, picked: DictationLanguage): List<DictationLanguage> =
            (listOf(picked) + recent).distinct().take(RECENT_LIMIT)
    }
}

/** What setup says about the dictation language: [spoken], the phone's first language in its own name when Hex can't
 * dictate it ([unsupported]), and the phone's other languages Hex dictates, a hold of the space bar away ([others]).
 * A language chosen in Settings or a pinned layout is the reason itself ([automatic] false), so neither carries the rest. */
internal data class PhoneLanguage(val spoken: DictationLanguage, val unsupported: String? = null,
                                  val others: List<DictationLanguage> = emptyList(), val automatic: Boolean = true,
                                  /** Automatic listens for the language: the languages it chooses among, when several. */
                                  val listensAmong: List<DictationLanguage> = emptyList())

/** The phone's languages, in the person's order: Android's system list, never Hex's own App language. From Android 13
 * an app language is folded into the process's configuration, Resources.getSystem()'s included, so only
 * LocaleManager still has the system's own list. */
internal fun systemLocales(context: Context): List<Locale> {
    val locales = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
        context.getSystemService(LocaleManager::class.java)?.systemLocales else null) ?: Resources.getSystem().configuration.locales
    return (0 until locales.size()).map { locales[it] }
}

internal fun phoneLanguage(chosen: DictationLanguage?, pinned: Spoken?, system: List<Locale>): PhoneLanguage {
    val spoken = chosen ?: DictationLanguage.automatic(pinned, system.map { it.language })
    if (chosen != null || pinned != null) return PhoneLanguage(spoken, automatic = false)
    val unsupported = system.firstOrNull()?.takeIf { DictationLanguage.matching(it.language) == null }
        ?.let { it.getDisplayLanguage(it).replaceFirstChar { c -> c.titlecase(it) } }?.takeIf { it.isNotEmpty() }
    if (unsupported != null) return PhoneLanguage(spoken, unsupported)
    return PhoneLanguage(spoken, others = system.mapNotNull { DictationLanguage.matching(it.language) }.distinct() - spoken)
}

/** The layout whose typing model the keyboard reads while it isn't Automatic ([SpeechPreferences.typed]): the one pinned in
 * Languages › Keyboard layout, else the dictation language's own. Null when the keys are only English's stand-in for a language with no layout
 * (Nederlands, Polski, 中文, Indonesia): English's next words and autocorrections are not that language's. Null too for a layout
 * with no model of its own yet (Русский), whose letters type as tapped. */
internal fun typingLayout(pinned: Spoken?, spoken: DictationLanguage): Spoken? = (pinned ?: spoken.layout)?.takeIf { it.hasModel }

/** The language a swipe can't be read in, named in the strip's note, as the space bar or Keyboard layout names it:
 * the layout's own when it has no typing model yet (Русский), else the dictation language when no layout is pinned
 * and it has none of its own, so English's word list only stands in for the keys. Null where swipes read a model. */
internal fun swipeUnreadableIn(pinned: Spoken?, spoken: DictationLanguage): String? {
    val layout = pinned ?: spoken.layout
    return when {
        layout == null -> spoken.label
        !layout.hasModel -> layout.label
        else -> null
    }
}

internal data class SpeechOptions(val style: Style, val spoken: DictationLanguage, val clean: Boolean, val translate: Boolean,
                                   val lowercase: Boolean = false, val endWithPeriod: Boolean = true,
                                   val formatLists: Boolean = false, val spokenPunctuation: Boolean = false,
                                   /** Custom terms plus any learned fixed word with a capital: formatting forces
                                    * exactly these spellings, never the plain learned words. */
                                   val vocabulary: List<String> = emptyList(), val fastEnglish: Boolean = false,
                                   /** Learn from my fixes' active fixes, applied to the raw transcript. */
                                   val fixes: List<DictationFix> = emptyList(),
                                   /** Whether learning was on when the dictation started; its tracking is keyboard-only. */
                                   val learnFixes: Boolean = false,
                                   /** What the recognizers hear: [vocabulary] unless learning adds words.
                                    * Never used as forced spellings. */
                                   val hints: List<String> = emptyList(),
                                   /** Custom vocabulary's Word replacements, applied before learned fixes. */
                                   val replacements: List<WordReplacement> = emptyList(),
                                   /** What Automatic chooses among ([LanguagesISpeak], the main languages first): empty
                                    * unless Automatic is chosen with Automatic listens for the language on. One
                                    * candidate, which is [spoken], decodes as it does with detection off. */
                                   val candidates: List<DictationLanguage> = emptyList(),
                                   /** The language last dictated in, which a short unclear dictation leans to ([LanguageRule]). */
                                   val lastUsed: DictationLanguage? = null,
                                   /** Transcription › Cloud's provider, address and model, never its key; null on this phone. */
                                   val cloud: CloudSpeech? = null,
                                   /** Captured with the language so prepare and decode agree even after a settings change. */
                                   val whisper: WhisperModel = WhisperModel.Standard) {
    /** These options for a request that asked to stay on the phone ([asked]: RecognizerIntent.EXTRA_PREFER_OFFLINE). */
    fun offlineIf(asked: Boolean) = if (asked) copy(cloud = null) else this
    /** The languages the standard model may write in. */
    val languages get() = candidates.ifEmpty { listOf(spoken) }
    /** These options once the decode chose [heard] among [candidates]: the text is formatted and inserted in it, and it
     * was translated only when it was Spanish (whisper-language-choice.patch transcribes any other). */
    fun writtenIn(heard: DictationLanguage) = copy(spoken = heard, translate = translate && heard == DictationLanguage.Spanish)
    /** Whisper's prompt and Parakeet's vocabulary. A translated dictation gets only the custom terms, and off
     * the recognizer’s hints are the terms exactly as they always were. */
    val recognitionHints get() = if (!learnFixes || translate) vocabulary else hints
}

/** The recognizers' hints: the custom terms alone unless learning is on and the dictation isn't translated,
 * then the terms and the learned spellings, deduplicated and capped. */
internal fun recognitionHints(terms: List<String>, learned: List<DictationFix>, learning: Boolean, translated: Boolean) =
    if (learning && !translated) DictationFixes.hints(terms, learned) else terms

/** The spellings formatting forces: the custom terms, and only learned words that carry a capital. A plain
 * learned word ("there") is a hint, never a spelling, so it cannot rewrite another word that sounds the same. */
internal fun forcedSpellings(terms: List<String>, learned: List<DictationFix>, learning: Boolean, translated: Boolean) =
    if (!learning || translated) terms else terms + DictationFixes.spellings(learned)

/** A single eligible language makes cleanup useful when Automatic can choose several. */
internal fun cleanupAvailable(style: Style, languages: List<DictationLanguage>) =
    style != Style.Verbatim && languages.any { SpokenCleanup.supports(it.code) }

internal class SpeechPreferences(private val context: Context) {
    private val prefs = context.getSharedPreferences("speech", Context.MODE_PRIVATE)
    var continueDictation: Boolean
        get() = prefs.getBoolean("continueDictation", true)
        set(value) { prefs.edit().putBoolean("continueDictation", value).apply() }
    var keepDictations: Boolean
        get() = prefs.getBoolean("keepDictations", true)
        set(value) {
            prefs.edit().putBoolean("keepDictations", value).apply()
            if (!value) RecentDictations.clear(context)
        }
    private val fixes by lazy { DictationFixStore(context) }
    var style: Style
        get() = Style.entries.firstOrNull { it.name == prefs.getString("style", null) } ?: Style.Polished
        set(value) { prefs.edit().putString("style", value.name).apply() }
    // Null means Automatic; never save the resolved locale over that choice. A language picked by hand is also kept as
    // "picked": Automatic counts it once it is chosen again, until Languages I use is set.
    var language: DictationLanguage?
        get() = DictationLanguage.matching(prefs.getString("spoken", null))
        set(value) {
            val edit = prefs.edit().putString("spoken", value?.code)
            if (value != null) edit.putString("picked", value.code).putString("lastUsed", value.code)
            edit.apply()
        }
    /** The language of the last dictation Automatic chose one for, or picked by hand since: a code, never what was said. */
    var lastUsed: DictationLanguage?
        get() = DictationLanguage.matching(prefs.getString("lastUsed", null))
        set(value) { if (value != lastUsed) prefs.edit().putString("lastUsed", value?.code).apply() }
    private val chosenLanguages get() = LanguagesISpeak.decode(prefs.getString("languages", null))
    /** Settings › Languages › Languages I use, the main ones first: as chosen there, else as the keyboard and the phone say.
     * Choosing several enables automatic language detection. */
    var languagesISpeak: List<DictationLanguage>
        get() = LanguagesISpeak.of(chosenLanguages, automaticLanguage, phoneLanguages(), DictationLanguage.matching(prefs.getString("picked", null)), layout)
        set(value) {
            val edit = prefs.edit().putString("languages", LanguagesISpeak.encode(value))
            if (value.size > 1) edit.putBoolean("listenForLanguage", true)
            edit.apply()
        }
    /** Recent languages first: the languages last picked by hand in the Hex menu, newest first.
     * Only language codes; recorded only while Recent languages first is on and kept while it is off. */
    var recentLanguages: List<DictationLanguage>
        get() = prefs.getString("recentLanguages", null)?.split(',').orEmpty()
            .mapNotNull { DictationLanguage.matching(it) }.distinct().take(DictationLanguage.RECENT_LIMIT)
        set(value) { prefs.edit().putString("recentLanguages", value.joinToString(",") { it.code }).apply() }
    // Languages › Keyboard layout when chosen there (null while the layout follows dictation).
    private val typing = context.getSharedPreferences("typing", Context.MODE_PRIVATE)
    private fun phoneLanguages() = systemLocales(context).map { it.language }
    /** The language Automatic dictates in without listening: the keyboard's layout's, else the phone's, else the first of
     * Languages I use when that is chosen and has neither. */
    val automaticLanguage: DictationLanguage
        get() = LanguagesISpeak.standing(chosenLanguages, DictationLanguage.automatic(layout, phoneLanguages()))
    private val layout get() = Spoken.matching(typing.getString("layout", null))
    /** The languages the keys type at once while no layout is pinned, the main ones first ([LanguagesISpeak.typed]): empty
     * when they follow the dictation language instead. */
    val typed: List<DictationLanguage>
        get() {
            val phone = phoneLanguages(); val chosen = chosenLanguages
            val standing = LanguagesISpeak.standing(chosen, DictationLanguage.automatic(layout, phone))
            return LanguagesISpeak.typed(LanguagesISpeak.of(chosen, standing, phone, DictationLanguage.matching(prefs.getString("picked", null)), layout),
                language ?: standing, chosen.isNotEmpty())
        }
    val spoken: DictationLanguage
        get() = language ?: automaticLanguage
    /** What setup's Language row says: what Automatic dictates in and why, from the same languages. */
    val phoneLanguage: PhoneLanguage
        get() = phoneLanguage(language, layout.takeIf { it != Spoken.Automatic }, systemLocales(context))
            .copy(listensAmong = candidates.takeIf { it.size > 1 } ?: emptyList())
    // Automatic listens for the language, on by default, with Faster English dictation too: that one takes a
    // dictation only when English is the one language it can be in ([engineFor]).
    var listenForLanguage: Boolean
        get() = prefs.getBoolean("listenForLanguage", true)
        set(value) { prefs.edit().putBoolean("listenForLanguage", value).apply() }
    /** What Automatic chooses among, whether or not it is the language chosen now: [automaticLanguage] alone with
     * detection off. */
    val automaticCandidates: List<DictationLanguage>
        get() = if (listenForLanguage) languagesISpeak else listOf(automaticLanguage)
    /** What a dictation chooses among now ([SpeechOptions.candidates]): empty unless Automatic is chosen with detection on. */
    val candidates: List<DictationLanguage>
        get() = if (language != null || !listenForLanguage) emptyList() else automaticCandidates
    /** Whether Translate what I say applies: Spanish is the dictation language, or one Automatic chooses among. */
    val translatable get() = DictationLanguage.Spanish in candidates.ifEmpty { listOf(spoken) }
    val canClean get() = cleanupAvailable(style, candidates.ifEmpty { listOf(spoken) })
    var clean: Boolean
        get() = prefs.getBoolean("clean", true)
        set(value) { prefs.edit().putBoolean("clean", value).apply() }
    var translation: Boolean
        get() = prefs.getBoolean("translation", false)
        set(value) { prefs.edit().putBoolean("translation", value).apply() }
    // Settings › Dictation › Lowercase: everything dictation writes, after the style.
    var lowercase: Boolean
        get() = prefs.getBoolean("lowercase", false)
        set(value) { prefs.edit().putBoolean("lowercase", value).apply() }
    // Off, no line ends with a full stop; "?" and "!" stay.
    var endWithPeriod: Boolean
        get() = prefs.getBoolean("endWithPeriod", true)
        set(value) { prefs.edit().putBoolean("endWithPeriod", value).apply() }
    // Say "first, second" or "bullet" for a list (English and Spanish).
    var formatLists: Boolean
        get() = prefs.getBoolean("formatLists", true)
        set(value) { prefs.edit().putBoolean("formatLists", value).apply() }
    // Say "comma" or "question mark" for the mark.
    var spokenPunctuation: Boolean
        get() = prefs.getBoolean("spokenPunctuation", true)
        set(value) { prefs.edit().putBoolean("spokenPunctuation", value).apply() }
    // Custom vocabulary: names and terms spelled your way, kept even while the switch is off.
    var customVocabulary: Boolean
        get() = prefs.getBoolean("customVocabulary", false)
        set(value) { prefs.edit().putBoolean("customVocabulary", value).apply() }
    var vocabularyTerms: List<String>
        get() = prefs.getString("vocabularyTerms", null)?.split('\n').orEmpty().filter(String::isNotEmpty)
        set(value) { prefs.edit().putString("vocabularyTerms", VocabularySpelling.sanitize(value).joinToString("\n")).apply() }
    // Custom vocabulary › Word replacements, kept even while the switch is off.
    var wordReplacements: List<WordReplacement>
        get() = WordReplacements.decode(prefs.getString("wordReplacements", null).orEmpty())
        set(value) { prefs.edit().putString("wordReplacements", WordReplacements.encode(WordReplacements.valid(value))).apply() }
    var whisper: WhisperModel
        get() = WhisperModel.selected(prefs.getString("whisperModel", null))
        set(value) {
            if (value == whisper) return
            prefs.edit().putString("whisperModel", value.id).apply()
            SpeechModel.releaseSoon()
        }
    // Faster English dictation, off by default: English dictations use the downloaded faster model once it is there.
    var fastEnglish: Boolean
        get() = prefs.getBoolean("fastEnglish", false)
        set(value) { prefs.edit().putBoolean("fastEnglish", value).apply() }
    // Faster English dictation turned off by hand (its switch or Delete download): Pick the English model for this
    // phone never turns it on again. Kept when automatic model selection is turned off.
    var fastEnglishOffByHand: Boolean
        get() = prefs.getBoolean("fastEnglishOffByHand", false)
        set(value) { prefs.edit().putBoolean("fastEnglishOffByHand", value).apply() }
    // Pick the English model for this phone, off by default (ModelChoice).
    var pickModel: Boolean
        get() = prefs.getBoolean("pickModel", false)
        set(value) { prefs.edit().putBoolean("pickModel", value).apply() }
    // Learn from my fixes: learn from dictation edits and apply what was learned, on by default in this fork.
    var learnFixes: Boolean
        get() = prefs.getBoolean("learnFixes", true)
        set(value) { prefs.edit().putBoolean("learnFixes", value).apply() }
    // Dictation sounds, off by default (DictationSounds); the chosen set is kept when disabled.
    var dictationSounds: Boolean
        get() = prefs.getBoolean("dictationSounds", false)
        set(value) { prefs.edit().putBoolean("dictationSounds", value).apply() }
    var soundSet: SoundSet
        get() = SoundSet.matching(prefs.getString("soundSet", null))
        set(value) { prefs.edit().putString("soundSet", value.name).apply() }
    // Settings › Dictation › Transcription: on this phone unless Cloud is chosen. The provider, Custom's address and each
    // provider's model are kept while it is off; the API keys are never here (CloudKeys).
    var cloudOn: Boolean
        get() = prefs.getBoolean("cloud", false)
        set(value) { prefs.edit().putBoolean("cloud", value).apply() }
    var cloudProvider: CloudProvider
        get() = CloudProvider.matching(prefs.getString("cloudProvider", null))
        set(value) { prefs.edit().putString("cloudProvider", value.name).apply() }
    /** Custom's address as typed, usable or not ([cloudBase] decides); the other providers' are fixed. */
    var cloudAddress: String
        get() = prefs.getString("cloudAddress", null).orEmpty()
        set(value) { prefs.edit().putString("cloudAddress", value.trim()).apply() }
    /** [provider]'s model; an empty one goes back to the provider's own. */
    fun cloudModel(provider: CloudProvider) = prefs.getString("cloudModel" + provider.name, null) ?: provider.model
    fun setCloudModel(provider: CloudProvider, model: String) {
        val name = model.filterNot { it.isISOControl() }.trim()
        prefs.edit().putString("cloudModel" + provider.name, name.takeIf { it.isNotEmpty() && it != provider.model }).apply()
    }
    /** What Cloud sends to, whether or not it is on. */
    val cloudChoice: CloudSpeech
        get() = cloudProvider.let {
            CloudSpeech(it, if (it == CloudProvider.Custom) cloudBase(cloudAddress) else it.base, cloudModel(it))
        }
    fun options(nextEnglish: Boolean?): SpeechOptions {
        val among = candidates
        val translated = translates(translation, among.ifEmpty { listOf(spoken) }, nextEnglish)
        // A translated dictation is English the model wrote: nothing learned applies to it, and it hints nothing.
        val learned = if (learnFixes && !translated) fixes.active() else emptyList()
        val terms = if (customVocabulary) vocabularyTerms else emptyList()
        // Formatting forces the spellings in vocabulary. Learned words join it only when they carry a capital,
        // as iOS's spellings do; their other words are recognition hints alone.
        val vocabulary = forcedSpellings(terms, learned, learnFixes, translated)
        return SpeechOptions(style, spoken, clean, translated, lowercase, endWithPeriod, formatLists, spokenPunctuation,
            vocabulary, fastEnglish, learned, learnFixes, recognitionHints(terms, learned, learnFixes, translated),
            if (customVocabulary) wordReplacements else emptyList(), among, lastUsed,
            if (cloudOn) cloudChoice else null, whisper)
    }
}
