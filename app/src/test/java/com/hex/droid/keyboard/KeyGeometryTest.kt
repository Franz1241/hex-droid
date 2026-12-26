package com.hex.droid.keyboard

import kotlin.math.roundToInt
import com.hex.droid.speech.Spoken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyGeometryTest {
    private fun spans(widths: List<Float>, offset: Float = 0f): List<KeySpan> {
        var start = offset
        return widths.map { width -> KeySpan(start, width).also { start += width } }
    }

    private fun tile(width: Int, bounds: List<KeyBounds>) {
        var next = 0
        for (key in bounds) {
            assertEquals(next, key.left)
            assertTrue(key.left < key.capLeft && key.capLeft < key.capRight && key.capRight < key.right)
            next = key.right
        }
        assertEquals(width, next)
    }

    @Test fun measuredGalaxyFacesAndTouchTargets() {
        val grid = KeyColumns(1080, 10f)
        val keys = grid.bounds(spans(List(10) { 1f }), false)
        assertEquals(105f, grid.pitch)
        assertEquals(23, keys.first().capLeft)
        assertEquals(1057, keys.last().capRight)
        assertTrue(keys.all { it.capRight - it.capLeft == 89 })
        assertTrue(keys.zipWithNext().all { (a, b) -> b.capLeft - a.capRight == 16 })
        val third = grid.bounds(spans(listOf(1.5f) + List(7) { 1f } + 1.5f), true)
        assertEquals(125, third.first().capRight - third.first().capLeft)
        assertEquals(125, third.last().capRight - third.last().capLeft)
        assertEquals(32f, (third[1].capLeft - third[0].capRight).toFloat(), 1f)
        val bottom = grid.bounds(spans(listOf(1.5f, 1f, 5f, 1f, 1.5f)), false)
        assertEquals(286, bottom[2].capLeft)
        assertEquals(794, bottom[2].capRight)
        val rows = KeyRows.of(384f, false)
        val band = KeyBand((rows.pitch * KeyRows.DENSITY).roundToInt(), (rows.key * KeyRows.DENSITY).roundToInt())
        assertEquals(KeyBand(150, 116), band)
        assertEquals(34, band.top + band.under)
        assertEquals(894, (KeyRows.strip(384f, false) * KeyRows.DENSITY).roundToInt() +
            KeyRows.REACH.toInt() + 5 * band.pitch + KeyRows.FOOTER.toInt())
    }

    @Test fun fieldPadsKeepTheirPitchAndLabelSizes() {
        for ((width, pitch, base) in listOf(Triple(320, 48f, 37.7f), Triple(384, 50.3f, 40.3f), Triple(411, 58.9f, 47f))) {
            val pad = KeyRows.fieldPad(width, false)
            assertEquals(pitch, pad.pitch)
            assertEquals(2f, pad.reach)
            assertEquals(6.25f, pad.footer)
            val sizes = KeyLabels.sizes(64f, pitch - 5.7f, 1f, pad.labelBase, 26f, null, null, fieldPad = true)
            assertEquals(26f * base / 47f, sizes.label, .001f)
        }
        assertEquals(KeyRows.FieldPad(43f, 43.2f, 0f, 2f), KeyRows.fieldPad(384, true))
    }

    @Test fun allRowsTileFromEdgeToEdgeAtSeveralWidths() {
        for (width in listOf(320, 360, 384, 411, 720, 1080, 1440, 2280)) {
            val margin = (width * 23f / 1080).roundToInt()
            for (language in Spoken.entries) for (symbols in listOf(false, true)) for (more in listOf(false, true)) {
                val page = KeyboardPage(language, symbols, more, true, false, EnterKey(null, 0), numberRow = true)
                val columns = KeyboardMetrics.columns(page.lines).toFloat()
                val grid = KeyColumns(width, columns)
                for ((r, line) in page.lines.withIndex()) {
                    val offset = (columns - line.length) / 2
                    val letters = List(line.length) { 1f }
                    val row = if (r == 2) spans(listOf(offset) + letters + offset) else spans(letters, offset)
                    val bounds = grid.bounds(row, r == 2)
                    tile(width, bounds)
                    if (offset == 0f || r == 2) {
                        assertEquals(margin, bounds.first().capLeft)
                        assertEquals(margin, width - bounds.last().capRight)
                    }
                }
                for (kind in FieldKind.entries) {
                    val bottom = page.copy(kind = kind).bottom
                    val keys = spans(bottom.map { it.second })
                    assertEquals(10f, keys.last().start + keys.last().width)
                    tile(width, KeyColumns(width, 10f).bounds(keys, false))
                }
                val digits = grid.bounds(spans(List(10) { columns / 10 }), false)
                tile(width, digits)
                assertEquals(margin, digits.first().capLeft)
                assertEquals(margin, width - digits.last().capRight)
            }
        }
    }
}
