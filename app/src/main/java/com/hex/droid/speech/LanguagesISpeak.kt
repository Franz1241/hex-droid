package com.hex.droid.speech

import com.hex.droid.typing.AUTOMATIC_LANGUAGES

/** Settings › Dictation › Languages I use: the languages Automatic writes in, each dictation in the one spoken, in the
 * order they were picked. The first [MAIN] are the main ones ([LanguageRule]). The keyboard's Automatic layout types the
 * same set ([typed]). Nothing here reads Android: [SpeechPreferences.languagesISpeak] is what is in force. */
internal object LanguagesISpeak {
    const val MAIN = 2

    /** The set in force: the languages [chosen] by hand, else [derived]'s. */
    fun of(chosen: List<DictationLanguage>, keyboard: DictationLanguage, system: List<String>, picked: DictationLanguage?,
           layout: Spoken?): List<DictationLanguage> = chosen.distinct().ifEmpty { derived(keyboard, system, picked, layout) }

    /** The set until one is chosen: the keyboard's language ([DictationLanguage.automatic]'s), the phone's others Hex dictates
     * in the phone's order, then the last one picked by hand. Bokmål and Nynorsk are one; Danish, which Hex doesn't dictate,
     * never counts. A [layout] of two languages is those two first. One language alone, on a phone or layout in
     * English or Spanish, becomes both: told to write English, Whisper turns Spanish speech into English. */
    fun derived(keyboard: DictationLanguage, system: List<String>, picked: DictationLanguage?, layout: Spoken? = null): List<DictationLanguage> {
        val own = DictationLanguage.of(layout)
        val phone = system.mapNotNull(DictationLanguage::matching)
        if (own.size > 1) return (listOf(keyboard) + own + phone + listOfNotNull(picked)).distinct()
        val all = (listOf(keyboard) + phone + listOfNotNull(picked)).distinct()
        val both = listOf(DictationLanguage.English, DictationLanguage.Spanish)
        return if (all.size == 1 && (own + phone).any { it in both }) (all + both).distinct() else all
    }

    /** The languages the keyboard's Automatic layout types at once, of the set in force, [languages]: those its model has
     * words of, and the dictation language, [spoken], if it is one, the main ones first. Empty when the keys follow the
     * dictation language as a layout of their own: it is one Automatic can't type (Deutsch), fewer than two are left (one
     * language is its own layout's), or the phone's own languages say French first and nobody chose the set ([byHand]
     * false), as its keys are AZERTY's. */
    fun typed(languages: List<DictationLanguage>, spoken: DictationLanguage, byHand: Boolean): List<DictationLanguage> {
        if (spoken.code !in AUTOMATIC_LANGUAGES || (!byHand && languages.firstOrNull() == DictationLanguage.French)) return emptyList()
        return (languages + spoken).filter { it.code in AUTOMATIC_LANGUAGES }.distinct().takeIf { it.size > 1 }.orEmpty()
    }

    /** What Automatic writes in when it has nothing to choose, and the keyboard's keys while no layout is pinned: the
     * [keyboard]'s language when it is one of the [chosen], else the first of them. */
    fun standing(chosen: List<DictationLanguage>, keyboard: DictationLanguage) =
        if (chosen.isEmpty() || keyboard in chosen) keyboard else chosen.first()

    /** [now] with [language] added at the end, or taken out; the last one stays, as Automatic needs a language. */
    fun toggled(now: List<DictationLanguage>, language: DictationLanguage): List<DictationLanguage> =
        if (language !in now) now + language else (now - language).ifEmpty { now }

    fun encode(languages: List<DictationLanguage>) = languages.distinct().joinToString(",") { it.code }
    /** Empty when none was chosen, or nothing stored is a language Hex dictates. */
    fun decode(stored: String?): List<DictationLanguage> =
        stored?.split(',').orEmpty().mapNotNull { DictationLanguage.matching(it) }.distinct()
}

/** Which of [candidates] a dictation is written in, from how likely Whisper finds each: the most likely, once a language past
 * the first [LanguagesISpeak.MAIN] counts [OTHER] as much and, under [SHORT_SAMPLES], the language [last] used counts
 * [LAST_USED] times. So a close call on a word or two stays in the language just spoken, and nothing keeps a language the
 * audio contradicts: neither the keyboard's nor the phone's counts here. Measured in benchmark/README.md, Automatic listens
 * for the language. hexspeech.cpp calls [choose] by its name (proguard-rules.pro keeps it). */
internal class LanguageRule(private val candidates: List<DictationLanguage>, val last: DictationLanguage?) {
    /** The index in [candidates] to write in, given each one's probability among them and the audio's length. */
    fun choose(probabilities: FloatArray, samples: Int): Int {
        var best = 0
        var most = -1f
        for (i in candidates.indices) {
            val weighed = (probabilities.getOrNull(i) ?: 0f) * weight(i, samples)
            if (weighed > most) { best = i; most = weighed }
        }
        return best
    }
    private fun weight(i: Int, samples: Int) =
        (if (i < LanguagesISpeak.MAIN) 1f else OTHER) * (if (samples < SHORT_SAMPLES && candidates[i] == last) LAST_USED else 1f)

    companion object {
        const val OTHER = 0.5f
        const val LAST_USED = 2f
        /** 2 s at 16 kHz. */
        const val SHORT_SAMPLES = 32_000
    }
}

/** Whether a dictation is translated: only with Translate what I say [on], Spanish among the languages it may be in, and
 * Next dictation at Paste in English ([nextEnglish]; null, not touched since, is that, as the menu shows). Whisper then
 * translates it only if Spanish is what it heard. */
internal fun translates(on: Boolean, among: List<DictationLanguage>, nextEnglish: Boolean?): Boolean =
    on && DictationLanguage.Spanish in among && nextEnglish != false
