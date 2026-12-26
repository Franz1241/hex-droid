package com.hex.droid.speech

import com.hex.droid.BuildConfig

/** The exception exists only in a debug APK and is scoped to a single fixture request. */
internal fun WhisperModel.allowsNpu(validate: Boolean) = !npuSuspended || (BuildConfig.DEBUG && validate)

internal enum class NpuRefusal { Suspended, Restart, Busy, Thermal, Battery, Memory, Failed, Unsupported }

/** Older builds had one unnamed in-flight operation. Assign it once to the saved selection. */
internal fun WhisperModel.npuKey(scoped: Boolean, selected: WhisperModel) =
    if (!scoped && this == selected) "" else "$id."

internal fun NpuRecord.forBuild(build: String) = if (system == build) this else
    NpuRecord(build, running = running, resets = resets, boot = boot.takeIf { running })

/** PowerManager.THERMAL_STATUS_MODERATE is 2. ACTION_BATTERY_CHANGED reports tenths of a degree.
 * Missing readings fail closed. Memory includes working space above Android's low-memory threshold. */
internal fun npuEnvironment(thermal: Int?, battery: Int?, fits: Boolean): NpuRefusal? = when {
    thermal == null || thermal !in 0..1 -> NpuRefusal.Thermal
    battery == null || battery > 400 -> NpuRefusal.Battery
    !fits -> NpuRefusal.Memory
    else -> null
}

internal fun Map<WhisperModel, NpuRecord>.refusal(model: WhisperModel, validate: Boolean = false): NpuRefusal? {
    val record = getValue(model)
    return when {
        !model.allowsNpu(validate) -> NpuRefusal.Suspended
        record.resets > 0 -> NpuRefusal.Restart
        values.any { it.running } -> NpuRefusal.Busy
        record.supported == false -> NpuRefusal.Unsupported
        record.givenUp || model.id in record.wrong -> NpuRefusal.Failed
        else -> null
    }
}

/** Every NPU attempt has the same model on CPU as its first fallback. */
internal fun Map<WhisperModel, NpuRecord>.backends(
    model: WhisperModel?, on: Boolean, resting: Boolean, validate: Boolean = false,
    refused: (NpuRefusal) -> Unit = {}
): List<Backend> {
    if (model != null && on && !resting) {
        val why = refusal(model, validate)
        if (why == null) return listOf(Backend.Npu, Backend.Processor)
        refused(why)
    }
    return listOf(Backend.Processor)
}

/** Process-wide, even if Android recreates the Service. Only exit can release the lease.
 * A failed operation, a load-only test or a second bind cannot reopen the driver. */
internal class NpuSession {
    private enum class State { New, Opening, Ready, Decoding, Retired }
    private var state = State.New

    @Synchronized fun beginLoad(claim: () -> Boolean): Boolean {
        if (state != State.New) return false
        state = State.Retired
        if (!claim()) return false
        state = State.Opening
        return true
    }

    @Synchronized fun beginDecode(): Boolean {
        if (state != State.Ready) return false
        state = State.Decoding
        return true
    }

    @Synchronized fun finish(usable: Boolean) {
        if (state == State.Opening || state == State.Decoding) state = if (usable) State.Ready else State.Retired
    }

    @Synchronized fun retire() { state = State.Retired }
}

internal fun validNpuAudio(count: Int, bytes: Int) = count in 1..60 * 16_000 && bytes == count * 2

/** A failed or cancelled worker is discarded in either case. Only a real fault counts against
 * this model. Empty, successfully decoded speech is a success. */
internal fun NpuRecord.completed(model: WhisperModel, decode: Boolean, ok: Boolean, why: NpuRefusal?,
                                 alike: Int, died: Boolean, cancelled: Boolean): NpuRecord = when {
    died -> failed().copy(crashes = crashes + 1)
    why == NpuRefusal.Unsupported -> loaded().copy(supported = false)
    why == NpuRefusal.Failed -> failed()
    why != null -> loaded().copy(refusal = why)
    alike in 0 until NpuRecord.ALIKE -> computedWrong(model)
    !ok && cancelled -> loaded()
    !ok -> failed()
    decode -> decoded().copy(supported = true)
    else -> loaded().copy(supported = true)
}

/** v75 holds its power vote until process death. Allow an entire minute's recording
 * after preparation but keep only a short window for a follow-up after decoding. */
internal fun modelIdleMs(npu: Boolean, recording: Boolean) = when {
    !npu -> 120_000L
    recording -> 75_000L
    else -> 15_000L
}
