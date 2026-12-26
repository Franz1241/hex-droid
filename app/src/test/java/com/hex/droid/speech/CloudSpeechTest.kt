package com.hex.droid.speech

import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.concurrent.thread
import com.hex.droid.diagnostics.lastDictationLines
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private val openAI = CloudSpeech(CloudProvider.OpenAI, CloudProvider.OpenAI.base, CloudProvider.OpenAI.model)
private val groq = CloudSpeech(CloudProvider.Groq, CloudProvider.Groq.base, CloudProvider.Groq.model)

private fun options(cloud: CloudSpeech? = openAI, spoken: DictationLanguage = DictationLanguage.English, translate: Boolean = false,
                    candidates: List<DictationLanguage> = emptyList(), hints: List<String> = emptyList()) =
    SpeechOptions(Style.Polished, spoken, clean = false, translate = translate, vocabulary = hints, candidates = candidates, cloud = cloud)

/** What goes to the provider and what is read back, without a network. */
class CloudRequestTest {
    @Test fun aWavIsAHeaderAndLittleEndianSamples() {
        val out = wav(shortArrayOf(1, -2, 0x1234, Short.MIN_VALUE, 99), 4)
        assertEquals(44 + 8, out.size)
        val read = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        fun tag(at: Int) = String(out, at, 4, Charsets.US_ASCII)
        assertEquals(listOf("RIFF", "WAVE", "fmt ", "data"), listOf(tag(0), tag(8), tag(12), tag(36)))
        assertEquals(out.size - 8, read.getInt(4))
        assertEquals(16, read.getInt(16))
        assertEquals(1, read.getShort(20).toInt())      // PCM
        assertEquals(1, read.getShort(22).toInt())      // mono
        assertEquals(16_000, read.getInt(24))
        assertEquals(32_000, read.getInt(28))           // bytes a second
        assertEquals(2, read.getShort(32).toInt())      // bytes a frame
        assertEquals(16, read.getShort(34).toInt())     // bits a sample
        assertEquals(8, read.getInt(40))
        assertArrayEquals(byteArrayOf(1, 0, -2, -1, 0x34, 0x12, 0, -128), out.copyOfRange(44, 52))
        // The longest dictation is far below the providers' 25 MB.
        assertEquals(1_920_044, wav(ShortArray(960_000), 960_000).size)
    }

    @Test fun aMultipartBodyIsItsFieldsThenTheFile() {
        val body = multipart("B", listOf("model" to "m", "prompt" to "Zoë, 中文"), byteArrayOf(0, 13, 10, -1))
        val head = "--B\r\nContent-Disposition: form-data; name=\"model\"\r\n\r\nm\r\n" +
            "--B\r\nContent-Disposition: form-data; name=\"prompt\"\r\n\r\nZoë, 中文\r\n" +
            "--B\r\nContent-Disposition: form-data; name=\"file\"; filename=\"dictation.wav\"\r\nContent-Type: audio/wav\r\n\r\n"
        assertArrayEquals(head.toByteArray() + byteArrayOf(0, 13, 10, -1) + "\r\n--B--\r\n".toByteArray(), body)
    }

    @Test fun onlyAnHttpsAddressIsUsable() {
        assertEquals("https://api.openai.com/v1", cloudBase("https://api.openai.com/v1"))
        assertEquals("https://api.openai.com/v1", cloudBase("  HTTPS://api.openai.com/v1//\n"))
        assertEquals("https://host:8443", cloudBase("https://host:8443/"))
        assertEquals("https://host/v1", cloudBase("https://host/v1/audio/transcriptions/"))
        for (bad in listOf("", "api.openai.com/v1", "http://api.openai.com/v1", "http://localhost:8000/v1", "ftp://host", "https://", "https:///v1",
            "https://key@host/v1", "https://x@host", "https://user:pw@host/v1", "https://host/v1?x=1", "https://host/v1#x", "https://ho st/v1", "file:///etc/hosts")) assertNull(bad, cloudBase(bad))
        // Every preset is already in the shape a request is built on.
        for (it in listOf(CloudProvider.OpenAI, CloudProvider.Groq)) assertEquals(it.base, cloudBase(it.base))
    }

    @Test fun aKeysServerIsItsSchemeHostAndPort() {
        assertEquals("https://host:443", cloudOrigin("https://Host/v1"))
        for (same in listOf("https://host", "https://host:443/v2/", " HTTPS://HOST/openai/v1")) assertEquals(same, "https://host:443", cloudOrigin(same))
        for (other in listOf("https://host:8443/v1", "https://host.evil.example/v1", "https://b/v1")) assertFalse(other, cloudOrigin(other) == "https://host:443")
        for (bad in listOf(null, "", "http://host/v1", "https://x@host/v1")) assertNull(bad, cloudOrigin(bad))
        assertEquals("https://api.openai.com:443", cloudOrigin(CloudProvider.OpenAI.base))
        assertEquals("https://api.groq.com:443", cloudOrigin(CloudProvider.Groq.base))
    }

    @Test fun aKeyIsVisibleAsciiOnly() {
        assertEquals("sk-proj-Ab_9", cloudKey("  sk-proj-Ab_9\n"))
        assertEquals("gsk_1", cloudKey("Bearer gsk_1"))
        for (bad in listOf("", "  ", "two words", "sk-1\r\nX-Evil: 1", "ключ", "x".repeat(513))) assertNull(bad, cloudKey(bad))
    }

    @Test fun theEndpointFollowsTheRoute() {
        val pcm = ShortArray(10)
        fun url(cloud: CloudSpeech, route: CloudRoute) = cloudRequest(cloud, route, emptyList(), emptyList(), pcm, 10, "B")?.url
        assertEquals("https://api.openai.com/v1/audio/transcriptions", url(openAI, CloudRoute.Transcribe))
        assertEquals("https://api.groq.com/openai/v1/audio/translations", url(groq, CloudRoute.Translate))
        assertNull(url(openAI, CloudRoute.Phone))
        assertNull(url(openAI.copy(base = null), CloudRoute.Transcribe))
        assertEquals("multipart/form-data; boundary=B", cloudRequest(openAI, CloudRoute.Transcribe, emptyList(), emptyList(), pcm, 10, "B")!!.contentType)
    }

    @Test fun gptTranscribeTakesLanguagesAndKeywordsAsLists() {
        val both = listOf(DictationLanguage.English, DictationLanguage.Spanish)
        assertEquals(listOf("model" to "gpt-transcribe", "response_format" to "json", "temperature" to "0",
            "languages[]" to "en", "languages[]" to "es", "keywords[]" to "Hex", "keywords[]" to "a b"),
            cloudFields(openAI, CloudRoute.Transcribe, both, listOf("Hex", "a<\n>b", "<>")))
    }

    @Test fun otherModelsTakeOneLanguageAndAPrompt() {
        val fixed = listOf("model" to "whisper-large-v3-turbo", "response_format" to "json", "temperature" to "0", "language" to "es", "prompt" to "Hex, Franz")
        assertEquals(fixed, cloudFields(groq, CloudRoute.Transcribe, listOf(DictationLanguage.Spanish), listOf("Hex", "Franz")))
        // Automatic among several: the model detects the language.
        assertEquals(fixed.take(3), cloudFields(groq, CloudRoute.Transcribe, listOf(DictationLanguage.English, DictationLanguage.Spanish), emptyList()))
        // Translating, `language` would be the output's.
        assertFalse(cloudFields(groq, CloudRoute.Translate, listOf(DictationLanguage.Spanish), emptyList()).any { it.first == "language" })
        assertFalse(cloudFields(openAI.copy(model = "gpt-4o-transcribe-diarize"), CloudRoute.Transcribe, emptyList(), listOf("Hex")).any { it.first == "prompt" })
    }

    @Test fun aPromptKeepsWholeTermsWithinTheLimit() {
        assertNull(cloudPrompt(emptyList()))
        val prompt = cloudPrompt(List(100) { "Vocabulary$it" })!!
        assertTrue(prompt.startsWith("Vocabulary0, Vocabulary1, "))
        assertTrue(prompt.split(", ").all { it.matches(Regex("Vocabulary\\d+")) })
        assertTrue("${prompt.length}", prompt.length in 300..2 * CLOUD_PROMPT_TOKENS)
    }

    @Test fun anAnswersTextAndLanguageAreRead() {
        val french = cloudAnswer(200, """{"text":"Bonjour, \u00e7a va ?","languages":[{"code":"fr"}],"usage":{"type":"tokens","input_token_details":{"audio_tokens":14}}}""")
        assertEquals("Bonjour, ça va ?", (french as CloudAnswer.Text).text)
        assertEquals("fr", french.language)
        val groq = cloudAnswer(200, """{"text":" Hello.","x_groq":{"id":"req_1"}}""") as CloudAnswer.Text
        assertEquals(" Hello.", groq.text)
        assertNull(groq.language)
        assertNull((cloudAnswer(200, """{"text":"","languages":[]}""") as CloudAnswer.Text).language)
        for (bad in listOf("", "Hello", "[]", "{}", """{"text":null}""", """{"text":1}""", """{"text":"cut""", "<html></html>"))
            assertEquals(bad, CloudFailure.Unreadable, (cloudAnswer(200, bad) as CloudAnswer.Failed).why)
    }

    @Test fun anErrorKeepsItsStatusAndTheProvidersWords() {
        val rejected = cloudAnswer(401, """{"error":{"message":"Incorrect API key\n provided.","type":"invalid_request_error","param":null,"code":"invalid_api_key"}}""") as CloudAnswer.Failed
        assertEquals(CloudFailure.KeyRejected, rejected.why)
        assertEquals(401, rejected.status)
        assertEquals("Incorrect API key provided.", rejected.detail)
        assertEquals("busy", cloudErrorMessage("""{"error":"busy"}"""))
        assertEquals("Not Found", cloudErrorMessage("""{"detail":"Not Found"}"""))
        assertNull(cloudErrorMessage("<html>Bad gateway</html>"))
        assertEquals(200, cloudErrorMessage("""{"message":"${"x".repeat(900)}"}""")!!.length)
    }

    @Test fun anErrorNeverShowsAKeyNorAPartOfOne() {
        val key = "custom.key+" + "k".repeat(60)
        // Across the 200-character cut, where cutting first would leave its start.
        val cut = cloudErrorMessage("""{"error":{"message":"${"x".repeat(180)} $key"}}""", key)!!
        assertEquals("x".repeat(180) + " …", cut)
        assertEquals("Bad key …. See your account.", cloudErrorMessage("""{"error":"Bad key sk-proj-ab_12***********wxyz. See your account."}"""))
        assertEquals("Invalid … here", cloudErrorMessage("""{"message":"Invalid gsk_AbCdEf123456 here"}""", "other"))
        assertEquals("task-based risk", cloudErrorMessage("""{"message":"task-based risk"}"""))
        assertEquals("No …", (cloudAnswer(401, """{"message":"No $key"}""", key) as CloudAnswer.Failed).detail)
    }

    @Test fun eachFailureHasItsNote() {
        val kinds = mapOf(400 to CloudFailure.Refused, 401 to CloudFailure.KeyRejected, 403 to CloudFailure.Refused, 404 to CloudFailure.Refused,
            302 to CloudFailure.Refused, 408 to CloudFailure.Timeout, 429 to CloudFailure.Limit, 500 to CloudFailure.Server, 503 to CloudFailure.Server)
        kinds.forEach { (status, why) -> assertEquals("$status", why, cloudFailure(status)) }
        assertEquals(CLOUD_KEY_REJECTED_NOTE, cloudNote(CloudFailure.KeyRejected))
        assertEquals(CLOUD_NO_KEY_NOTE, cloudNote(CloudFailure.NoKey))
        assertEquals(CLOUD_LIMIT_NOTE, cloudNote(CloudFailure.Limit))
        assertEquals(CLOUD_NO_CONNECTION_NOTE, cloudNote(CloudFailure.NoConnection))
        for (it in listOf(CloudFailure.BadAddress, CloudFailure.Timeout, CloudFailure.Server, CloudFailure.Refused, CloudFailure.Unreadable, CloudFailure.Empty))
            assertEquals(CLOUD_FAILED_NOTE, cloudNote(it))
    }

    @Test fun aNoteShowsOnceEveryTenMinutesForItsKind() {
        var now = 5L
        val notes = CloudNotes { now }
        assertEquals(CLOUD_FAILED_NOTE, notes.due(CLOUD_FAILED_NOTE))
        assertNull(notes.due(CLOUD_FAILED_NOTE))
        assertEquals(CLOUD_KEY_REJECTED_NOTE, notes.due(CLOUD_KEY_REJECTED_NOTE))
        now += CloudNotes.EVERY_MS - 1
        assertNull(notes.due(CLOUD_FAILED_NOTE))
        now += 1
        assertEquals(CLOUD_FAILED_NOTE, notes.due(CLOUD_FAILED_NOTE))
        // Every other note, and none, passes each time.
        repeat(2) { assertNull(notes.due(null)); assertEquals("No speech heard", notes.due("No speech heard")) }
    }

    @Test fun theLanguageHeardIsTheReportedOneElseTheTextsOwn() {
        val both = listOf(DictationLanguage.Spanish, DictationLanguage.English)
        assertEquals(DictationLanguage.English, cloudLanguage("Hola", "en-US", both))
        // Not one Automatic chooses among: the words decide.
        assertEquals(DictationLanguage.Spanish, cloudLanguage("¿Dónde está la casa de mi hermana?", "pt", both))
        assertEquals(DictationLanguage.English, cloudLanguage("I am going to the store with my sister.", null, both))
        assertEquals(DictationLanguage.Spanish, cloudLanguage("Voy a la tienda con mi hermana.", null, both.reversed()))
        assertEquals("a tie keeps the keyboard's", DictationLanguage.Spanish, cloudLanguage("Hex", null, both))
        assertEquals(DictationLanguage.Russian, cloudLanguage("Привет, как дела?", null, both + DictationLanguage.Russian))
        assertEquals(DictationLanguage.Chinese, cloudLanguage("你好，今天怎么样？", null, both + DictationLanguage.Chinese))
        assertNull(cloudLanguage("Hello", "en", emptyList()))
        assertNull(cloudLanguage("Hello", "en", listOf(DictationLanguage.Spanish)))
        // Every dictation language can be a candidate.
        for (it in DictationLanguage.entries) assertNotNull(cloudLanguage("Hex", null, listOf(it, DictationLanguage.English)))
    }

    @Test fun everyCloudStringHasEveryLanguage() {
        fun strings(dir: String): Map<String, List<String>> {
            val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$dir/strings_cloud.xml")).getElementsByTagName("string")
            return (0 until nodes.length).associate { i ->
                nodes.item(i).attributes.getNamedItem("name").nodeValue to Regex("%\\d\\$[sd]").findAll(nodes.item(i).textContent).map { it.value }.sorted().toList()
            }
        }
        val english = strings("values")
        assertTrue(english.isNotEmpty())
        for (dir in listOf("values-de", "values-ru", "values-tr", "values-zh-rCN")) assertEquals(dir, english, strings(dir))
    }
}

/** Which engine a dictation goes to, and that the phone takes over whenever the provider gives no text. */
class ChosenSpeechTest {
    private class Phone(val note: String? = null) : Recognizer {
        val events = mutableListOf<String>()
        override fun prepare(options: SpeechOptions): Boolean { events += "prepare"; return true }
        override fun decode(pcm: ShortArray, count: Int, options: SpeechOptions, job: Long): Heard { events += "decode $count"; return Heard("phone text", note) }
        override fun abort(job: Long) { events += "abort $job" }
        override fun spent(job: Long) = SpeechModel.Spent(job, 1, 2, 3, null, true, RanOn.Faster, 4)
    }
    private class Call(val answer: () -> CloudAnswer) : CloudCalling {
        var cancelled = false
        override fun answer() = answer.invoke()
        override fun cancel() { cancelled = true }
    }
    private val phone = Phone()
    private val sent = mutableListOf<CloudRequest>()
    private fun speech(answer: CloudAnswer = CloudAnswer.Text(" Cloud text. ", null), key: String? = "k", on: Phone = phone) =
        ChosenSpeech(on, { key }) { request, _ -> sent += request; Call { answer } }
    private fun failed(why: CloudFailure) = CloudAnswer.Failed(why)
    private val pcm = ShortArray(20_000)

    @Before fun fresh() { ChosenSpeech.failing = false }

    @Test fun theRouteFollowsTheSettingsAndTheTask() {
        assertEquals(CloudRoute.Phone, cloudRoute(options(cloud = null)))
        assertEquals(CloudRoute.Transcribe, cloudRoute(options()))
        assertEquals(CloudRoute.Transcribe, cloudRoute(options(candidates = listOf(DictationLanguage.English, DictationLanguage.Spanish))))
        fun translating(model: String, vararg candidates: DictationLanguage) = cloudRoute(options(groq.copy(model = model), DictationLanguage.Spanish, true, candidates.toList()))
        assertEquals(CloudRoute.Translate, translating("whisper-large-v3"))
        assertEquals(CloudRoute.Translate, translating("openai/whisper-1"))
        assertEquals(CloudRoute.Translate, translating("whisper-1", DictationLanguage.Spanish))
        for (model in listOf("gpt-transcribe", "gpt-4o-transcribe", "whisper-large-v3-turbo")) assertEquals(model, CloudRoute.Phone, translating(model))
        // Automatic among several: it may not be Spanish, which the endpoint would translate all the same.
        assertEquals(CloudRoute.Phone, translating("whisper-1", DictationLanguage.Spanish, DictationLanguage.English))
    }

    @Test fun onThisPhoneNothingIsSent() {
        val speech = speech()
        assertTrue(speech.prepare(options(cloud = null)))
        assertEquals("phone text", speech.decode(pcm, 17_600, options(cloud = null), 1).text)
        assertEquals(listOf("prepare", "decode 17600"), phone.events)
        assertTrue(sent.isEmpty())
    }

    @Test fun theProvidersTextComesBackAndThePhonesModelStaysUnloaded() {
        val speech = speech()
        assertFalse(speech.prepare(options()))
        val heard = speech.decode(pcm, 17_600, options(), 2)
        assertEquals("Cloud text.", heard.text)
        assertNull(heard.note)
        assertNull(heard.spoken)
        assertTrue(phone.events.isEmpty())
        assertTrue(sent.single().body.size > 44 + 2 * 17_600)
        assertEquals(RanOn.Cloud, speech.spent(2)!!.ran)
        assertNull(speech.spent(2)!!.cloud!!.failed)
    }

    @Test fun automaticAmongSeveralIsWrittenInTheLanguageHeard() {
        val both = listOf(DictationLanguage.English, DictationLanguage.Spanish)
        assertEquals(DictationLanguage.Spanish, speech(CloudAnswer.Text("Hola", "es")).decode(pcm, 100, options(candidates = both), 3).spoken)
    }

    @Test fun everyFailureTranscribesTheSameAudioOnThePhone() {
        for (why in CloudFailure.entries) {
            val own = Phone()
            val speech = speech(failed(why), on = own)
            val heard = speech.decode(pcm, 18_000, options(), 4)
            assertEquals("phone text", heard.text)
            assertEquals(cloudNote(why), heard.note)
            assertEquals(listOf("decode 18000"), own.events)
            assertEquals(RanOn.Faster, speech.spent(4)!!.ran)
            assertEquals(why, speech.spent(4)!!.cloud!!.failed)
            assertEquals("the surface that shows it decides how often", cloudNote(why), speech.decode(pcm, 18_000, options(), 5).note)
        }
        assertEquals("the phone's own note first", LOW_MEMORY_NOTE, speech(failed(CloudFailure.Server), on = Phone(LOW_MEMORY_NOTE)).decode(pcm, 9, options(), 6).note)
    }

    @Test fun withoutAKeyOrAnAddressNothingIsSent() {
        assertEquals(CLOUD_NO_KEY_NOTE, speech(key = null).decode(pcm, 100, options(), 7).note)
        assertEquals(CLOUD_FAILED_NOTE, speech().decode(pcm, 100, options(openAI.copy(base = null)), 8).note)
        assertTrue(sent.isEmpty())
        ChosenSpeech.failing = false
        assertTrue("the phone will write it, so its model loads ahead", speech(key = null).prepare(options()))
    }

    @Test fun afterAFailureThePhonesModelLoadsAheadUntilTheProviderAnswers() {
        speech(failed(CloudFailure.NoConnection)).decode(pcm, 100, options(), 9)
        assertTrue(speech().prepare(options()))
        speech().decode(pcm, 100, options(), 10)
        assertFalse(speech().prepare(options()))
    }

    @Test fun anAnswerWithoutAWordIsTranscribedOnThePhone() {
        for (blank in listOf("", "  \n", "...", " . ")) {
            val own = Phone()
            val speech = speech(CloudAnswer.Text(blank, null), on = own)
            val heard = speech.decode(pcm, 18_000, options(), 20)
            assertEquals("phone text", heard.text)
            assertEquals(CLOUD_FAILED_NOTE, heard.note)
            assertEquals(CloudFailure.Empty, speech.spent(20)!!.cloud!!.failed)
            assertFalse("the provider works, so the phone's model isn't loaded ahead", speech.prepare(options()))
        }
        assertEquals("7", speech(CloudAnswer.Text("7", null)).decode(pcm, 100, options(), 21).text)
        // Settings' Test, silence by design, reads the answer itself.
        assertEquals("", (cloudAnswer(200, """{"text":""}""") as CloudAnswer.Text).text)
    }

    @Test fun theKeyIsAskedForTheServerTheAudioGoesTo() {
        val a = CloudSpeech(CloudProvider.Custom, "https://a.example/v1", "whisper-1")
        // As CloudKeys does: a key only for the server it was saved for.
        val speech = ChosenSpeech(phone, { if (cloudOrigin(it.base) == "https://a.example:443") "a's key" else null }) { request, _ ->
            sent += request; Call { CloudAnswer.Text("Cloud text.", null) }
        }
        assertEquals("Cloud text.", speech.decode(pcm, 100, options(a), 22).text)
        assertEquals(CLOUD_NO_KEY_NOTE, speech.decode(pcm, 100, options(a.copy(base = "https://b.example/v1")), 23).note)
        assertEquals("https://a.example/v1/audio/transcriptions", sent.single().url)
    }

    @Test fun anAppThatPrefersOfflineStaysOnThePhone() {
        assertEquals("phone text", speech().decode(pcm, 100, options().offlineIf(true), 24).text)
        assertTrue(sent.isEmpty())
        assertEquals(CloudRoute.Transcribe, cloudRoute(options().offlineIf(false)))
    }

    @Test fun aTranslationTheModelCantDoStaysOnThePhoneWithoutANote() {
        val heard = speech().decode(pcm, 100, options(spoken = DictationLanguage.Spanish, translate = true), 11)
        assertEquals("phone text", heard.text)
        assertNull(heard.note)
        assertTrue(sent.isEmpty())
    }

    @Test fun discardingStopsTheRequestAndNothingIsTriedOnThePhone() {
        lateinit var speech: ChosenSpeech
        val call = Call { speech.abort(12); CloudAnswer.Abandoned }
        speech = ChosenSpeech(phone, { "k" }) { _, _ -> call }
        assertNull(speech.decode(pcm, 100, options(), 12).text)
        assertTrue(call.cancelled)
        assertTrue(phone.events.isEmpty())
        // ✕ just as the request failed: the phone doesn't start either.
        speech = ChosenSpeech(phone, { "k" }) { _, _ -> Call { speech.abort(13); failed(CloudFailure.Timeout) } }
        val heard = speech.decode(pcm, 100, options(), 13)
        assertNull(heard.text)
        assertNull(heard.note)
        assertTrue(phone.events.isEmpty())
        // On the phone, ✕ reaches the phone's decode.
        speech.decode(pcm, 100, options(cloud = null), 14)
        speech.abort(14)
        assertEquals(listOf("decode 100", "abort 14"), phone.events)
    }

    @Test fun diagnosticsSayWhoTranscribedIt() {
        fun lines(ran: RanOn, cloud: CloudTry) = lastDictationLines(DictationTimes(DictationPlace.Home, 5_000, 4_800, ModelAtTick.LoadedAfter, 0,
            true, 20, 25, 700, 710, -1, null, ran, 4, null, cloud))
        assertTrue(lines(RanOn.Cloud, CloudTry(675, null)).endsWith("on Home, 5.0 s recorded, 4.8 s kept; transcribed by your cloud provider\n" +
            "  after ✓: recording stopped 20 ms, request started 25 ms, answer read 700 ms, text inserted 710 ms\n"))
        assertTrue(lines(RanOn.Standard, CloudTry(312, CloudFailure.KeyRejected)).contains(
            "; standard dictation, after your cloud provider failed in 312 ms (API key rejected); 4 threads; model loaded after ✓\n"))
    }
}

/** [CloudCall] against a server on this computer: the bytes it sends, and what it makes of each answer. */
class CloudCallTest {
    /** Reads one request whole, then lets [answer] use the socket. */
    private class Server(private val answer: (Socket) -> Unit) : AutoCloseable {
        private val socket = ServerSocket(0)
        val port get() = socket.localPort
        val got = CountDownLatch(1)
        @Volatile var head = ""
        @Volatile var body = ByteArray(0)
        init {
            thread(isDaemon = true) {
                runCatching {
                    socket.accept().use { client ->
                        val input = client.getInputStream()
                        val read = StringBuilder()
                        while (!read.endsWith("\r\n\r\n")) read.append(input.read().toChar())
                        head = read.toString()
                        val size = Regex("(?i)content-length: (\\d+)").find(head)!!.groupValues[1].toInt()
                        body = input.readNBytes(size)
                        got.countDown()
                        answer(client)
                    }
                }
            }
        }
        override fun close() = socket.close()
    }
    private fun reply(status: String, body: String, more: String = "") = { client: Socket ->
        client.getOutputStream().write("HTTP/1.1 $status\r\nContent-Length: ${body.toByteArray().size}\r\n${more}Connection: close\r\n\r\n$body".toByteArray())
    }
    private val request = cloudRequest(openAI, CloudRoute.Transcribe, listOf(DictationLanguage.English), listOf("Hex"), ShortArray(17_600) { it.toShort() }, 17_600, "B")!!
    private fun call(port: Int, readMs: Int = 5_000, deadlineMs: Long = 10_000) = CloudCall(request, "sk-test", 2_000, readMs, deadlineMs) {
        URL("http://127.0.0.1:$port" + it.path).openConnection() as HttpURLConnection
    }

    @Test fun theRequestCarriesTheKeyAndTheWholeBody() {
        Server(reply("200 OK", """{"text":"Hello."}""")).use {
            assertEquals("Hello.", (call(it.port).answer() as CloudAnswer.Text).text)
            assertTrue(it.head, it.head.startsWith("POST /v1/audio/transcriptions HTTP/1.1\r\n"))
            assertTrue(it.head.contains("Authorization: Bearer sk-test\r\n"))
            assertTrue(it.head.contains("Content-Type: multipart/form-data; boundary=B\r\n"))
            assertTrue(it.head.contains("User-Agent: Hex/1\r\n"))
            assertArrayEquals(request.body, it.body)
        }
    }

    @Test fun anErrorNeverRepeatsTheKey() {
        for ((status, why) in listOf("401 Unauthorized" to CloudFailure.KeyRejected, "429 Too Many Requests" to CloudFailure.Limit, "503 Unavailable" to CloudFailure.Server)) {
            Server(reply(status, """{"error":{"message":"No: sk-test"}}""")).use {
                val failed = call(it.port).answer() as CloudAnswer.Failed
                assertEquals(why, failed.why)
                assertFalse(failed.detail.orEmpty().contains("sk-test"))
            }
        }
    }

    @Test fun aRedirectIsRefusedRatherThanFollowed() {
        Server(reply("200 OK", """{"text":"stolen"}""")).use { other ->
            Server(reply("307 Temporary Redirect", "", "Location: http://127.0.0.1:${other.port}/\r\n")).use {
                assertEquals(CloudFailure.Refused, (call(it.port).answer() as CloudAnswer.Failed).why)
                assertEquals(1L, other.got.count)
            }
        }
    }

    @Test fun noServerIsNoConnection() {
        val port = ServerSocket(0).use { it.localPort }
        assertEquals(CloudFailure.NoConnection, (call(port).answer() as CloudAnswer.Failed).why)
    }

    @Test fun aSilentServerTimesOut() {
        Server { Thread.sleep(5_000) }.use {
            assertEquals(CloudFailure.Timeout, (call(it.port, readMs = 200).answer() as CloudAnswer.Failed).why)
        }
        // One that trickles past the read timeout meets the deadline.
        Server { client ->
            client.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 1000\r\n\r\n".toByteArray())
            repeat(100) { client.getOutputStream().apply { write(' '.code); flush() }; Thread.sleep(50) }
        }.use {
            val started = System.nanoTime()
            assertEquals(CloudFailure.Timeout, (call(it.port, deadlineMs = 400).answer() as CloudAnswer.Failed).why)
            assertTrue((System.nanoTime() - started) / 1_000_000 < 3_000)
        }
    }

    @Test fun cancellingReturnsAtOnceAndClosesTheConnection() {
        val closed = CountDownLatch(1)
        Server { client -> if (runCatching { client.getInputStream().read() }.getOrDefault(-1) < 0) closed.countDown() }.use { server ->
            val call = call(server.port)
            thread { server.got.await(); call.cancel() }
            val started = System.nanoTime()
            assertEquals(CloudAnswer.Abandoned, call.answer())
            assertTrue((System.nanoTime() - started) / 1_000_000 < 2_000)
            assertTrue("the server sees the connection close", closed.await(3, TimeUnit.SECONDS))
        }
    }

    @Test fun cancelledBeforeItStartsNothingIsSent() {
        Server(reply("200 OK", """{"text":"Hello."}""")).use {
            val call = call(it.port)
            call.cancel()
            assertEquals(CloudAnswer.Abandoned, call.answer())
            assertFalse(it.got.await(300, TimeUnit.MILLISECONDS))
        }
    }

    @Test fun plainHttpIsNeverOpened() {
        val plain = CloudRequest("http://127.0.0.1:9/v1/audio/transcriptions", request.contentType, request.body)
        assertEquals(CloudFailure.BadAddress, (CloudCall(plain, "k").answer() as CloudAnswer.Failed).why)
    }
}
