package com.hex.droid.keyboard

import android.media.AudioManager
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.random.Random

/** Sound on keypress and its volume slider. Android applies system volume and Do Not Disturb to the resulting sound. */
internal object KeyClick {
    const val MIN = 5
    const val MAX = 100
    const val STEP = 5
    const val DEFAULT = 80 // -6 dB, the Galaxy's default system effect attenuation.
    const val PREVIEW_INTERVAL_MS = 105L
    const val STREAMS = 4

    fun clamp(percent: Int) = percent.coerceIn(MIN, MAX)

    /** Raw amplitude, 3 dB quieter per 10% below full volume. */
    fun scalar(percent: Int): Float = 10f.pow((clamp(percent) - MAX) * 0.3f / 20f)

    fun audible(enabled: Boolean, ringerMode: Int) = enabled && ringerMode == AudioManager.RINGER_MODE_NORMAL
}

internal enum class KeyClickTheme(val folder: String) {
    Marble("marble"), MarbleDry("marble-dry"), MarbleRing("marble-ring"), System("system"),
    Creamy("creamy"), SoftTap("soft"), Clicky("clicky"), Classic("classic");

    companion object {
        fun matching(key: String?) = when (key) {
            "marble-short" -> Marble
            else -> entries.firstOrNull { it.folder == key } ?: Marble
        }
    }
}

/** Limit only the incoming tap. Marble peaks below .71, then below .071 after
 * 12 ms. Allow one extra 4 ms mixer block before counting a tap as a tail. */
internal class MarbleMix {
    private val starts = LongArray(KeyClick.STREAMS - 1) { -16L }
    private val gains = FloatArray(starts.size)
    private var next = 0

    fun gain(volume: Float, nowMs: Long): Float {
        // .71 * 1.4 < 1. Reserve at least .1 per slot for tails or further
        // simultaneous presses, even if the last tap in that slot was quiet.
        var available = 1.4f
        for (i in starts.indices) {
            available -= if (nowMs - starts[i] < 16) maxOf(.1f, gains[i]) else .1f
        }
        val gain = minOf(volume, available)
        starts[next] = nowMs
        gains[next] = gain
        next = (next + 1) % starts.size
        return gain
    }
}

/** Classic's original files are peak-normalised. Bring each to about -23 dBFS per 40 ms at playback. */
internal enum class KeySound(private val stem: String, private val classicTrim: Float, val systemEffect: Int) {
    Standard("standard", .89f, AudioManager.FX_KEYPRESS_STANDARD),
    Delete("delete", .8f, AudioManager.FX_KEYPRESS_DELETE),
    Space("space", .69f, AudioManager.FX_KEYPRESS_SPACEBAR),
    Return("return", .57f, AudioManager.FX_KEYPRESS_RETURN),
    Modifier("modifier", 1f, AudioManager.FX_KEYPRESS_STANDARD);

    fun voice(theme: KeyClickTheme) = when {
        this != Modifier -> this
        theme == KeyClickTheme.SoftTap -> Space
        else -> Standard
    }

    fun asset(theme: KeyClickTheme, take: Int) = "key-clicks/${theme.folder}/${voice(theme).stem}-$take.wav"
    fun trim(theme: KeyClickTheme) = if (theme == KeyClickTheme.Classic) voice(theme).classicTrim else 1f

    companion object {
        val voices = listOf(Standard, Delete, Space, Return)
        const val TAKES = 4
    }
}

/** Shuffle on the loader. No immediate repeats, even when wrapping back to the first group. */
internal class KeyClickCycle(loaded: IntArray, random: Random = Random.Default) {
    private val ids: IntArray
    private var index = 0

    init {
        val takes = loaded.filter { it != 0 }.toIntArray()
        if (takes.size < 2) {
            ids = intArrayOf(takes.firstOrNull() ?: 0)
        } else {
            ids = IntArray(takes.size * 32)
            for (start in ids.indices step takes.size) {
                takes.shuffle(random)
                if (start > 0 && takes.first() == ids[start - 1]) takes.swap(0, 1)
                takes.copyInto(ids, start)
            }
            // With two takes the entire sequence already alternates.
            if (ids.last() == ids.first()) ids.swap(ids.lastIndex, ids.lastIndex - 1)
        }
    }

    private fun IntArray.swap(i: Int, j: Int) {
        val tmp = this[i]
        this[i] = this[j]
        this[j] = tmp
    }

    fun peek() = ids[index]
    fun next(): Int {
        val id = peek()
        if (++index == ids.size) index = 0
        return id
    }
}

/** Only for our generated 44-byte-header, mono PCM16 files. Convert once at load time on
 * devices with a different native mixer rate. Changing playback speed would also change pitch. */
internal object KeyClickPcm {
    const val RATE = 48_000
    private const val HEADER = 44

    fun outputRate(property: String?) = property?.toIntOrNull()?.takeIf { it in 32_000..96_000 } ?: RATE

    fun atRate(wav: ByteArray, rate: Int): ByteArray {
        if (rate == RATE) return wav
        val input = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        val count = (wav.size - HEADER) / 2
        val frames = (count * rate.toDouble() / RATE).roundToInt()
        val output = ByteBuffer.allocate(HEADER + frames * 2).order(ByteOrder.LITTLE_ENDIAN)
        output.put(wav, 0, HEADER)
        output.putInt(4, output.capacity() - 8)
        output.putInt(24, rate)
        output.putInt(28, rate * 2)
        output.putInt(40, frames * 2)
        for (i in 0 until frames) {
            val position = i * RATE.toDouble() / rate
            val j = position.toInt()
            val a = input.getShort(HEADER + 2 * j)
            val b = input.getShort(HEADER + 2 * minOf(j + 1, count - 1))
            output.putShort((a + (b - a) * (position - j)).roundToInt().toShort())
        }
        return output.array()
    }
}
