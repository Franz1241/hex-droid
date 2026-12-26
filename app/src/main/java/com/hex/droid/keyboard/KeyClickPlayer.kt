package com.hex.droid.keyboard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import java.io.IOException
import java.nio.ByteBuffer

/** System delegates to Android. Only synthetic themes need a pool, shared across keyboard showings. */
internal class KeyClickPlayer(private val context: Context) {
    private class Bank(val theme: KeyClickTheme) {
        var pool: SoundPool? = null
        lateinit var cycles: Array<KeyClickCycle>
        val volume = FloatArray(KeySound.entries.size)
        val mix = when (theme) {
            KeyClickTheme.Marble, KeyClickTheme.MarbleDry, KeyClickTheme.MarbleRing -> MarbleMix()
            else -> null
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("Hex key sounds").apply { start() }
    private val loader = Handler(thread.looper)
    private val audio = context.getSystemService(AudioManager::class.java)
    @Volatile private var requested: Bank? = null
    private var ready: Bank? = null
    private var warmOnReady = false
    private var ringerMode = audio?.ringerMode ?: AudioManager.RINGER_MODE_SILENT
    private val audible get() = KeyClick.audible(requested != null, ringerMode)
    private val ringerChanged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            ringerMode = intent.getIntExtra(AudioManager.EXTRA_RINGER_MODE, AudioManager.RINGER_MODE_SILENT)
        }
    }

    init {
        val filter = IntentFilter(AudioManager.RINGER_MODE_CHANGED_ACTION)
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(ringerChanged, filter, Context.RECEIVER_NOT_EXPORTED)
        else context.registerReceiver(ringerChanged, filter)
    }

    fun configure(enabled: Boolean, percent: Int, theme: KeyClickTheme) {
        val next = if (enabled) theme else null
        if (requested?.theme != next) select(next)
        val bank = requested ?: return
        val level = KeyClick.scalar(percent)
        for (sound in KeySound.entries) bank.volume[sound.ordinal] = level * sound.trim(theme)
    }

    private fun select(theme: KeyClickTheme?) {
        stopPreview()
        warmOnReady = false
        val previous = requested
        val next = theme?.let { Bank(it) }
        requested = next
        ready = if (theme == KeyClickTheme.System) next else null
        loader.post {
            previous?.pool?.release()
            if (next != null && theme != KeyClickTheme.System && requested === next) load(next)
        }
    }

    // All file access, SoundPool creation, decode callbacks and releases share the loader looper.
    // Publish only a complete bank, and never an obsolete one (even after A -> B -> A).
    private fun load(bank: Bank) {
        val rate = KeyClickPcm.outputRate(audio?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE))
        val pool = SoundPool.Builder().setMaxStreams(KeyClick.STREAMS).setAudioAttributes(AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
        bank.pool = pool
        val loading = IntArray(KeySound.voices.size * KeySound.TAKES)
        var pending = 0
        pool.setOnLoadCompleteListener { _, id, status ->
            if (requested !== bank) return@setOnLoadCompleteListener
            val index = loading.indexOf(id)
            if (index < 0 || id == 0) return@setOnLoadCompleteListener
            if (status != 0) loading[index] = 0
            if (--pending != 0) return@setOnLoadCompleteListener
            val voices = Array(KeySound.voices.size) {
                KeyClickCycle(loading.copyOfRange(it * KeySound.TAKES, (it + 1) * KeySound.TAKES))
            }
            bank.cycles = Array(KeySound.entries.size) { voices[KeySound.entries[it].voice(bank.theme).ordinal] }
            main.post {
                if (requested === bank) {
                    ready = bank
                    if (warmOnReady) warmUp()
                    if (previewIndex == 0) preview.run()
                }
            }
        }
        for (sound in KeySound.voices) for (take in 0 until KeySound.TAKES) {
            if (requested !== bank) return
            val id = try {
                loadSample(pool, sound.asset(bank.theme, take), rate)
            } catch (_: IOException) { 0 }
            if (id != 0) {
                loading[sound.ordinal * KeySound.TAKES + take] = id
                pending++
            }
        }
    }

    private fun loadSample(pool: SoundPool, path: String, rate: Int): Int {
        if (rate != KeyClickPcm.RATE) {
            // Keep the converted WAV in memory. SoundPool duplicates the fd before returning.
            try {
                val wav = KeyClickPcm.atRate(context.assets.open(path).use { it.readBytes() }, rate)
                val fd = Os.memfd_create("key-click", 0)
                try {
                    val bytes = ByteBuffer.wrap(wav)
                    while (bytes.hasRemaining()) Os.write(fd, bytes)
                    val id = pool.load(fd, 0, wav.size.toLong(), 1)
                    if (id != 0) return id
                } finally {
                    Os.close(fd)
                }
            } catch (_: ErrnoException) {
                // Fall back to Android's mixer if anonymous files are unavailable.
            } catch (_: IOException) {
                // The original asset can still be played directly.
            }
        }
        return context.assets.openFd(path).use { pool.load(it, 1) }
    }

    /** Give the output a single silent start as the keys appear. No loop, queued key or consumed take. */
    fun warmUp() {
        val bank = requested ?: return
        if (bank.theme == KeyClickTheme.System) return
        warmOnReady = ready == null
        if (warmOnReady || !audible) return
        val id = bank.cycles[KeySound.Standard.ordinal].peek()
        if (id != 0) bank.pool?.play(id, 0f, 0f, 0, 0, 1f)
    }

    fun cancelWarmUp() { warmOnReady = false }

    /** Drop early presses instead of playing them late. No allocations, asset access or scheduling here. */
    fun play(sound: KeySound = KeySound.Standard) {
        val bank = ready ?: return
        if (!audible) return
        val volume = bank.volume[sound.ordinal]
        val pool = bank.pool
        if (pool == null) {
            // The explicit-volume overload takes a raw scalar and respects our own enable switch.
            audio?.playSoundEffect(sound.systemEffect, volume)
            return
        }
        val id = bank.cycles[sound.ordinal].next()
        if (id == 0) return
        val gain = bank.mix?.gain(volume, SystemClock.uptimeMillis()) ?: volume
        pool.play(id, gain, gain, 1, 0, 1f)
    }

    private var previewIndex = -1
    private val preview = object : Runnable {
        private val burst = arrayOf(KeySound.Standard, KeySound.Standard, KeySound.Standard, KeySound.Space, KeySound.Delete)
        override fun run() {
            play(burst[previewIndex++])
            if (previewIndex < burst.size && ready != null) main.postDelayed(this, KeyClick.PREVIEW_INTERVAL_MS)
            else previewIndex = -1
        }
    }

    private fun stopPreview() {
        main.removeCallbacks(preview)
        previewIndex = -1
    }

    fun audition(theme: KeyClickTheme, percent: Int, burst: Boolean) {
        configure(true, percent, theme)
        stopPreview()
        if (burst) {
            previewIndex = 0
            if (ready != null) preview.run()
        } else play()
    }

    fun release() {
        context.unregisterReceiver(ringerChanged)
        select(null)
        thread.quitSafely()
    }
}
