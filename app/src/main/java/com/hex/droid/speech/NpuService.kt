package com.hex.droid.speech

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.IBinder
import android.os.Process
import android.os.SharedMemory
import android.util.Log
import com.hex.droid.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteOrder
import java.nio.channels.FileLock
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** The only process allowed to touch WhisperNpu. One binding owns the whole Whisper context,
 * including its CPU decoder. No native pointers or encoder buffers cross the process boundary. */
internal class NpuService : Service() {
    private companion object {
        val session = NpuSession()
        // Hold the descriptor until process death, including on a failed open. Even a replacement
        // process racing an old client death notification cannot enter FastRPC while we own this.
        var lease: FileLock? = null
        val watchdog = Executors.newSingleThreadScheduledExecutor()
    }

    private var parent: IBinder? = null
    private lateinit var model: WhisperModel
    private var validate = false
    @Volatile private var handle = 0L

    private fun exit() {
        session.retire()
        // Do not walk native destructors, unmap DMA, or recycle this process.
        Process.killProcess(Process.myPid())
    }

    override fun onBind(intent: Intent) = endpoint
    override fun onUnbind(intent: Intent): Boolean { exit(); return false }
    override fun onDestroy() { exit() }

    private fun refusal(why: NpuRefusal) = Bundle().apply { putString("refusal", why.name) }

    private fun healthy(stage: String): Boolean {
        val state = WhisperNpu.state()
        if (BuildConfig.DEBUG) Log.d("HexFixture", "worker=${Process.myPid()} stage=$stage state=$state shared=${WhisperNpu.shared()}")
        return state == 1
    }

    private inline fun guarded(action: () -> Bundle): Bundle {
        val timer = watchdog.schedule({ exit() }, 75, TimeUnit.SECONDS)
        var usable = false
        try {
            return action().also { usable = it.getBoolean("ready") }
        } catch (_: Exception) {
            return refusal(NpuRefusal.Failed)
        } catch (_: LinkageError) {
            return refusal(NpuRefusal.Unsupported)
        } finally {
            timer.cancel(false)
            session.finish(usable)
        }
    }

    private val endpoint = object : INpuWorker.Stub() {
        override fun open(owner: IBinder, index: Int, threads: Int, validation: Boolean, loadOnly: Boolean): Bundle {
            if (!session.beginLoad {
                lease = FileOutputStream(File(noBackupFilesDir, "npu.lock"), true).channel.tryLock()
                lease != null
            }) return refusal(NpuRefusal.Busy)
            return guarded {
                parent = owner
                owner.linkToDeath({ exit() }, 0)
                model = WhisperModel.entries[index]
                validate = BuildConfig.DEBUG && validation
                val file = ModelStore.whisper(model).installed(this@NpuService) ?: return@guarded refusal(NpuRefusal.Failed)
                Npu.environment(this@NpuService, model, false, validate)?.let { return@guarded refusal(it) }
                Npu.prepareWorker(this@NpuService)?.let { return@guarded refusal(it) }
                handle = WhisperNpu.load(assets, file.absolutePath, weightsOnly = true)
                if (handle == 0L || !healthy("load")) return@guarded refusal(NpuRefusal.Failed)
                if (BuildConfig.DEBUG && loadOnly) return@guarded Bundle().apply { putBoolean("loaded", true) }
                Npu.environment(this@NpuService, model, true, validate)?.let { return@guarded refusal(it) }
                val alike = WhisperNpu.check(handle, index, threads)
                if (!healthy("check")) return@guarded refusal(NpuRefusal.Failed)
                Bundle().apply {
                    putInt("alike", alike)
                    putBoolean("ready", alike >= NpuRecord.ALIKE)
                }
            }
        }

        override fun decode(audio: SharedMemory, count: Int, threads: Int, pool: Int, mask: Long,
                            languages: String, last: String?, translate: Boolean, prompts: Array<String?>?,
                            job: Long, testDeath: Boolean): Bundle = audio.use {
            if (!session.beginDecode()) return refusal(NpuRefusal.Busy)
            guarded {
                check(lease?.isValid == true && parent?.isBinderAlive == true)
                require(validNpuAudio(count, audio.size))
                val candidates = languages.split(',').map { requireNotNull(DictationLanguage.matching(it)) }
                val rule = LanguageRule(candidates, DictationLanguage.matching(last))
                Npu.environment(this@NpuService, model, true, validate)?.let { return@guarded refusal(it) }
                if (BuildConfig.DEBUG && testDeath) exit()
                if (!WhisperNpu.threadPool(handle, pool, mask)) return@guarded refusal(NpuRefusal.Failed)
                val cpu = Process.getElapsedCpuTime()
                val pcm = ShortArray(count)
                val buffer = audio.mapReadOnly()
                try { buffer.order(ByteOrder.nativeOrder()).asShortBuffer().get(pcm) }
                finally { SharedMemory.unmap(buffer) }
                val text = try {
                    WhisperNpu.decode(handle, model.shortWindow, pcm, count, threads, languages, translate, prompts, job, rule)
                } finally { pcm.fill(0) }
                if (!healthy("decode")) return@guarded refusal(NpuRefusal.Failed)
                Bundle().apply {
                    putBoolean("ready", text != null)
                    putByteArray("text", text)
                    putLongArray("timings", WhisperNpu.timings())
                    putLongArray("language", WhisperNpu.language())
                    putLong("cpu", Process.getElapsedCpuTime() - cpu)
                }
            }
        }

        override fun abort(job: Long) { if (handle != 0L) WhisperNpu.abort(job) }
        override fun retire() = exit()
    }
}
