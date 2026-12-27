package com.hex.droid.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import com.hex.droid.R
import kotlin.math.abs
import kotlin.math.sqrt

/** How far the waveform moves for a microphone level. The room's own hum stays flat: the quietest level heard lately
 * is the floor (it follows a quieter moment at once and a louder room slowly, and never rises into speech), and only
 * what stands clear of it moves the dots. */
internal class ScopeLevel {
    private var floor = QUIET
    fun reset() { floor = QUIET }
    /** 0 (flat) to 1 for [rms], the block's level as a share of full scale. */
    fun of(rms: Float): Float {
        val heard = sqrt(rms.coerceAtLeast(0f))
        floor = if (heard < floor) maxOf(heard, QUIET) else minOf(floor + (heard - floor) * RISE, LOUDEST_FLOOR)
        return ((heard - floor - MARGIN) * GAIN).coerceIn(0f, 1f)
    }
    companion object {
        /** A silent room on a phone microphone, as sqrt(rms): MicCapture counts a block as voiced above rms .004. */
        const val QUIET = .045f
        /** A steady noise is taken for the floor only up to here (rms .012), so held speech never flattens. */
        const val LOUDEST_FLOOR = .11f
        const val RISE = .004f
        const val MARGIN = .025f
        const val GAIN = 4.4f
    }
}

/** The recording bar's dot waveform: the latest levels, scrolling right to left. */
internal class DotScopeView(context: Context) : View(context) {
    private val levels = FloatArray(66)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ink = context.getColor(R.color.ink)
    private var tick = 0
    private val level = ScopeLevel()
    fun clear() { tick = 0; levels.fill(0f); level.reset(); invalidate() }
    fun push(rms: Float) {
        levels.copyInto(levels, 0, 1, levels.size)
        levels[levels.lastIndex] = level.of(rms)
        tick++; invalidate()
    }
    override fun onDraw(canvas: Canvas) {
        val step = resources.displayMetrics.density * 5f
        val columns = (width / step).toInt().coerceAtLeast(1)
        val radius = resources.displayMetrics.density * .95f
        paint.color = ink
        for (x in 0 until columns) {
            val level = levels[(x * levels.size / columns).coerceAtMost(levels.lastIndex)]
            val wave = level * kotlin.math.sin((x + tick) * .55f) * 2.65f
            for (y in -3..3) {
                val edge = (1f - abs(y - wave)).coerceIn(0f, 1f)
                paint.alpha = (26 + 220 * edge).toInt()
                canvas.drawCircle((x + .5f) * width / columns, height / 2f + y * step * .72f, radius, paint)
            }
        }
    }
}
