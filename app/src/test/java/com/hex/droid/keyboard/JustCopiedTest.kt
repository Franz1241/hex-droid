package com.hex.droid.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Labs › Keyboard › Offer what I just copied (JustCopied.kt, #3188): which kept copy the strip offers, once, and that
 * with the lab off or the strip taken nothing is read. */
class JustCopiedTest {
    private val now = 10 * JustCopied.FRESH_MS
    private val second = 1000L
    private fun copied(text: String, ago: Long, pinned: Boolean = false) = CopiedClip(text, now - ago, pinned)

    @Test fun theNewestCopyFromTheLastTwoMinutesIsOffered() {
        val items = listOf(copied("older", 60 * second), copied("newest", 30 * second))
        assertEquals("newest", JustCopied.fresh(items, now, offered = 0)?.text)
    }

    @Test fun aCopyTwoMinutesOldIsNotOffered() {
        assertNull(JustCopied.fresh(listOf(copied("old", JustCopied.FRESH_MS)), now, offered = 0))
        assertEquals("new", JustCopied.fresh(listOf(copied("new", JustCopied.FRESH_MS - 1)), now, offered = 0)?.text)
    }

    @Test fun onlyTheNewestCopyCountsEvenWhenAnOlderOneIsPinned() {
        // The kept list puts pinned texts first; the newest copy is what was just copied.
        val items = listOf(copied("pinned", 10 * second, pinned = true), copied("just now", 5 * second))
        assertEquals("just now", JustCopied.fresh(items, now, offered = 0)?.text)
        // An older copy never stands in for one already offered.
        assertNull(JustCopied.fresh(items, now, offered = now - 5 * second))
    }

    @Test fun imagesAndScreenshotsUseTheSameWindowAndOfferOnce() {
        val image = CopiedClip("", now - 5 * second, image = ClipImage("a.png", "image/png", 1))
        for (clip in listOf(image, image.copy(screenshot = true))) {
            assertEquals(clip, JustCopied.fresh(listOf(clip, copied("before", 30 * second)), now, 0))
            assertNull(JustCopied.preview(clip, false))
            assertNull(JustCopied.fresh(listOf(clip), now, clip.copiedAt))
            assertNull(JustCopied.fresh(listOf(clip), clip.copiedAt + JustCopied.FRESH_MS, 0))
            assertNull(JustCopied.offer(true, true, true, false, { true }) { clip })
            assertEquals(clip, JustCopied.offer(true, true, true, false, { false }) { clip })
        }
    }

    @Test fun aCopyTappedOrDismissedIsNeverOfferedAgainButTheNextCopyIs() {
        val first = copied("link", 30 * second)
        assertNull(JustCopied.fresh(listOf(first), now, offered = first.copiedAt))
        val next = copied("code", 10 * second)
        assertEquals("code", JustCopied.fresh(listOf(next, first), now, offered = first.copiedAt)?.text)
    }

    @Test fun nothingIsOfferedWhenNothingIsKept() {
        // Hex's own copies (dictations) never join the kept texts, so with only those copied there is nothing.
        assertNull(JustCopied.fresh(emptyList(), now, offered = 0))
    }

    @Test fun aCopyDatedAfterNowByAClockSetBackIsNotOffered() {
        assertNull(JustCopied.fresh(listOf(CopiedClip("later", now + second)), now, offered = 0))
    }

    @Test fun theChipShowsTheFirstLine() {
        assertEquals("https://example.com/a", JustCopied.preview(copied("\n  https://example.com/a  \nsecond line", 0), false))
    }

    private val item = CopiedClip("text", now)
    private fun offer(enabled: Boolean = true, history: Boolean = true, tools: Boolean = true, busy: Boolean = false,
                      secure: Boolean = false) =
        JustCopied.offer(enabled, history, tools, busy, secure = { secure }, fresh = { item })

    @Test fun theChipTakesTheToolsPlaceOnlyWhileTheToolsWouldShow() {
        assertEquals(item, offer())
        assertNull(offer(busy = true))
        assertNull(offer(tools = false))
    }

    @Test fun passwordFieldsOfferTextWithoutAnyPreview() {
        assertEquals(item, offer(secure = true))
        assertNull(JustCopied.preview(item, true))
        assertEquals(item.text, JustCopied.preview(item, false))
    }

    @Test fun offTheChipNeverShows() {
        assertNull(offer(enabled = false))
        assertNull(offer(history = false))
    }

    @Test fun nothingIsReadWithTheLabOffOrWhileTheStripIsBusy() {
        var asked = 0
        JustCopied.offer(false, true, true, false, secure = { asked++; false }, fresh = { asked++; item })
        JustCopied.offer(true, false, true, false, secure = { asked++; false }, fresh = { asked++; item })
        JustCopied.offer(true, true, true, true, secure = { asked++; false }, fresh = { asked++; item })
        assertEquals(0, asked)
        assertNull(offer(history = false, secure = true))
    }
}
