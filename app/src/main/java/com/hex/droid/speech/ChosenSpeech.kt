package com.hex.droid.speech

import android.content.Context

/** What became of a dictation's request to the provider, for Labs › Diagnostics: how long it took, and why it failed (null
 * when the provider wrote the text). */
internal class CloudTry(val millis: Long, val failed: CloudFailure?)

/** The recognizer every dictation surface uses: the phone's ([LocalSpeech]), or with Settings › Dictation › Transcription ›
 * Cloud the provider's, and the phone's again for the same audio whenever the provider gives no text, so nothing said is
 * lost. It runs where the phone's does, on MicCapture's transcription thread, and its text takes the same way from there. */
internal class ChosenSpeech(private val phone: Recognizer, private val key: (CloudSpeech) -> String?,
                            private val call: (CloudRequest, String) -> CloudCalling = { request, key -> CloudCall(request, key) }) : Recognizer {
    constructor(app: Context) : this(LocalSpeech(app), CloudKeys(app)::key)

    /** The request in progress, the job last discarded and the job the phone last took on, so [abort] stops whichever runs. */
    @Volatile private var calling: CloudCalling? = null
    @Volatile private var abandoned = 0L
    @Volatile private var onPhone = 0L
    @Volatile private var spent: SpeechModel.Spent? = null
    @Volatile private var tried: Pair<Long, CloudTry>? = null

    /** With Cloud the phone's model isn't loaded ahead, which would cost its memory for nothing: a fallback loads it then. It
     * is loaded ahead when the phone will write the text anyway: no key saved, or the last request failed. */
    override fun prepare(options: SpeechOptions): Boolean {
        val cloud = options.cloud
        if (cloud != null && cloudRoute(options) != CloudRoute.Phone && !failing && cloud.base != null && key(cloud) != null) return false
        return phone.prepare(options)
    }

    override fun decode(pcm: ShortArray, count: Int, options: SpeechOptions, job: Long): Heard {
        val cloud = options.cloud
        val route = cloudRoute(options)
        if (cloud == null || route == CloudRoute.Phone) return onPhone(pcm, count, options, job)
        val started = System.nanoTime()
        val answer = ask(cloud, route, pcm, count, options, job).let {
            // MicCapture heard speech in this audio, so an answer with no word in it is the provider's miss, not silence.
            if (it is CloudAnswer.Text && it.text.none(Char::isLetterOrDigit)) CloudAnswer.Failed(CloudFailure.Empty) else it
        }
        val ended = System.nanoTime()
        val millis = (ended - started) / 1_000_000
        return when (answer) {
            is CloudAnswer.Text -> {
                failing = false
                spent = SpeechModel.Spent(job, started, ended, -1, null, false, RanOn.Cloud, cloud = CloudTry(millis, null))
                Heard(answer.text.trim(), spoken = cloudLanguage(answer.text, answer.language, options.candidates))
            }
            is CloudAnswer.Failed -> {
                // An empty answer still came from a provider that works.
                failing = answer.why != CloudFailure.Empty
                tried = job to CloudTry(millis, answer.why)
                val heard = onPhone(pcm, count, options, job)
                Heard(heard.text, heard.note ?: if (abandoned == job) null else cloudNote(answer.why), heard.spoken)
            }
            CloudAnswer.Abandoned -> Heard(null)
        }
    }

    private fun ask(cloud: CloudSpeech, route: CloudRoute, pcm: ShortArray, count: Int, options: SpeechOptions, job: Long): CloudAnswer {
        if (cloud.base == null) return CloudAnswer.Failed(CloudFailure.BadAddress)
        val key = key(cloud) ?: return CloudAnswer.Failed(CloudFailure.NoKey)
        val request = cloudRequest(cloud, route, options.languages, options.recognitionHints, pcm, count)
            ?: return CloudAnswer.Failed(CloudFailure.BadAddress)
        val current = call(request, key)
        calling = current
        try {
            // Set before the check: abort either sees the call and stops it, or this sees the job discarded.
            return if (abandoned == job) CloudAnswer.Abandoned else current.answer()
        } finally {
            calling = null
        }
    }

    private fun onPhone(pcm: ShortArray, count: Int, options: SpeechOptions, job: Long): Heard {
        onPhone = job
        return if (abandoned == job && job != 0L) Heard(null) else phone.decode(pcm, count, options, job)
    }

    override fun abort(job: Long) {
        abandoned = job
        calling?.cancel()
        // Only then: naming a job to the phone's model loads its library, which a cloud dictation never needed.
        if (onPhone == job) phone.abort(job)
    }

    override fun spent(job: Long) = spent?.takeIf { it.job == job }
        ?: phone.spent(job)?.let { ran -> tried?.takeIf { it.first == job }?.let { ran.after(it.second) } ?: ran }

    override fun timed(times: DictationTimes, options: SpeechOptions) = phone.timed(times, options)

    companion object {
        /** The last request in this process failed, whichever surface made it. */
        @Volatile internal var failing = false
    }
}

/** Settings' Test: the request a dictation makes, with 1.1 s of silence, so the address, the key and the model are all tried.
 * Null when there is no usable address. */
internal fun cloudTest(cloud: CloudSpeech, key: String): CloudCalling? =
    cloudRequest(cloud, CloudRoute.Transcribe, emptyList(), emptyList(), ShortArray(17_600), 17_600)?.let { CloudCall(it, key) }
