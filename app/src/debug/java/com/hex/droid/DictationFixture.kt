package com.hex.droid

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioRecord
import android.os.SystemClock
import android.util.Log
import com.hex.droid.diagnostics.wavSamples
import com.hex.droid.speech.*
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Debug only, DUMP protected. See benchmark/npu-validation.md. Reports metadata only.
 * Without a stage, --es wav clip.wav uses a synthetic WAV in cache with the owner's options.
 * --es npu ProcessorOnly|LoadFails|DecodeFails|ComputesWrong|WorkerDies injects a single test.
 * ValidateMaximum is accepted only with an explicit large-v3 validation stage. */
class DictationFixture : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.getStringExtra("stage") != "mic") runFixture(context, intent) {}
    }

    fun runFixture(context: Context, intent: Intent, done: () -> Unit) {
        val app = context.applicationContext
        if (intent.getStringExtra("stage") == "stop") {
            active?.let { SpeechModel.abort(it) }
            SpeechModel.releaseSoon()
            return
        }
        // A decode can outlast the broadcast deadline. Never hold the receiver open for it.
        work.execute {
            val run = intent.getLongExtra("run", 0)
            try {
                val result = synchronized(SpeechModel) { dictate(app, intent) }
                Log.d(TAG, "run=$run $result")
            } catch (e: Exception) {
                Log.d(TAG, "run=$run failed=${e.javaClass.simpleName}")
            } finally { active = null; Npu.acting = null; done() }
        }
    }

    private fun dictate(app: Context, intent: Intent): String {
        val stage = intent.getStringExtra("stage")
        if (stage == "hide") {
            SpeechModel.releaseSoon() // same trim request as the IME
            return "trim=requested"
        }
        if (stage == "tiny") return "stage=tiny ok=${SpeechModel.fixtureTiny(app)}"
        val model = intent.getStringExtra("model")?.let { id -> WhisperModel.entries.single { it.id == id } }
            ?: SpeechPreferences(app).whisper
        Npu.acting = intent.getStringExtra("npu")?.let(Npu.Acting::valueOf)
        if (Npu.validating != null) {
            require(stage in setOf("load", "check", "decode", "long", "mic"))
            require(model == Npu.validating)
        }
        if (intent.getBooleanExtra("free", false)) SpeechModel.releaseSoon()
        val start = SystemClock.elapsedRealtime()
        if (stage == "load" || stage == "check") {
            val ok = SpeechModel.probeNpu(app, model, loadOnly = stage == "load")
            return "stage=$stage model=${model.id} ok=$ok elapsedMs=${SystemClock.elapsedRealtime() - start} " +
                "refusal=${Npu.settings(app, model)?.refusal}"
        }
        val pcm = if (stage == null) {
            wavSamples(File(app.cacheDir, File(intent.getStringExtra("wav")!!).name).readBytes())
        } else {
            require(stage in setOf("decode", "long", "mic"))
            require(ModelStore.whisper(model).installed(app) != null)
            val asset = if (stage == "long") "npu-validation-long.wav" else "npu-validation.wav"
            wavSamples(app.assets.open(asset).use { it.readBytes() })
        } ?: error("Bad WAV")
        val spoken = if (stage == "long") DictationLanguage.English else DictationLanguage.Spanish
        val options = if (stage != null) SpeechOptions(Style.Polished, spoken, clean = false,
            translate = false, whisper = model) else SpeechPreferences(app).options(null).copy(
            cloud = null, whisper = model, fastEnglish = false).let { o ->
                intent.getStringExtra("hints")?.split(',')?.let { o.copy(vocabulary = it, hints = it) } ?: o
            }
        val mic = if (stage == "mic") liveMicrophone() else null
        try {
            val job = -SystemClock.uptimeMillis()
            active = job
            val started = SystemClock.elapsedRealtime()
            val read = SpeechModel.prepare(app, options)
            val prepared = SystemClock.elapsedRealtime()
            val cancel = intent.getLongExtra("cancel", -1).takeIf { it >= 0 }
                ?.let { timer.schedule({ SpeechModel.abort(job) }, it, TimeUnit.MILLISECONDS) }
            val heard = try { SpeechModel.decode(app, pcm, pcm.size, options, job) } finally { cancel?.cancel(false) }
            val ended = SystemClock.elapsedRealtime()
            val spent = SpeechModel.spent(job)
            val times = spent?.timings
            if (mic != null) check(mic.activeRecordingConfiguration?.isClientSilenced == false)
            if (intent.getBooleanExtra("trim", false)) SpeechModel.releaseSoon()
            return "stage=${stage ?: "wav"} model=${spent?.whisperId} backend=${spent?.backend} ok=${!heard.text.isNullOrBlank()} " +
                "audioMs=${pcm.size / 16} loadMs=${prepared - started} fresh=$read decodeMs=${ended - prepared} " +
                "cpuMs=${spent?.cpuMs} encoderMs=${times?.get(1)?.div(1000)} refusal=${Npu.settings(app, model)?.refusal}"
        } finally {
            mic?.release()
            pcm.fill(0)
        }
    }

    // Explicit, supervised last stage only. Open the same recording source while dictating
    // the synthetic fixture. Never read, play, save or send any microphone samples.
    private fun liveMicrophone(): AudioRecord {
        val mic = speechRecorder(null, 16_000)
        try {
            mic.startRecording()
            check(mic.recordingState == AudioRecord.RECORDSTATE_RECORDING)
            return mic
        } catch (e: Exception) { mic.release(); throw e }
    }

    private companion object {
        const val TAG = "HexFixture"
        @Volatile var active: Long? = null
        val work = Executors.newSingleThreadExecutor()
        val timer = Executors.newSingleThreadScheduledExecutor()
    }
}

/** A microphone needs a visible, permissioned app. This debug-only window lives for one
 * explicit fixture call, never asks for permission, touches an editor or plays a sound. */
class MicrophoneFixture : android.app.Activity() {
    private var started = false
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null || intent.getStringExtra("stage") != "mic") { finish(); return }
        setContentView(android.widget.TextView(this).apply {
            setText(R.string.npu_mic_fixture)
            setPadding(48, 40, 48, 40)
        })
    }
    override fun onWindowFocusChanged(focus: Boolean) {
        super.onWindowFocusChanged(focus)
        if (!focus || started || isFinishing) return
        started = true
        DictationFixture().runFixture(this, intent) { runOnUiThread { finish() } }
    }
}
