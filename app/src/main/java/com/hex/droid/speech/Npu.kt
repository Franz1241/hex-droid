package com.hex.droid.speech

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import android.os.Build
import android.provider.Settings
import com.hex.droid.R
import com.hex.droid.BuildConfig
import java.io.File
import java.security.MessageDigest

/** What runs today's model: the phone's NPU for Whisper's encoder with the processor for its decoder, or the processor alone. */
internal enum class Backend { Npu, Processor }

// All three downloads passed benchmark/npu-validation.md in the private worker.
// Quarantine a model here if field reports require another round of validation.
private val suspendedModels = emptySet<WhisperModel>()
internal val WhisperModel.npuSuspended get() = this in suspendedModels

/** What Hex knows about this phone's NPU, for one Android build and one Hex build ([system]): either one's update may bring
 * another driver or another library. Only an unfinished run and phone restarts survive updates. */
internal data class NpuRecord(
    val system: String,
    /** Null until Hex has asked, then whether it has a DSP library for this phone's NPU. */
    val supported: Boolean? = null,
    /** The models whose self-check came out wrong here: the NPU computes, but not what Whisper needs. */
    val wrong: Set<String> = emptySet(),
    /** Loads and decodes that failed in a row. */
    val failures: Int = 0,
    /** Times Hex's process crashed while the NPU ran. */
    val crashes: Int = 0,
    /** A run started and hasn't ended: still so in a new process means that run ended the old one. */
    val running: Boolean = false,
    /** Whether a dictation has been written with it, so Settings can say it works. */
    val worked: Boolean = false,
    /** Times the phone itself restarted while the NPU ran. Android records no app crash for that, and one is enough. */
    val resets: Int = 0,
    /** The phone's boot count when the unfinished run started, to tell a restart of the phone from one of the app. */
    val boot: Int? = null,
    val refusal: NpuRefusal? = null) {

    val givenUp get() = failures >= FAILURES || crashes >= CRASHES || resets > 0
    fun usable(model: WhisperModel) = mapOf(model to this).refusal(model) == null

    fun starting(boot: Int? = null) = copy(running = true, boot = boot, refusal = null)
    fun loaded() = copy(running = false)
    fun decoded() = copy(running = false, failures = 0, worked = true)
    fun failed() = copy(running = false, failures = failures + 1, refusal = NpuRefusal.Failed)
    fun computedWrong(model: WhisperModel) = copy(running = false, wrong = wrong + model.id)
    /** In a new process: a run the last one didn't end counts when that process [crashed], not when Android ended it. */
    fun reopened(crashed: Boolean, boot: Int? = null) = when {
        !running -> this
        // The phone has restarted since the run began: the run took the phone down, or was cut short with it.
        boot != null && this.boot != null && boot != this.boot -> copy(running = false, resets = resets + 1)
        else -> copy(running = false, crashes = crashes + if (crashed) 1 else 0)
    }

    companion object {
        const val FAILURES = 3
        const val CRASHES = 2
        /** The least the self-check may give, in thousandths. Measured: small 998, turbo 930, large-v3 983; another model's
         * output, or noise, gives under 200. */
        const val ALIKE = 800
    }
}

/** This phone's NPU for dictation: the DSP library, the [NpuRecord] and the rule for when to use it. Called under
 * [SpeechModel]'s lock, except [settings]. */
internal object Npu {
    /** ggml-hexagon's DSP library for Hexagon v75, the Snapdragon 8 Gen 3's (app/build.gradle.kts, prepareNpuLibrary). */
    private const val VERSION = 75
    private const val LIBRARY = "libggml-htp-v75.so"
    private const val LIBRARY_SHA256 = "be345e2f2e3e53c5a3d541ca404b02964bcc0f7f3a61b270b700ec845270c999"

    // Only the client writes preferences. The worker never trusts a second process's cached copy.
    private var records: Map<WhisperModel, NpuRecord>? = null
    /** The NPU failed since a model was last freed: the processor decodes until then, instead of failing every dictation. */
    private var resting: WhisperModel? = null

    /** A debug fixture's backend override must never apply to a real dictation on another thread. */
    private val fixture = ThreadLocal<Acting>()
    var acting: Acting?
        get() = if (BuildConfig.DEBUG) fixture.get() else null
        set(value) { if (value == null) fixture.remove() else fixture.set(value) }
    enum class Acting { ProcessorOnly, LoadFails, DecodeFails, ComputesWrong, WorkerDies, ValidateMaximum, ValidateHigh }
    val validating: WhisperModel? get() = when (acting) {
        Acting.ValidateMaximum -> WhisperModel.Maximum
        Acting.ValidateHigh -> WhisperModel.High
        else -> null
    }

    /** Dictation's NPU switch in Settings, on (Automatic) unless turned off. Turning it on again forgets what failed. */
    fun on(context: Context) = context.getSharedPreferences("speech", Context.MODE_PRIVATE).getBoolean("npu", true)
    fun turn(context: Context, model: WhisperModel, on: Boolean) {
        context.getSharedPreferences("speech", Context.MODE_PRIVATE).edit().putBoolean("npu", on).apply()
        SpeechModel.npuTurned(context, model, on)
    }

    @Synchronized fun settings(context: Context, model: WhisperModel = SpeechPreferences(context).whisper): NpuRecord? =
        current(context).getValue(model).takeIf { it.supported ?: (Build.SOC_MANUFACTURER in setOf("QTI", "Qualcomm")) }

    fun explanation(model: WhisperModel, record: NpuRecord?): Int? = when {
        model.npuSuspended -> R.string.npu_suspended
        record == null -> null
        record.resets > 0 -> R.string.npu_restart
        record.givenUp || model.id in record.wrong -> R.string.dictation_npu_unusable
        else -> when (record.refusal) {
            NpuRefusal.Thermal -> R.string.npu_thermal
            NpuRefusal.Battery -> R.string.npu_battery
            NpuRefusal.Memory -> R.string.npu_memory
            NpuRefusal.Busy -> R.string.npu_busy
            NpuRefusal.Failed -> R.string.npu_failed
            else -> null
        }
    }

    // No driver discovery in Settings, Diagnostics or the keyboard. The service probes on its first load.
    @Synchronized fun backends(context: Context, model: WhisperModel?): List<Backend> {
        if (model == null || acting == Acting.ProcessorOnly ||
            Build.SOC_MANUFACTURER !in setOf("QTI", "Qualcomm")) return listOf(Backend.Processor)
        return current(context).backends(model, on(context), resting == model, validating == model) {
            if (it == NpuRefusal.Busy) refused(context, model, it)
        }
    }

    @Synchronized fun rested() { resting = null }
    @Synchronized fun forget(context: Context, model: WhisperModel) {
        resting = null
        // Explicit retry is for the selected model only. Never erase a different model's reboot marker.
        val prior = current(context).getValue(model)
        if (!prior.running) save(context, model, NpuRecord(prior.system, supported = prior.supported))
    }

    /** Checked in both processes, including after binding / hashing and before a warm decode. */
    fun environment(context: Context, model: WhisperModel, warm: Boolean, validate: Boolean): NpuRefusal? {
        if (!model.allowsNpu(validate)) return NpuRefusal.Suspended
        val heat = runCatching { context.getSystemService(PowerManager::class.java)?.currentThermalStatus }.getOrNull()
        val battery = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                ?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MAX_VALUE)
        }.getOrNull()
        val memory = context.speechMemory()
        return npuEnvironment(heat, battery, memory != null && model.fitsNpu(memory.totalMem, memory.availMem,
            memory.threshold, memory.lowMemory || SpeechModel.debugLowMemory(), warm, validate))
    }

    @Synchronized fun refused(context: Context, model: WhisperModel, why: NpuRefusal) {
        val prior = current(context).getValue(model)
        if (!prior.running && prior.refusal != why) save(context, model, prior.copy(refusal = why))
    }

    /** Commit before any driver call. An unwritable crash marker is a refusal, too. */
    @Synchronized fun starting(context: Context, model: WhisperModel, warm: Boolean): Boolean {
        val all = current(context)
        val blocked = all.refusal(model, validating == model) ?: environment(context, model, warm, validating == model)
        if (blocked != null) { refused(context, model, blocked); return false }
        if (!save(context, model, all.getValue(model).starting(boot(context)))) {
            save(context, model, all.getValue(model).failed())
            return false
        }
        return true
    }

    @Synchronized fun ended(context: Context, model: WhisperModel, change: NpuRecord.() -> NpuRecord) {
        val prior = current(context).getValue(model)
        val next = prior.change()
        if (next.failures > prior.failures || next.wrong != prior.wrong || next.crashes > prior.crashes) resting = model
        save(context, model, next)
    }

    /** Called only from the worker after preflight and acquiring the process lease. */
    fun prepareWorker(context: Context): NpuRefusal? {
        if (try { WhisperNpu.version() != VERSION } catch (_: LinkageError) { true }) return NpuRefusal.Unsupported
        val folder = File(context.noBackupFilesDir, "npu")
        if (!install(context, folder)) return NpuRefusal.Failed
        WhisperNpu.prepare(folder.absolutePath)
        return null
    }

    private fun install(context: Context, folder: File): Boolean {
        val file = File(folder, LIBRARY)
        fun sound() = file.isFile && MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) } == LIBRARY_SHA256
        if (sound()) return true
        folder.mkdirs()
        val part = File(folder, "$LIBRARY.part")
        context.assets.open("npu/$LIBRARY").use { input -> part.outputStream().use { input.copyTo(it) } }
        return part.renameTo(file) && sound()
    }

    private fun prefs(context: Context) = context.getSharedPreferences("npu", Context.MODE_PRIVATE)

    private fun system(context: Context) =
        "${Build.FINGERPRINT} ${context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime}"

    private fun current(context: Context): Map<WhisperModel, NpuRecord> {
        records?.let { return it }
        val prefs = prefs(context)
        val system = system(context)
        val preferred = SpeechPreferences(context).whisper
        val scoped = prefs.contains("scoped")
        val all = WhisperModel.entries.associateWith { model ->
            val key = model.npuKey(scoped, preferred)
            val saved = NpuRecord(
                system = prefs.getString(key + "system", null).orEmpty(),
                supported = if (prefs.contains(key + "supported")) prefs.getBoolean(key + "supported", false) else null,
                wrong = prefs.getStringSet(key + "wrong", null).orEmpty().toSet(),
                failures = prefs.getInt(key + "failures", 0),
                crashes = prefs.getInt(key + "crashes", 0),
                running = prefs.getBoolean(key + "running", false),
                worked = prefs.getBoolean(key + "worked", false),
                resets = prefs.getInt(key + "resets", 0),
                boot = if (prefs.contains(key + "boot")) prefs.getInt(key + "boot", 0) else null,
                refusal = NpuRefusal.entries.find { it.name == prefs.getString(key + "refusal", null) }
            ).forBuild(system)
            if (saved.running) saved.reopened(crashed(context), boot(context)) else saved
        }
        records = all
        for ((model, record) in all) {
            if (prefs.getBoolean(model.id + ".running", false) || (!scoped && model == preferred))
                save(context, model, record)
        }
        return all
    }

    /** How this app's last process ended, as Android recorded it. */
    private fun crashed(context: Context): Boolean {
        val exits = runCatching { context.getSystemService(ActivityManager::class.java)
            ?.getHistoricalProcessExitReasons(context.packageName, 0, 1) }.getOrNull()
        return exits.orEmpty().firstOrNull()?.reason in setOf(ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR)
    }

    /** How many times this phone has started, or null where Android won't say. */
    private fun boot(context: Context): Int? = runCatching {
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT) }.getOrNull()

    private fun save(context: Context, model: WhisperModel, next: NpuRecord): Boolean {
        records = checkNotNull(records) + (model to next)
        val key = model.id + "."
        return prefs(context).edit().putBoolean("scoped", true)
            .putString(key + "system", next.system).putStringSet(key + "wrong", next.wrong)
            .putInt(key + "failures", next.failures).putInt(key + "crashes", next.crashes)
            .putBoolean(key + "running", next.running).putBoolean(key + "worked", next.worked)
            .putInt(key + "resets", next.resets).putString(key + "refusal", next.refusal?.name)
            .apply { if (next.boot == null) remove(key + "boot") else putInt(key + "boot", next.boot) }
            .apply { if (next.supported == null) remove(key + "supported") else putBoolean(key + "supported", next.supported) }.commit()
    }
}
