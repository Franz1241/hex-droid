package com.hex.droid.speech

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.Bundle
import android.os.DeadObjectException
import android.os.IBinder
import android.os.SharedMemory
import android.system.OsConstants
import android.util.Log
import com.hex.droid.BuildConfig
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Owned by SpeechModel under its monitor. Only cancellation and Binder callbacks can race a call.
 * Never follow an automatic service reconnection. A death means the recording goes to the CPU. */
internal class NpuClient(private val app: Context, private val model: WhisperModel) : ServiceConnection {
    private companion object {
        val callbacks = Executors.newSingleThreadExecutor()
    }

    private val owner = Binder()
    private val bound = CountDownLatch(1)
    private val died = CountDownLatch(1)
    private var binding = false
    @Volatile private var remote: INpuWorker? = null
    private var crashed = false
    var timings: LongArray? = null
        private set
    var language: LongArray? = null
        private set
    var cpuMs = 0L
        private set

    override fun onServiceConnected(name: ComponentName, service: IBinder) {
        if (bound.count != 0L) try {
            service.linkToDeath({ died.countDown() }, 0)
            remote = INpuWorker.Stub.asInterface(service)
        } catch (_: Exception) { died.countDown() }
        finally { bound.countDown() }
    }
    override fun onNullBinding(name: ComponentName) = bound.countDown()
    override fun onBindingDied(name: ComponentName) = bound.countDown()
    override fun onServiceDisconnected(name: ComponentName) = bound.countDown()

    fun close() {
        if (!binding) return
        binding = false
        // Unbind first so Android doesn't respawn a bound service when we request exit.
        runCatching { app.unbindService(this) }
        remote?.let {
            runCatching { it.retire() }
            // Bound the wait. The process-wide file lease protects a subsequent open even on timeout.
            died.await(2, TimeUnit.SECONDS)
        }
        remote = null
    }

    fun abort(job: Long) { runCatching { remote?.abort(job) } }

    private fun call(warm: Boolean, cancelled: () -> Boolean = { false }, action: () -> Bundle?): Bundle? {
        if (!Npu.starting(app, model, warm)) return null
        val result = try {
            action()
        } catch (_: DeadObjectException) {
            crashed = true
            null
        } catch (_: Exception) { null }
        val why = result?.getString("refusal")?.let { NpuRefusal.valueOf(it) }
        val alike = result?.getInt("alike", -1) ?: -1
        val ok = result?.getBoolean("ready") == true || result?.getBoolean("loaded") == true
        Npu.ended(app, model) {
            completed(model, warm, ok, why, alike, crashed || (!ok && died.count == 0L), cancelled())
        }
        return result.takeIf { ok }
    }

    fun open(threads: Int, loadOnly: Boolean = false): Boolean {
        val result = call(warm = false) {
            binding = app.bindService(Intent(app, NpuService::class.java), Context.BIND_AUTO_CREATE, callbacks, this)
            if (!binding || !bound.await(5, TimeUnit.SECONDS)) return@call null
            val reply = remote?.open(owner, model.ordinal, threads, Npu.validating == model, loadOnly)
            if (BuildConfig.DEBUG) Log.d("HexFixture", "model=${model.id} check=${reply?.getInt("alike", -1)}")
            when (Npu.acting) {
                Npu.Acting.LoadFails -> null
                Npu.Acting.ComputesWrong -> Bundle().apply { putInt("alike", 0) }
                else -> reply
            }
        }
        if (result == null || loadOnly) close()
        return result != null
    }

    fun decode(pcm: ShortArray, count: Int, threads: Int, pool: Int, mask: Long, languages: String,
               last: String?, translate: Boolean, prompts: Array<String?>?, job: Long, cancelled: () -> Boolean): ByteArray? {
        val reply = call(warm = true, cancelled) {
            require(count <= pcm.size && validNpuAudio(count, count * 2))
            SharedMemory.create("speech", count * 2).use { audio ->
                val buffer = audio.mapReadWrite()
                try { buffer.order(ByteOrder.nativeOrder()).asShortBuffer().put(pcm, 0, count) }
                finally { SharedMemory.unmap(buffer) }
                check(audio.setProtect(OsConstants.PROT_READ))
                remote?.decode(audio, count, threads, pool, mask, languages, last, translate, prompts, job,
                    Npu.acting == Npu.Acting.WorkerDies).takeUnless { Npu.acting == Npu.Acting.DecodeFails }
            }
        }
        timings = reply?.getLongArray("timings")
        language = reply?.getLongArray("language")
        cpuMs += reply?.getLong("cpu") ?: 0L
        return reply?.getByteArray("text")
    }
}
