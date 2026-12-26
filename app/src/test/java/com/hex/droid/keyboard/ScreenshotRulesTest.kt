package com.hex.droid.keyboard

import android.Manifest.permission
import org.junit.Assert.*
import org.junit.Test

class ScreenshotRulesTest {
    @Test fun bothStandardFoldersAndMissingPathsWithAScreenshotBucketMatch() {
        for (path in listOf("DCIM/Screenshots/", "Pictures/Screenshots", "pictures/screenshots/"))
            assertTrue(ScreenshotRules.folder(path, null))
        assertTrue(ScreenshotRules.folder(null, "Screenshots"))
        for (path in listOf("DCIM/Camera/", "Pictures/Screenshots/archive", "Downloads/Screenshots/", "Pictures/MyScreenshots/"))
            assertFalse(ScreenshotRules.folder(path, "Screenshots"))
        assertFalse(ScreenshotRules.folder(null, null))
    }

    private fun shot(at: Long, pending: Boolean = false, since: Long = 1L) =
        ScreenshotRules.candidate(9, at / 1000L, at, "DCIM/Screenshots/", null, pending, since, 300_000L)

    @Test fun onlyPublishedRecentShotsFromThisOptInQualify() {
        assertNull(shot(299_999, pending = true))
        assertEquals(Screenshot(9, 299_999), shot(299_999))
        assertNull(shot(299_998, since = 299_999))
        assertNull(shot(299_999, since = 0))
        assertNull(shot(180_000))
        assertNotNull(shot(180_001))
        assertNull(shot(301_000))
    }

    @Test fun partialAccessNeverEnablesObservingNewImages() {
        val selected = permission.READ_MEDIA_VISUAL_USER_SELECTED
        val photos = permission.READ_MEDIA_IMAGES
        val storage = permission.READ_EXTERNAL_STORAGE
        assertArrayEquals(arrayOf(storage), ScreenshotAccess.permissions(32))
        assertArrayEquals(arrayOf(photos), ScreenshotAccess.permissions(33))
        assertArrayEquals(arrayOf(photos, selected), ScreenshotAccess.permissions(34))
        for (sdk in 31..36) {
            assertFalse(ScreenshotAccess.full(sdk) { it == selected })
            assertFalse(ScreenshotAccess.full(sdk) { false })
            assertEquals(sdk < 33, ScreenshotAccess.full(sdk) { it == storage })
            assertEquals(sdk >= 33, ScreenshotAccess.full(sdk) { it == photos })
            assertEquals(sdk >= 33, ScreenshotAccess.full(sdk) { it == photos || it == selected })
        }
    }
}
