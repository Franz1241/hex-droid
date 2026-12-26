package com.hex.droid.speech

import org.junit.Assert.assertEquals
import org.junit.Test

class MultilingualCleanupTest {
    private fun formatted(code: String, raw: String, clean: Boolean = true, style: Style = Style.Polished) =
        SpokenText.format(raw, SpeechOptions(style, DictationLanguage.matching(code)!!, clean, false,
            spokenPunctuation = true, formatLists = true))

    private fun cases(code: String, vararg rows: Pair<String, String>) {
        for ((before, after) in rows) assertEquals(before, after, formatted(code, before))
    }

    @Test fun spanishPausesAndOpeningMarks() = cases("es",
        "Eh, yo, yo necesito dos entradas." to "Yo necesito dos entradas.",
        "Este, creo que sí." to "Creo que sí.",
        "Yo, o sea, quiero ir." to "Yo quiero ir.",
        "Tengo, eh, una pregunta." to "Tengo una pregunta.",
        "hola,¿ cómo estás ?¡ bien !" to "Hola, ¿cómo estás? ¡Bien!",
        "¿ qué pasa ?\n¡ hola !" to "¿Qué pasa?\n¡Hola!",
        "Yo, yo tengo 23 mensajes de María." to "Yo tengo 23 mensajes de María.")

    @Test fun englishRepairsAndEllipses() = cases("en",
        "Uhm, I... I need 12 tickets for Friday." to "I need 12 tickets for Friday.",
        "I… I left the door open." to "I left the door open.",
        "It was, like, really long." to "It was really long.",
        "We, uh, we need the, the car." to "We need the car.",
        "Um, call Ana.\nUh, text Daniel." to "Call Ana.\nText Daniel.")

    @Test fun portugueseArticlesAndStumbles() = cases("pt",
        "Hmm, eu, eu quero um café." to "Eu quero um café.",
        "Eu, ãhm, quero uma mesa." to "Eu quero uma mesa.",
        "Na terça-feira, quero dizer, quarta-feira." to "Na quarta-feira.",
        "Uhm, você você vai?" to "Você vai?")

    @Test fun frenchElisionsAndStumbles() = cases("fr",
        "Euh, je je prends le train." to "Je prends le train.",
        "Je, euh, viens d’arriver." to "Je viens d’arriver.",
        "On part lundi, je veux dire, mardi." to "On part mardi.",
        "Heu, tu tu viens ?" to "Tu viens\u202f?")

    @Test fun meaningfulWordsNegationsAndEmphasisStay() {
        for ((lang, rows) in mapOf(
            "es" to listOf("Este es mi libro.", "Este, por favor.", "Pues vamos.", "No, no quiero.", "Muy muy bien.",
                "Un tornillo de 10 mm.", "Lo que sea o sea cual sea.", "¿Eh?", "¡Eh!", "Bien, eh?", "He terminado."),
            "en" to listOf("Uh oh, I left the door open.", "I like coffee.", "Like, share and subscribe.",
                "She had had enough.", "I know that that works.", "Very, very good.", "The ER is open.", "It is 2 mm.",
                "I gave her her keys.", "Open uh.example today.", "Uh?"),
            "pt" to listOf("Um café para um amigo.", "É um livro.", "Pois é.", "Não, não quero.", "Tipo de sangue.",
                "Eu não quero dizer isso.", "Muito muito bem.", "Ele disse que quebrou."),
            "fr" to listOf("Nous nous voyons.", "Vous vous souvenez.", "Ben arrive demain.", "Je ne veux pas.",
                "Très très bien.", "Je veux dire bonjour.", "Lundi, je veux dire, je serai là."))) {
            for (row in rows) assertEquals(row, row, formatted(lang, row))
        }
    }

    @Test fun cleanupHonorsLocaleAndDoesNotCrossLines() {
        assertEquals("Je viens.", SpokenCleanup.clean("Euh, je viens.", "fr-CA"))
        assertEquals("Eu vou.", SpokenCleanup.clean("Eu eu vou.", "pt_BR"))
        assertEquals("Yo\nYo voy.", SpokenCleanup.clean("Yo\nYo voy.", "es"))
        assertEquals("Je je viens.", formatted("fr", "je je viens.", clean = false))
        assertEquals("Euh, je je viens.", formatted("fr", "Euh, je je viens.", style = Style.Verbatim))
        assertEquals("¿ hola ?", formatted("es", "¿ hola ?", style = Style.Verbatim))
        assertEquals("yo voy", formatted("es", "Yo yo voy.", style = Style.Casual))
        assertEquals("Eu vou", formatted("pt", "Eu eu vou.", style = Style.Notes))
    }
}
