package com.hex.droid.keyboard

import android.content.Context
import android.view.View
import android.view.ViewGroup

/** One row of keys on a grid of cells. Each key's keycap spans its cells less half the gap on each
 * side; its touch target runs to the middle of the gaps around it, and the first and last keys'
 * reach the row's ends, so every point of the row types a key. A key's padding is its keycap's
 * place inside its target. Keys are read left to right by where they start, and a gone key takes no
 * room, so [place] can move a key in place without taking it out of the row (a finger already on
 * another key keeps its press). */
internal class KeyRowLayout(context: Context, private val cells: Float,
                            private val insetTop: Int, private val insetBottom: Int,
                            private val modifiers: Boolean = false, private val pad: Boolean = false) : ViewGroup(context) {
    private class Span(val start: Float, val units: Float) : LayoutParams(MATCH_PARENT, MATCH_PARENT)

    fun add(view: View, start: Float, width: Float) = addView(view, Span(start, width))

    /** Moves [view], already in the row, to [start] and [width] cells. */
    fun place(view: View, start: Float, width: Float) {
        val span = view.layoutParams as Span
        if (span.start != start || span.units != width) view.layoutParams = Span(start, width)
    }

    private fun span(v: View) = v.layoutParams as Span
    private fun shown(): List<View> {
        val out = ArrayList<View>(childCount)
        for (i in 0 until childCount) getChildAt(i).takeIf { it.visibility != GONE }?.let(out::add)
        out.sortBy { span(it).start }
        return out
    }
    private fun bounds(width: Int, keys: List<View>): List<KeyBounds> {
        val density = resources.displayMetrics.density
        val grid = if (pad) KeyColumns(width, cells, KeyboardMetrics.SIDE * density, KeyboardMetrics.GAP * density)
            else KeyColumns(width, cells)
        return grid.bounds(keys.map { span(it).let { s -> KeySpan(s.start, s.units) } }, modifiers)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(width, height)
        val keys = shown()
        val bounds = bounds(width, keys)
        for ((i, child) in keys.withIndex()) {
            val (left, capLeft, capRight, right) = bounds[i]
            child.setPadding(capLeft - left, insetTop, right - capRight, insetBottom)
            child.measure(MeasureSpec.makeMeasureSpec(right - left, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val keys = shown()
        val bounds = bounds(r - l, keys)
        for ((i, child) in keys.withIndex()) child.layout(bounds[i].left, 0, bounds[i].right, b - t)
    }
}
