package com.hex.droid.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WhisperPromptsTest {
    private val en = DictationLanguage.English
    private val es = DictationLanguage.Spanish
    private val fr = DictationLanguage.French
    private val pt = DictationLanguage.Portuguese
    private val options = SpeechOptions(Style.Polished, es, true, false)
    private val english = "Are you ready? Yes, I am. Let's begin. Listen carefully, please. This is the first sentence. Here is another one."
    private val spanish = "¿Estás listo? Sí, ya estoy. Vamos a empezar. Escucha con atención, por favor. Esta es la primera frase. Aquí hay otra."
    private fun prompts(o: SpeechOptions, samples: Int = 80_000) = WhisperPrompts(o, samples).byLanguage?.toList()

    @Test fun fixedAndAutomaticKeepCandidateOrder() {
        assertEquals(listOf(spanish), prompts(options))
        assertEquals(listOf(english), prompts(options.copy(spoken = en)))
        assertEquals(listOf(null, english, null, spanish),
            prompts(options.copy(candidates = listOf(pt, en, fr, es), lastUsed = es)))
        assertEquals(listOf(spanish, english), prompts(options.copy(candidates = listOf(es, en), lastUsed = en)))
        assertNull(prompts(options.copy(candidates = listOf(pt, fr))))
    }

    @Test fun noExampleOnShortOrTimestampedAudioOrForOtherStyles() {
        assertNull(prompts(options, 63_999))
        assertEquals(listOf(spanish), prompts(options, 64_000))
        assertEquals(listOf(spanish), prompts(options, 480_000))
        assertNull(prompts(options, 480_001))
        assertNull(prompts(options.copy(translate = true)))
        for (style in Style.entries - Style.Polished) assertNull(prompts(options.copy(style = style)))
    }

    @Test fun actualFallbackModelDecidesWhetherToUseAnExample() {
        val maximum = options.copy(whisper = WhisperModel.Maximum)
        for (model in WhisperModel.entries)
            assertEquals(spanish, WhisperPrompts(maximum, 80_000, model).byLanguage?.single())
        assertNull(WhisperPrompts(maximum, 80_000, model = null).byLanguage)
        assertEquals("Hex.", WhisperPrompts(maximum.copy(vocabulary = listOf("Hex")), 80_000, model = null).byLanguage?.single())
    }

    @Test fun termsKeepCaseOrderAndPriorityAndCloudKeepsPlainList() {
        val terms = listOf("iPhone", "São Paulo", "teclado")
        val fixed = options.copy(vocabulary = terms)
        val original = "iPhone, São Paulo, teclado"
        assertEquals(original, whisperPrompt(terms))
        assertEquals(List(4) { "$original." }, prompts(fixed.copy(candidates = listOf(es, en, pt, fr))))
        assertEquals(listOf("$original."), prompts(fixed, 10_000))
        assertEquals(listOf(original), prompts(fixed.copy(translate = true)))
        assertEquals(listOf(original), prompts(fixed.copy(style = Style.Verbatim)))
        assertEquals(listOf(original, "$original."), prompts(fixed.copy(candidates = listOf(DictationLanguage.Chinese, es))))
        for (term in listOf("Acme Inc.", "¿Listo?", "¡Ya!", "好了。"))
            assertEquals(listOf(term), prompts(options.copy(vocabulary = listOf(term))))
    }

    @Test fun learnedHintsAndTranslationRespectExistingRules() {
        val learned = options.copy(vocabulary = listOf("Hex"), learnFixes = true, hints = listOf("Hex", "there"))
        assertEquals(listOf("Hex, there."), prompts(learned))
        assertEquals(listOf("Hex."), prompts(learned.copy(learnFixes = false)))
        assertEquals(listOf("Hex"), prompts(learned.copy(translate = true)))
    }

    @Test fun echoedSentencesTriggerOneUnpromptedRetryIncludingWhenActuallySpoken() {
        val automatic = WhisperPrompts(options.copy(candidates = listOf(es, en)), 80_000)
        for (echo in listOf("ARE YOU READY", "Eso es todo. Aquí hay otra.", "sí ya estoy", "Let’s begin.")) {
            val calls = mutableListOf<Boolean>()
            val result = automatic.decode({ false }) {
                calls += it != null
                if (it != null) echo else "Are you ready?"
            }
            assertEquals(listOf(true, false), calls)
            assertEquals("Are you ready?", result)
        }
    }

    @Test fun noExtraDecodeForVocabularyCancellationPartialMatchOrFailure() {
        for ((o, text) in listOf(options to "Vamos a casa.", options to null,
            options.copy(vocabulary = listOf("Aquí hay otra.")) to "Aquí hay otra.")) {
            var calls = 0
            assertEquals(text, WhisperPrompts(o, 80_000).decode({ false }) { calls++; text })
            assertEquals(1, calls)
        }
        var calls = 0
        assertNull(WhisperPrompts(options, 80_000).decode({ true }) { calls++; spanish })
        assertEquals(1, calls)
    }
}
