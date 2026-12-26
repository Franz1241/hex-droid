package com.hex.droid.speech

import android.os.SystemClock
import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.Locale
import java.util.UUID
import com.hex.droid.words.Json
import com.hex.droid.words.JsonRefusal
import com.hex.droid.words.StrictJson

/** Settings › Dictation › Transcription › Cloud: whose speech-to-text a dictation goes to, with the person's own API key.
 * [label] is the provider's name (null: Custom, named in the phone's language), [base] its OpenAI-compatible address and
 * [model] the speech-to-text model filled in for it. OpenAI's guide starts new work with gpt-transcribe and shuts whisper-1,
 * the gpt-4o-transcribe models and /audio/translations down on 2027-02-26 (developers.openai.com/api/docs/guides/transcription);
 * Groq has whisper-large-v3-turbo and whisper-large-v3 (console.groq.com/docs/speech-to-text). whisper-1 is only the name
 * most self-hosted OpenAI-compatible servers answer to. */
internal enum class CloudProvider(val label: String?, val base: String, val model: String) {
    OpenAI("OpenAI", "https://api.openai.com/v1", "gpt-transcribe"),
    Groq("Groq", "https://api.groq.com/openai/v1", "whisper-large-v3-turbo"),
    Custom(null, "", "whisper-1");

    companion object {
        fun matching(name: String?) = entries.firstOrNull { it.name == name } ?: OpenAI
    }
}

/** Where a dictation goes with Cloud on, captured when it starts, as the rest of [SpeechOptions] is. [base] is null when
 * Custom's address isn't a usable HTTPS one. The API key is never part of it: [CloudKeys] reads it for the request alone. */
internal data class CloudSpeech(val provider: CloudProvider, val base: String?, val model: String) {
    /** The model's name without a gateway's "openai/" in front. */
    private val name get() = model.substringAfterLast('/').lowercase(Locale.ROOT)
    /** gpt-transcribe takes expected languages and literal keywords as lists and refuses the single `language` field. */
    val takesLists get() = name == "gpt-transcribe" || name.startsWith("gpt-transcribe-")
    /** The models documented for `/audio/translations`: OpenAI's whisper-1 and Groq's whisper-large-v3 (not its turbo). */
    val translates get() = name == "whisper-1" || name == "whisper-large-v3"
    /** gpt-4o-transcribe-diarize refuses a prompt. */
    val takesPrompt get() = !name.endsWith("-diarize")
}

/** [raw] as the base a request is built on, or null when it can't be one: HTTPS with a host, no user name, query or
 * fragment, without its trailing slashes, and without the endpoint itself when that was pasted too. */
internal fun cloudBase(raw: String): String? {
    val uri = try { URI(raw.trim()) } catch (_: Exception) { return null }
    if (!"https".equals(uri.scheme, ignoreCase = true) || uri.host.isNullOrEmpty()) return null
    if (uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) return null
    val path = uri.rawPath.orEmpty().trimEnd('/').removeSuffix("/audio/transcriptions").trimEnd('/')
    return "https://" + uri.host + (if (uri.port >= 0) ":${uri.port}" else "") + path
}

/** The server a usable [base] names: scheme, host and port, the same for `https://Host` and `https://host:443/v1`. A saved
 * key belongs to one ([CloudKeys]), so a new address needs a key of its own; another path on the same server doesn't. */
internal fun cloudOrigin(base: String?): String? {
    val uri = URI(cloudBase(base ?: return null) ?: return null)
    return "https://" + uri.host.lowercase(Locale.ROOT) + ":" + (if (uri.port >= 0) uri.port else 443)
}

/** A pasted or typed API key without the spaces and line ends around it, or null when it can't be one: an HTTP header
 * carries only visible ASCII. */
internal fun cloudKey(raw: String): String? =
    raw.trim().removePrefix("Bearer ").trim().takeIf { it.length in 1..512 && it.all { c -> c in '!'..'~' } }

/** What handles a dictation: this phone, or the provider's transcription or translation endpoint. */
internal enum class CloudRoute { Phone, Transcribe, Translate }

/** Translate what I say goes to the provider only where the chosen model translates, and only for a dictation known to be
 * Spanish: the endpoint turns any language into English, while Hex translates Spanish alone, so Automatic choosing among
 * several stays on the phone, whose model hears the language first. */
internal fun cloudRoute(options: SpeechOptions): CloudRoute {
    val cloud = options.cloud ?: return CloudRoute.Phone
    return when {
        !options.translate -> CloudRoute.Transcribe
        options.candidates.size <= 1 && cloud.translates -> CloudRoute.Translate
        else -> CloudRoute.Phone
    }
}

/** Whisper's prompt holds 224 tokens. Hex has no tokenizer here, so [cloudPrompt] counts a token for every two UTF-8 bytes
 * and one for each separator, more than names in any of Hex's languages take, and keeps whole terms from the first. */
internal const val CLOUD_PROMPT_TOKENS = 224

internal fun cloudPrompt(hints: List<String>): String? {
    var tokens = 0
    return whisperPrompt(hints.takeWhile {
        tokens += (it.toByteArray(Charsets.UTF_8).size + 1) / 2 + 1
        tokens <= CLOUD_PROMPT_TOKENS
    })
}

/** The form's fields but the audio. With one language to expect it is named; Automatic choosing among several names
 * none to a model that takes a single `language` and lets it detect, and gives gpt-transcribe, which takes a list of
 * expected ones, those it chooses among. The custom vocabulary and learned words are gpt-transcribe's keywords (one line
 * each, without `<` and `>`, or it refuses the request) and any other model's prompt, as on the phone. */
internal fun cloudFields(cloud: CloudSpeech, route: CloudRoute, languages: List<DictationLanguage>, hints: List<String>) = buildList {
    add("model" to cloud.model)
    add("response_format" to "json")
    add("temperature" to "0")
    if (cloud.takesLists) {
        languages.forEach { add("languages[]" to it.code) }
        hints.map { it.replace(Regex("[<>\\u0000-\\u001f\\u007f]+"), " ").trim() }.filter(String::isNotEmpty).forEach { add("keywords[]" to it) }
    } else {
        // The translation endpoint's language is what it writes, always English, so what was spoken isn't named there.
        if (route == CloudRoute.Transcribe) languages.singleOrNull()?.let { add("language" to it.code) }
        if (cloud.takesPrompt) cloudPrompt(hints)?.let { add("prompt" to it) }
    }
}

/** The first [count] samples as a 16-bit mono WAV: a 44-byte header, then the samples, all little-endian. */
internal fun wav(pcm: ShortArray, count: Int, rate: Int = 16_000): ByteArray {
    val data = count * 2
    val out = ByteArray(44 + data)
    var at = 0
    fun text(value: String) { for (c in value) out[at++] = c.code.toByte() }
    fun int(value: Int) { repeat(4) { out[at++] = (value shr (8 * it)).toByte() } }
    fun short(value: Int) { repeat(2) { out[at++] = (value shr (8 * it)).toByte() } }
    text("RIFF"); int(36 + data); text("WAVE")
    text("fmt "); int(16); short(1); short(1); int(rate); int(rate * 2); short(2); short(16)
    text("data"); int(data)
    for (i in 0 until count) short(pcm[i].toInt())
    return out
}

/** The multipart/form-data body: [fields] in order, then [audio] as the file "dictation.wav". */
internal fun multipart(boundary: String, fields: List<Pair<String, String>>, audio: ByteArray): ByteArray {
    val out = ByteArrayOutputStream(audio.size + 2048)
    fun text(value: String) = out.write(value.toByteArray(Charsets.UTF_8))
    for ((name, value) in fields) text("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n")
    text("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"dictation.wav\"\r\nContent-Type: audio/wav\r\n\r\n")
    out.write(audio)
    text("\r\n--$boundary--\r\n")
    return out.toByteArray()
}

/** One POST: [url], and a [body] of [contentType]. Neither the key nor anything to log is in it. */
internal class CloudRequest(val url: String, val contentType: String, val body: ByteArray)

/** The request for [count] samples of [pcm], or null when [cloud] has no usable address or [route] is the phone's. */
internal fun cloudRequest(cloud: CloudSpeech, route: CloudRoute, languages: List<DictationLanguage>, hints: List<String>,
                          pcm: ShortArray, count: Int, boundary: String = "Hex-" + UUID.randomUUID()): CloudRequest? {
    val base = cloud.base ?: return null
    val endpoint = when (route) {
        CloudRoute.Phone -> return null
        CloudRoute.Transcribe -> "/audio/transcriptions"
        CloudRoute.Translate -> "/audio/translations"
    }
    return CloudRequest(base + endpoint, "multipart/form-data; boundary=$boundary",
        multipart(boundary, cloudFields(cloud, route, languages, hints), wav(pcm, count)))
}

/** Why the provider gave no text. [Empty]: it answered, but heard nothing in audio the phone had found speech in. */
internal enum class CloudFailure { NoKey, BadAddress, NoConnection, Timeout, KeyRejected, Limit, Server, Refused, Unreadable, Empty }

/** An HTTP status other than 200. OpenAI's 403 is an unsupported country, not the key, so only 401 blames the key; 429 is
 * a rate limit or an empty balance; a redirect is refused, as following it would carry the key elsewhere. */
internal fun cloudFailure(status: Int) = when (status) {
    401 -> CloudFailure.KeyRejected
    408 -> CloudFailure.Timeout
    429 -> CloudFailure.Limit
    in 500..599 -> CloudFailure.Server
    else -> CloudFailure.Refused
}

internal sealed interface CloudAnswer {
    /** [language]: the code the provider heard, when it says (gpt-transcribe does). */
    class Text(val text: String, val language: String?) : CloudAnswer
    /** [status] and the provider's own [detail] are for Settings' Test alone. */
    class Failed(val why: CloudFailure, val status: Int? = null, val detail: String? = null) : CloudAnswer
    /** The person discarded the dictation: nothing is tried on the phone either. */
    data object Abandoned : CloudAnswer
}

private fun json(body: String): Json? = try { StrictJson.parse(body, maxDepth = 32) } catch (_: JsonRefusal) { null }

/** What [status] and [body] say: `{"text": …, "languages": [{"code": "fr"}]}`, or a failure, whose words never
 * hold [key]. */
internal fun cloudAnswer(status: Int, body: String, key: String = ""): CloudAnswer {
    if (status != 200) return CloudAnswer.Failed(cloudFailure(status), status, cloudErrorMessage(body, key))
    val members = (json(body) as? Json.Obj)?.members
    val text = (members?.get("text") as? Json.Str)?.value ?: return CloudAnswer.Failed(CloudFailure.Unreadable, status)
    val heard = ((members["languages"] as? Json.Arr)?.items?.firstOrNull() as? Json.Obj)?.members?.get("code") as? Json.Str
    return CloudAnswer.Text(text, heard?.value)
}

/** The provider's words for an error, on one line and at most 200 characters: `error.message` (OpenAI, Groq), or a plain
 * `error`, `message` or `detail`, as other servers write it. [key], and anything shaped like OpenAI's or Groq's keys (theirs come partly starred), is taken out
 * before the cut, which could otherwise leave a part of one. Null when the body isn't JSON (a proxy's page). */
internal fun cloudErrorMessage(body: String, key: String = ""): String? {
    val members = (json(body) as? Json.Obj)?.members ?: return null
    val message = ((members["error"] as? Json.Obj)?.members?.get("message") as? Json.Str)
        ?: listOf("error", "message", "detail").firstNotNullOfOrNull { members[it] as? Json.Str }
    return message?.value?.let { if (key.isEmpty()) it else it.replace(key, "…") }?.replace(keyShaped, "…")
        ?.replace(Regex("\\s+"), " ")?.trim()?.take(200)?.takeIf(String::isNotEmpty)
}
private val keyShaped = Regex("(?i)\\bg?sk[-_][\\w*-]{4,}")

// Notes in the strip when the phone transcribed a dictation the provider didn't, as English sentences like MicCapture's
// (HexKeyboard's speechNote translates them).
internal const val CLOUD_FAILED_NOTE = "Cloud transcription failed · used this phone"
internal const val CLOUD_KEY_REJECTED_NOTE = "API key rejected · used this phone"
internal const val CLOUD_NO_KEY_NOTE = "No API key · used this phone"
internal const val CLOUD_LIMIT_NOTE = "Cloud limit reached · used this phone"
internal const val CLOUD_NO_CONNECTION_NOTE = "No connection · used this phone"

internal fun cloudNote(why: CloudFailure) = when (why) {
    CloudFailure.KeyRejected -> CLOUD_KEY_REJECTED_NOTE
    CloudFailure.NoKey -> CLOUD_NO_KEY_NOTE
    CloudFailure.Limit -> CLOUD_LIMIT_NOTE
    CloudFailure.NoConnection -> CLOUD_NO_CONNECTION_NOTE
    else -> CLOUD_FAILED_NOTE
}

/** Each of those notes shows at most once every [EVERY_MS], so a train ride without a connection says it once rather than
 * after every dictation. One for the process: the keyboard and Hex's own screens share it. */
internal class CloudNotes(private val now: () -> Long) {
    private val shown = HashMap<String, Long>()
    /** [note] when it is to be shown now, which a surface asks as it shows it, so one it never showed (another app's
     * recognizer request, a keyboard that hid) doesn't silence the next. Any other note passes. */
    @Synchronized fun due(note: String?): String? {
        if (note !in all) return note
        val at = now()
        shown[note!!]?.let { if (at - it < EVERY_MS) return null }
        shown[note] = at
        return note
    }
    companion object {
        const val EVERY_MS = 10 * 60_000L
        private val all: Set<String?> = CloudFailure.entries.map(::cloudNote).toSet()
        val shared = CloudNotes(SystemClock::elapsedRealtime)
    }
}

/** The language [text] is written in when Automatic chose among [candidates]: the one the provider [reported] when it is one
 * of them, else (Groq's and most servers' JSON name none) the candidate with the most of its everyday words in the text,
 * the first (a main language) on a tie. Null when there was nothing to choose. */
internal fun cloudLanguage(text: String, reported: String?, candidates: List<DictationLanguage>): DictationLanguage? {
    if (candidates.size <= 1) return null
    DictationLanguage.matching(reported?.lowercase(Locale.ROOT)?.substringBefore('-'))?.takeIf { it in candidates }?.let { return it }
    val words = Regex("\\p{L}+").findAll(text.lowercase(Locale.ROOT)).map { it.value }.toList()
    fun letters(script: Character.UnicodeScript) = text.codePoints().filter { Character.UnicodeScript.of(it) == script }.count().toInt()
    // maxBy keeps the first of equals.
    return candidates.maxBy {
        when (it) {
            DictationLanguage.Chinese -> letters(Character.UnicodeScript.HAN)
            DictationLanguage.Russian -> letters(Character.UnicodeScript.CYRILLIC)
            else -> words.count { word -> word in everyday.getValue(it) }
        }
    }
}

private val everyday: Map<DictationLanguage, Set<String>> = mapOf(
    DictationLanguage.English to "the and is to of you that it for i in was we have are this my on with be not can at",
    DictationLanguage.Spanish to "el la de que y en un una es por con para los las no se está mi me lo del muy pero hola",
    DictationLanguage.German to "der die das und ist ich nicht ein eine zu mit es wir auf den sie für von im hallo",
    DictationLanguage.Norwegian to "og det er jeg ikke en et som på til har vi av med for deg meg å hei",
    DictationLanguage.French to "le la les de et est je que un une pas pour dans vous nous il en à du bonjour",
    DictationLanguage.Italian to "il la di che e è un una per non sono con del ho mi lo gli ciao si",
    DictationLanguage.Dutch to "de het een en is ik niet van dat je te op met voor zijn we hallo er",
    DictationLanguage.Portuguese to "o a de que e é um uma para não com os do da em eu você no na olá",
    DictationLanguage.Polish to "i w nie się na to jest z że do jak co mam tak cześć o jestem",
    DictationLanguage.Hungarian to "a az és nem hogy is egy van ez de meg csak ha én szia vagy",
    DictationLanguage.Swedish to "och det är jag inte en ett som på att har vi av med för dig mig hej",
    DictationLanguage.Turkish to "bir ve bu için çok ben da de ne mi var değil ile merhaba sen o",
    DictationLanguage.Indonesian to "yang dan di ini itu saya tidak ke dari untuk dengan ada akan aku kamu halo",
).mapValues { it.value.split(' ').toSet() }
