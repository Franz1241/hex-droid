package com.hex.droid.speech

import com.hex.droid.speech.DictationLanguage.English
import com.hex.droid.speech.DictationLanguage.French
import com.hex.droid.speech.DictationLanguage.German
import com.hex.droid.speech.DictationLanguage.Portuguese
import com.hex.droid.speech.DictationLanguage.Spanish
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings › Dictation › Languages I use: the set Automatic chooses among, which of them a dictation is written in
 * ([LanguageRule]), when one is translated and when the faster English model may take one. */
class LanguagesISpeakTest {
    private val four = listOf(English, Spanish, Portuguese, French)
    private val second = 16_000
    private fun choose(among: List<DictationLanguage>, samples: Int, last: DictationLanguage?, vararg p: Double) =
        among[LanguageRule(among, last).choose(FloatArray(p.size) { p[it].toFloat() }, samples)]
    private fun options(spoken: DictationLanguage = English, among: List<DictationLanguage> = emptyList(), translate: Boolean = false, cloud: CloudSpeech? = null) =
        SpeechOptions(Style.Polished, spoken, clean = false, translate = translate, fastEnglish = true, candidates = among, cloud = cloud)

    @Test fun oneLanguageInEnglishOrSpanishBecomesBoth() {
        // The bug: an English phone's Automatic was English alone, and Whisper told "en" wrote Spanish speech in English.
        assertEquals(listOf(English, Spanish), LanguagesISpeak.derived(English, listOf("en"), null))
        assertEquals(listOf(Spanish, English), LanguagesISpeak.derived(Spanish, listOf("es"), null))
        assertEquals(listOf(Spanish, English), LanguagesISpeak.derived(Spanish, listOf("ja"), null, Spoken.Spanish))
        assertEquals(listOf(English, Spanish, German), LanguagesISpeak.derived(English, listOf("de"), null, Spoken.Automatic))
        // Several stay as they are, and a phone with neither isn't given them.
        assertEquals(listOf(English, German), LanguagesISpeak.derived(English, listOf("en", "de"), null))
        assertEquals(listOf(German), LanguagesISpeak.derived(German, listOf("de"), null))
        assertEquals(listOf(English), LanguagesISpeak.derived(English, listOf("ja"), null))
    }
    @Test fun theChosenLanguagesReplaceThePhones() {
        assertEquals(four, LanguagesISpeak.of(four, German, listOf("de"), German, Spoken.Automatic))
        assertEquals(listOf(English), LanguagesISpeak.of(listOf(English), English, listOf("en", "es"), Spanish, null))
        assertEquals(listOf(English, Spanish), LanguagesISpeak.of(emptyList(), English, listOf("en"), null, null))
        // The keys keep the keyboard's language while it is one of them.
        assertEquals(Spanish, LanguagesISpeak.standing(four, Spanish))
        assertEquals(English, LanguagesISpeak.standing(four, German))
        assertEquals(German, LanguagesISpeak.standing(emptyList(), German))
    }
    @Test fun languagesAreKeptInTheOrderPicked() {
        assertEquals(listOf(English, Spanish, French), LanguagesISpeak.toggled(listOf(English, Spanish), French))
        assertEquals(listOf(Spanish), LanguagesISpeak.toggled(listOf(English, Spanish), English))
        assertEquals(listOf(Spanish), LanguagesISpeak.toggled(listOf(Spanish), Spanish))
        assertEquals("en,es,pt,fr", LanguagesISpeak.encode(four))
        assertEquals(four, LanguagesISpeak.decode("en,es,pt,fr"))
        assertEquals(listOf(Spanish), LanguagesISpeak.decode("xx,es,es,"))
        assertEquals(emptyList<DictationLanguage>(), LanguagesISpeak.decode(null))
        // hexspeech.cpp's arrays hold every language Hex dictates in.
        assertTrue(DictationLanguage.entries.size <= 24)
    }
    @Test fun spanishIsWrittenAsSpanishWhateverCameBefore() {
        val both = listOf(English, Spanish)
        // "Hola, ¿cómo estás?" under a second and a half: the keyboard's English was kept below 99%.
        assertEquals(Spanish, choose(both, second * 3 / 2, English, 0.10, 0.90))
        assertEquals(Spanish, choose(both, second * 3, English, 0.30, 0.70))
        assertEquals(Spanish, choose(both, second * 5, null, 0.06, 0.94))
        assertEquals(English, choose(both, second * 3 / 2, Spanish, 0.90, 0.10))
        assertEquals(English, choose(both, second * 5, Spanish, 0.51, 0.49))
        // The order of the two main languages favours neither.
        assertEquals(Spanish, choose(listOf(Spanish, English), second * 3, English, 0.51, 0.49))
        assertEquals(English, choose(listOf(Spanish, English), second * 3, Spanish, 0.49, 0.51))
    }
    @Test fun anUnclearWordStaysInTheLanguageJustSpoken() {
        val both = listOf(English, Spanish)
        assertEquals(Spanish, choose(both, second, Spanish, 0.60, 0.40))
        assertEquals(English, choose(both, second, English, 0.40, 0.60))
        // With no language used yet, the likelier.
        assertEquals(Spanish, choose(both, second, null, 0.40, 0.60))
        // Only under 2 s.
        assertEquals(Spanish, choose(both, second * 2 - 1, Spanish, 0.60, 0.40))
        assertEquals(English, choose(both, second * 2, Spanish, 0.60, 0.40))
        // The last language is never written when the audio is unclear between two others.
        assertEquals(Spanish, choose(four, second, English, 0.04, 0.50, 0.44, 0.02))
        // One no longer among them counts for nothing.
        assertEquals(Spanish, choose(both, second, German, 0.40, 0.60))
    }
    @Test fun theMainLanguagesWinACloseCall() {
        assertEquals(Spanish, choose(four, second * 3, null, 0.01, 0.40, 0.58, 0.01))
        assertEquals(Portuguese, choose(four, second * 3, Spanish, 0.01, 0.24, 0.74, 0.01))
        assertEquals(French, choose(four, second * 5, English, 0.05, 0.03, 0.02, 0.90))
    }
    @Test fun unusableProbabilitiesStillNameALanguage() {
        assertEquals(English, choose(four, second, null))
        assertEquals(Spanish, choose(four, second * 3, null, Double.NaN, 0.5, 0.2, 0.1))
    }
    @Test fun onlyAskedForSpanishIsTranslated() {
        val both = listOf(English, Spanish)
        // The switch off: never, whatever Next dictation last said.
        for (next in listOf(null, true, false)) assertFalse(translates(false, both, next))
        assertTrue(translates(true, both, null))
        assertTrue(translates(true, listOf(Spanish), true))
        assertFalse(translates(true, both, false))
        assertFalse(translates(true, listOf(English, French), true))
        // Asked for, but another language was heard.
        assertFalse(options(among = four, translate = true).writtenIn(Portuguese).translate)
        assertTrue(options(among = four, translate = true).writtenIn(Spanish).translate)
        assertFalse(options(among = four).writtenIn(Spanish).translate)
    }
    @Test fun theFasterEnglishModelNeverHearsWhatMayBeSpanish() {
        assertEquals(Engine.Standard, engineFor(options(among = LanguagesISpeak.derived(English, listOf("en"), null))))
        assertEquals(Engine.Standard, engineFor(options(among = four)))
        assertEquals(Engine.English, engineFor(options(among = LanguagesISpeak.of(listOf(English), English, listOf("en"), null, null))))
        assertEquals(Engine.English, engineFor(options()))
        assertEquals(Engine.Standard, engineFor(options(Spanish, listOf(Spanish))))
    }
    @Test fun theCloudIsToldTheSameLanguages() {
        val openAi = CloudSpeech(CloudProvider.OpenAI, CloudProvider.OpenAI.base, "gpt-transcribe")
        val groq = CloudSpeech(CloudProvider.Groq, CloudProvider.Groq.base, "whisper-large-v3-turbo")
        val languages = options(among = four).languages
        assertEquals(listOf("en", "es", "pt", "fr"), cloudFields(openAi, CloudRoute.Transcribe, languages, emptyList()).filter { it.first == "languages[]" }.map { it.second })
        // A single `language` would be one forced on the rest: none is named, and the provider detects it.
        assertTrue(cloudFields(groq, CloudRoute.Transcribe, languages, emptyList()).none { it.first == "language" })
        assertEquals(CloudRoute.Transcribe, cloudRoute(options(among = four, cloud = groq)))
    }
}
