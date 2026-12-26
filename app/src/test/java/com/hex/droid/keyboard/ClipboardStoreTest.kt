package com.hex.droid.keyboard

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Clipboard history's store (ClipboardStore): read off the main thread, never keeping what was cleared, turned off or
 * told to forget; and the reading of images from other apps (ClipReads). */
class ClipboardStoreTest {
    private var file = SavedClips()
    private var erased = 0
    private var now = 1_000L
    private val secrets = mutableListOf<String>()
    /** The disk's work, run when [loaded] says so. */
    private val jobs = ArrayDeque<Runnable>()
    private fun store() = ClipboardStore(read = { file }, write = { file = it }, erase = { erased++; file = SavedClips() },
        saveSecret = { secrets += it }, disk = Executor { jobs += it }, lifetime = { null }, changed = {}, now = { now })
    private fun loaded() { while (jobs.isNotEmpty()) jobs.removeFirst().run() }
    private fun ClipboardStore.words() = items().map { it.text }
    private fun ClipboardStore.copy(text: String, at: Long) { if (saw(at)) keepText(text, at) }
    private fun image(name: String, at: Long) = CopiedClip("", at, image = ClipImage(name, "image/png", 1))

    // Reading the file.

    @Test fun nothingIsReadOnTheCallersThreadAndACopyMeanwhileWaitsItsTurn() {
        file = SavedClips(seen = 10, items = listOf(CopiedClip("old", 10), CopiedClip("pin", 5, pinned = true)))
        val store = store()
        assertEquals(emptyList<CopiedClip>(), store.items())
        assertFalse(store.ready)
        store.copy("new", 20)
        store.items()
        assertEquals(1, jobs.size)
        assertEquals(10L, file.seen) // nothing written over a file not read yet
        loaded()
        assertTrue(store.ready)
        assertEquals(listOf("pin", "new", "old"), store.words())
        assertEquals(store.items(), file.items)
    }

    @Test fun aCopyTheFileAlreadySawIsNotTakenAgain() {
        file = SavedClips(seen = 10)
        val store = store()
        store.copy("deleted before", 10)
        loaded()
        assertEquals(emptyList<String>(), store.words())
        store.copy("next", 11)
        store.copy("the same announced twice", 11)
        assertEquals(listOf("next"), store.words())
    }

    @Test fun clearBeforeTheFileIsReadStillClearsIt() {
        file = SavedClips(seen = 10, items = listOf(CopiedClip("old", 10), CopiedClip("pin", 5, pinned = true)))
        val store = store()
        store.clearUnpinned()
        loaded()
        assertEquals(listOf("pin"), store.words())
    }

    // Off, and on again.

    @Test fun aFileLeftFromBeforeTheHistoryWasTurnedOffIsErasedUnread() {
        file = SavedClips(seen = 10, items = listOf(CopiedClip("left behind", 10)), stale = true)
        val store = store()
        store.items(); loaded()
        assertEquals(emptyList<String>(), store.words())
        assertEquals(1, erased)
    }

    @Test fun turnedOnAgainItStartsEmptyWhateverIsStillThere() {
        file = SavedClips(seen = 10, items = listOf(CopiedClip("left behind", 10)))
        val store = store()
        store.items() // the reading has begun
        store.begin()
        loaded()
        assertEquals(emptyList<String>(), store.words())
        assertEquals(emptyList<CopiedClip>(), file.items)
        store.copy("from before", now)
        store.copy("after", now + 1)
        assertEquals(listOf("after"), store.words())
    }

    @Test fun turnedOffWhileTheFileIsReadNothingComesBack() {
        file = SavedClips(seen = 10, items = listOf(CopiedClip("old", 10)))
        val store = store()
        store.copy("waiting", 20)
        store.deleteAll()
        loaded()
        assertEquals(emptyList<String>(), store.words())
        assertEquals(1, erased)
    }

    // Images still being read.

    @Test fun screenshotsHaveTheirOwnClockAndRepeatedNotificationsSurviveDeletionAndRestart() {
        file = SavedClips(seen = 900)
        val store = store()
        store.items(); loaded()
        val shot = Screenshot(1, 500)
        val clip = image("shot.png", 500).copy(screenshot = true)
        assertTrue(store.wantsScreenshot(shot))
        store.keepImage(clip, store.ticket(), shot)
        assertEquals(listOf(clip), store.items())
        assertFalse(store.wantsScreenshot(shot))
        assertTrue(store.wantsScreenshot(Screenshot(2, 500)))
        store.delete(clip.key)
        store.keepImage(clip, store.ticket(), shot)
        assertTrue(store.items().isEmpty())
        val restarted = store()
        restarted.items(); loaded()
        assertFalse(restarted.wantsScreenshot(shot))
        assertTrue(restarted.items().isEmpty())
    }

    @Test fun clearAlsoBarsShotsNotYetReadByACatchUpQuery() {
        val store = store()
        store.clearUnpinned(); loaded()
        assertFalse(store.wantsScreenshot(Screenshot(1, now)))
        assertTrue(store.wantsScreenshot(Screenshot(2, now + 1)))
    }

    @Test fun sameImageCopiedAndObservedAppearsOnceWithItsPinAndScreenshotMarker() {
        val store = store()
        store.items(); loaded()
        val clip = image("copied.png", 200)
        store.keepImage(clip, store.ticket())
        store.pin(clip.key, true)
        store.keepImage(clip.copy(copiedAt = 100, screenshot = true), store.ticket(), Screenshot(7, 100))
        assertEquals(listOf(clip.copy(pinned = true, screenshot = true)), store.items())
    }

    @Test fun anImageReadAcrossClearOrOffIsDropped() {
        for (end in listOf(ClipboardStore::clearUnpinned, ClipboardStore::deleteAll, ClipboardStore::begin)) {
            val store = store(); store.items(); loaded()
            val before = store.ticket()
            end(store)
            assertFalse(store.wants(before, "image:a.png"))
            store.keepImage(image("a.png", 20), before)
            assertEquals(emptyList<CopiedClip>(), store.items())
            store.keepImage(image("b.png", 30), store.ticket())
            assertEquals(setOf("b.png"), store.files())
        }
    }

    @Test fun deletingAnImageDropsOnlyItsOwnEarlierReading() {
        val store = store(); store.items(); loaded()
        store.keepImage(image("a.png", 10), store.ticket())
        val again = store.ticket(); val other = store.ticket()
        store.delete("image:a.png")
        store.keepImage(image("a.png", 20), again)
        store.keepImage(image("b.png", 21), other)
        assertEquals(setOf("b.png"), store.files())
        store.keepImage(image("a.png", 30), store.ticket())
        assertEquals(setOf("a.png", "b.png"), store.files())
    }

    @Test fun theFilesAreUnknownUntilTheHistoryIsRead() {
        val store = store()
        assertNull(store.files())
        store.items(); loaded()
        assertEquals(emptySet<String>(), store.files())
    }

    // Secrets.

    @Test fun aForgottenTextGoesPinnedOrNotAndIsNeverKeptAgain() {
        val store = store(); store.items(); loaded()
        store.copy(" key-1\n", 10); store.copy("key-1", 11); store.pin("text:key-1", true); store.copy("key-1 and more", 12)
        store.forget("key-1 ")
        assertEquals(listOf("key-1 and more"), store.words())
        assertEquals(store.items(), file.items)
        store.copy("key-1", 13); store.copy("  key-1", 14)
        assertEquals(listOf("key-1 and more"), store.words())
        // Only a hash is remembered, once.
        store.forget("key-1")
        assertEquals(1, secrets.size)
        assertFalse(secrets.single().contains("key"))
    }

    @Test fun aSecretOutlivesTheProcessAndTurningTheHistoryOff() {
        val first = store(); first.items(); loaded(); first.forget("key-1")
        file = SavedClips(seen = 10, secrets = secrets.toSet())
        val store = store()
        store.copy("key-1", 20)
        loaded()
        assertEquals(emptyList<String>(), store.words())
        store.deleteAll(); store.begin()
        store.copy("key-1", now + 1)
        assertEquals(emptyList<String>(), store.words())
    }

    @Test fun aTextForgottenBeforeTheFileIsReadLeavesItAndBlankForgetsNothing() {
        file = SavedClips(seen = 10, items = listOf(CopiedClip("key-1", 10), CopiedClip("other", 9)))
        val store = store()
        store.forget("  "); store.forget("key-1")
        loaded()
        assertEquals(listOf("other"), store.words())
        assertEquals(1, secrets.size)
    }

    // Reading images from other apps.

    private fun reads(deadline: Long, use: (ClipReads) -> Unit) {
        val timer = Executors.newSingleThreadScheduledExecutor { Thread(it).apply { isDaemon = true } }
        try { use(ClipReads(deadline, timer)) } finally { timer.shutdownNow() }
    }
    private fun CountDownLatch.done() = assertTrue(await(5, TimeUnit.SECONDS))

    @Test fun appsThatNeverAnswerDontStopTheNextImage() = reads(deadline = 50) { reads ->
        val never = CountDownLatch(1); val stopped = CountDownLatch(2); val next = CountDownLatch(1)
        repeat(ClipReads.RUNNING) { reads.submit { read -> read.stopWith { stopped.countDown() }; never.await() } }
        reads.submit { next.countDown() }
        stopped.done(); next.done()
        never.countDown()
    }

    @Test fun onlyTheNewestImageWaitsForAPlace() = reads(deadline = 60_000) { reads ->
        val free = CountDownLatch(1); val busy = CountDownLatch(ClipReads.RUNNING); val last = CountDownLatch(1)
        val stale = AtomicInteger()
        repeat(ClipReads.RUNNING) { reads.submit { busy.countDown(); free.await() } }
        busy.done()
        repeat(20) { reads.submit { stale.incrementAndGet() } }
        reads.submit { last.countDown() }
        free.countDown(); last.done()
        assertEquals(0, stale.get())
    }

    @Test fun threadsLeftWaitingAreFewAndReadingGoesOnOnceOneReturns() = reads(deadline = 5) { reads ->
        val never = CountDownLatch(1); val started = CountDownLatch(ClipReads.THREADS); val more = CountDownLatch(1)
        repeat(ClipReads.THREADS) { i ->
            val here = CountDownLatch(1)
            reads.submit { started.countDown(); here.countDown(); never.await() }
            here.done()
        }
        started.done()
        reads.submit { more.countDown() }
        assertFalse(more.await(100, TimeUnit.MILLISECONDS))
        never.countDown(); more.done()
    }

    @Test fun aReadThatFailsGivesItsPlaceBackAndAStopSetLateRunsAtOnce() = reads(deadline = 20) { reads ->
        repeat(10) { val ran = CountDownLatch(1); reads.submit { ran.countDown(); error("refused") }; ran.done() }
        val late = CountDownLatch(1); val stopped = CountDownLatch(1)
        reads.submit { read -> read.stopWith { late.countDown() }; late.await(); if (read.late) read.stopWith { stopped.countDown() } }
        stopped.done()
    }
}
