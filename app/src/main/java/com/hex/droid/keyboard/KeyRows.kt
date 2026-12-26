package com.hex.droid.keyboard

import android.content.res.Configuration
import android.content.res.Resources
import kotlin.math.roundToInt

/** One row's height in dp: [pitch] from its top to the next row's top, and its keycaps' [key] height. */
internal data class RowSize(val pitch: Float, val key: Float) {
    val gap get() = pitch - key
}

/** The view and the host replays use the same rounded faces and contiguous touch cells. */
internal data class KeySpan(val start: Float, val width: Float)
internal data class KeyBounds(val left: Int, val capLeft: Int, val capRight: Int, val right: Int)

internal class KeyColumns @JvmOverloads constructor(private val width: Int, private val cells: Float,
    private val side: Float = width * KeyRows.SIDE / KeyRows.WIDTH,
    private val gap: Float = width * KeyRows.GAP / KeyRows.WIDTH) {
    val pitch = (width - 2 * side) / cells

    fun bounds(keys: List<KeySpan>, modifiers: Boolean): List<KeyBounds> {
        // Only the inner edges of wide Shift/Delete faces recede. Letter centres never move.
        val extra = if (modifiers && keys.firstOrNull()?.width == 1.5f) 16.5f * width / KeyRows.WIDTH else 0f
        fun start(i: Int) = (side + keys[i].start * pitch + gap / 2 + if (i == keys.lastIndex) extra else 0f).roundToInt()
        // Round half-pixel edges inwards on centred spans (notably the five-cell space bar).
        fun end(i: Int): Int {
            val span = keys[i]
            if (span.width > 1 && 2 * span.start + span.width == cells) return width - start(i)
            return (side + (span.start + span.width) * pitch - gap / 2 - if (i == 0) extra else 0f).roundToInt()
        }
        var left = 0
        return keys.indices.map { i ->
            val right = if (i == keys.lastIndex) width else (end(i) + start(i + 1)) / 2
            KeyBounds(left, start(i), end(i), right).also { left = right }
        }
    }
}

/** One horizontal band of the plane in pixels, excluding any extra reach into the strip or footer. */
internal data class KeyBand(val pitch: Int, val key: Int) {
    val top = (pitch - key) / 2
    val under = pitch - key - top

    /** Keep the total unchanged when the page needs more or fewer rows than the letters. */
    fun divide(steps: Int, count: Int): List<KeyBand> {
        val total = pitch * steps
        val gap = minOf(pitch - key, ((pitch - key) * steps.toFloat() / count).roundToInt())
        return List(count) { i ->
            val p = total / count + if (i < total % count) 1 else 0
            KeyBand(p, p - gap)
        }
    }
}

/** Samsung Keyboard on the S24 Ultra. All portrait distances are shares of the same 1080 px
 * reference width. The number row deliberately uses a full letter step too. */
internal object KeyRows {
    const val WIDTH = 1080f
    const val DENSITY = WIDTH / 384f
    const val PITCH = 150f
    const val FACE = 116f
    const val SIDE = 15f
    const val GAP = 16f
    const val RADIUS = 17f
    const val REACH = 5f
    const val FOOTER = 16f

    /** Enough space for the one-row recording controls even on a narrow cover screen. */
    fun strip(widthDp: Float, landscape: Boolean) = if (landscape) KeyboardMetrics.STRIP_LANDSCAPE
        else (widthDp * 123f / WIDTH).coerceIn(KeyboardMetrics.STRIP_LANDSCAPE, 54f)

    fun stripPixels(resources: Resources): Int = resources.displayMetrics.run {
        (strip(widthPixels / density, resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) * density).roundToInt()
    }

    fun of(widthDp: Float, landscape: Boolean): RowSize = if (landscape) RowSize(43f, 39f)
        else RowSize(widthDp * PITCH / WIDTH, widthDp * FACE / WIDTH)

    /** Keep room for the strip, system bars and editor even with five rows on a short window. */
    fun fit(rows: RowSize, heightDp: Float): RowSize {
        // Emoji search needs one results row above its field even when the panel cannot grow.
        val reserved = KeyboardMetrics.STRIP_LANDSCAPE + KeyboardMetrics.BOTTOM_LANDSCAPE +
            KeyboardMetrics.EMOJI_CELL + 48f + 4f // system navigation and rounding
        val pitch = minOf(rows.pitch, heightDp * .13f, ((heightDp - reserved) / 5).coerceAtLeast(24f))
        return if (pitch == rows.pitch) rows else RowSize(pitch, rows.key * pitch / rows.pitch)
    }

    /** Preserve the original row pitch and label scale of number, phone and date pads. */
    data class FieldPad(val pitch: Float, val labelBase: Float, val reach: Float = 2f, val footer: Float = 6.25f)

    fun fieldPad(smallestWidthDp: Int, landscape: Boolean) = when {
        landscape -> FieldPad(43f, 43.2f, 0f, KeyboardMetrics.BOTTOM_LANDSCAPE)
        smallestWidthDp >= 400 -> FieldPad(58.9f, 47f)
        smallestWidthDp >= 360 -> FieldPad(50.3f, 40.3f)
        else -> FieldPad(48f, 37.7f)
    }

    fun of(resources: Resources): RowSize {
        val metrics = resources.displayMetrics
        return of(metrics.widthPixels / metrics.density, resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
    }

    fun unit(resources: Resources): Float = resources.displayMetrics.run {
        minOf(widthPixels, heightPixels) / WIDTH
    }

    fun labelBase(resources: Resources): Float =
        of(resources).key
}
