package com.hex.droid.keyboard

import android.content.ClipDescription
import java.io.File
import java.nio.file.Files
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings › Keyboard › Clipboard history (ClipboardHistory.kt): what is never kept, how long the rest stays, pins, the
 * limits, Clear, and that off means no listener, no read and nothing kept. */
class ClipboardHistoryTest {
    private val hour = ClipLifetime.Hour.millis!!
    private fun keeps(text: String? = "a copy", isText: Boolean = true, sensitive: Boolean = false, own: Boolean = false,
                      secureField: Boolean = false, noLearning: Boolean = false) =
        ClipboardRules.keeps(text, isText, sensitive, own, secureField, noLearning)
    /** A description's extras as the store reads them: one boolean per key. */
    private fun extras(vararg set: String): (String) -> Boolean = { it in set }

    @Test fun aPlainCopyIsKept() = assertTrue(keeps())

    // What is never kept, one case each.

    @Test fun aClipMarkedSensitiveWithAndroid13sConstantIsNotKept() {
        // ClipDescription.EXTRA_IS_SENSITIVE (Android 13 and later) is the key the store reads.
        assertEquals(ClipDescription.EXTRA_IS_SENSITIVE, ClipboardRules.SENSITIVE)
        assertTrue(ClipboardRules.sensitive(extras(ClipDescription.EXTRA_IS_SENSITIVE)))
        assertFalse(keeps(sensitive = true))
    }

    @Test fun aClipMarkedSensitiveWithTheLiteralKeyOlderPasswordManagersSetIsNotKept() {
        // Below Android 13 password managers put the key as a string (KeePassDX; Bitwarden does both).
        assertTrue(ClipboardRules.sensitive(extras("android.content.extra.IS_SENSITIVE")))
        assertFalse(ClipboardRules.sensitive(extras()))
        assertFalse(ClipboardRules.sensitive(extras(ClipboardRules.OWN)))
    }

    @Test fun aCopyMadeWhileAPasswordFieldIsOpenIsNotKept() = assertFalse(keeps(secureField = true))

    @Test fun aCopyMadeInAFieldThatAsksNotToBeLearnedFromIsNotKept() = assertFalse(keeps(noLearning = true))

    @Test fun passwordsAndPinsCanReceiveTextButNeverSupplyItOrReceiveImages() {
        val text = CopiedClip("123456", 100)
        val image = CopiedClip("", 100, image = ClipImage("x.png", "image/png", 1))
        assertTrue(ClipboardRules.canPaste(text, secureField = true))
        assertFalse(ClipboardRules.canPaste(image, secureField = true))
        assertTrue(ClipboardRules.canPaste(image, secureField = false))
        assertFalse(keeps(secureField = true))
        assertFalse(keeps(sensitive = true))
    }

    @Test fun aClipThatIsNotTextIsNotKept() = assertFalse(keeps(isText = false))

    @Test fun aClipWithNoTextIsNotKept() = assertFalse(keeps(text = null))

    @Test fun blankTextIsNotKept() {
        assertFalse(keeps(text = ""))
        assertFalse(keeps(text = " \n\t"))
    }

    @Test fun textOverTheLengthLimitIsNotKept() {
        assertFalse(keeps(text = "x".repeat(ClipboardRules.MAX_LENGTH + 1)))
        assertTrue(keeps(text = "x".repeat(ClipboardRules.MAX_LENGTH)))
    }

    @Test fun hexsOwnCopiesAreNotKept() {
        assertTrue(ClipboardRules.own(extras(ClipboardRules.OWN)))
        assertFalse(ClipboardRules.own(extras(ClipboardRules.SENSITIVE)))
        assertFalse(keeps(own = true))
    }

    // Off.

    @Test fun offTheClipboardIsNeverListenedToOrRead() {
        var listens = 0; var reads = 0; var forgets = 0
        val keeper = ClipboardKeeper(enabled = { false }, listen = { listens++ }, read = { reads++ }, forget = { forgets++ })
        keeper.sync(); keeper.copied(); keeper.copied(); keeper.stop()
        // Only the deletion, tried again in case Android stopped Hex before the last one was done.
        assertEquals(listOf(0, 0, 1), listOf(listens, reads, forgets))
        assertFalse(keeper.listening)
    }

    @Test fun startingOffDeletesOnceMoreAndStartingOnDeletesNothing() {
        val calls = mutableListOf<String>()
        fun keeper(on: Boolean) = ClipboardKeeper({ on }, { calls += if (it) "add" else "remove" }, { calls += "read" }, { calls += "forget" })
        keeper(false).apply { sync(); sync() }
        assertEquals(listOf("forget"), calls)
        calls.clear()
        keeper(true).apply { sync(); sync() }
        assertEquals(listOf("add"), calls)
    }

    @Test fun turningItOffRemovesTheListenerAndDeletesEverything() {
        var on = true
        val calls = mutableListOf<String>()
        val keeper = ClipboardKeeper(enabled = { on }, listen = { calls += if (it) "add" else "remove" },
            read = { calls += "read" }, forget = { calls += "forget" })
        keeper.sync(); keeper.sync(); keeper.copied()
        on = false
        keeper.copied() // a copy announced as it turns off is not read
        keeper.sync(); keeper.copied()
        assertEquals(listOf("add", "read", "remove", "forget"), calls)
        assertFalse(keeper.listening)
    }

    @Test fun theKeyboardGoingAwayRemovesTheListenerButKeepsTheTexts() {
        val calls = mutableListOf<String>()
        val keeper = ClipboardKeeper(enabled = { true }, listen = { calls += if (it) "add" else "remove" },
            read = { calls += "read" }, forget = { calls += "forget" })
        keeper.sync(); keeper.stop(); keeper.copied()
        assertEquals(listOf("add", "remove"), calls)
    }

    // How long copies stay, pins, limits and Clear.

    private fun image(hash: String, at: Long, pinned: Boolean = false) =
        CopiedClip("", at, pinned, ClipImage("$hash.png", "image/png", 10))
    private fun words(items: List<CopiedClip>) = items.map { it.text }

    @Test fun byDefaultNothingExpiresHoweverOldOrMisdated() {
        val items = listOf(CopiedClip("later", 400 * 24 * hour), CopiedClip("old", 0))
        assertEquals(items, ClipboardRules.current(items, 365 * 24 * hour, ClipLifetime.Never.millis))
        assertNull(ClipboardRules.nextExpiry(items, 0, ClipLifetime.Never.millis))
    }

    @Test fun withALifetimeAnUnpinnedCopyGoesThatLongAfterItWasCopied() {
        for (lifetime in listOf(ClipLifetime.Hour, ClipLifetime.Day).map { it.millis!! }) {
            val items = listOf(CopiedClip("old", 0), CopiedClip("new", lifetime / 2))
            assertEquals(listOf("new", "old"), words(ClipboardRules.current(items, lifetime - 1, lifetime)))
            assertEquals(listOf("new"), words(ClipboardRules.current(items, lifetime, lifetime)))
        }
        assertEquals(24 * hour, ClipLifetime.Day.millis)
    }

    @Test fun theTimerIsSetForTheOldestUnpinnedTextAndMovesOnOnceItIsDue() {
        val items = listOf(CopiedClip("pin", 0, pinned = true), CopiedClip("new", hour / 2), CopiedClip("old", hour / 4))
        assertEquals(hour / 4 + hour, ClipboardRules.nextExpiry(items, hour / 2, hour))
        // At that moment "old" is due; the pin stays and the timer moves to "new".
        assertEquals(listOf("pin", "new"), words(ClipboardRules.current(items, hour / 4 + hour, hour)))
        assertEquals(hour / 2 + hour, ClipboardRules.nextExpiry(items, hour / 4 + hour, hour))
    }

    @Test fun noTimerWhileNothingUnpinnedIsKept() {
        assertNull(ClipboardRules.nextExpiry(emptyList(), 0, hour))
        assertNull(ClipboardRules.nextExpiry(listOf(CopiedClip("pin", 0, pinned = true)), 2 * hour, hour))
        assertNull(ClipboardRules.nextExpiry(listOf(CopiedClip("old", 0)), hour, hour))
    }

    @Test fun aPinnedCopyOutlivesTheLifetime() {
        val items = listOf(CopiedClip("kept", 0, pinned = true), CopiedClip("old", 0))
        assertEquals(listOf("kept"), words(ClipboardRules.current(items, 30 * 24 * hour, hour)))
    }

    @Test fun withALifetimeATextDatedInTheFutureByAClockSetBackGoes() {
        assertEquals(emptyList<CopiedClip>(), ClipboardRules.current(listOf(CopiedClip("later", 5_000)), 1_000, hour))
    }

    @Test fun pinningAndUnpinningMoveACopyBetweenTheTwoGroups() {
        val items = listOf(CopiedClip("b", 20), CopiedClip("a", 10))
        val pinned = ClipboardRules.pin(items, "text:a", true)
        assertEquals(listOf(CopiedClip("a", 10, pinned = true), CopiedClip("b", 20)), pinned)
        assertEquals(listOf(CopiedClip("b", 20), CopiedClip("a", 10)), ClipboardRules.pin(pinned, "text:a", false))
    }

    @Test fun aRepeatedCopyMovesToTheTopAndKeepsItsPin() {
        val start = listOf(CopiedClip("b", 20), CopiedClip("a", 10, pinned = true))
        assertEquals(listOf(CopiedClip("a", 30, pinned = true), CopiedClip("b", 20)), ClipboardRules.add(start, CopiedClip("a", 30)))
        assertEquals(listOf("c", "b"), words(ClipboardRules.add(listOf(CopiedClip("b", 20)), CopiedClip("c", 30))))
        // The same image, by its content, whatever address it came from.
        assertEquals(listOf(image("x", 40, pinned = true)), ClipboardRules.add(listOf(image("x", 5, pinned = true)), image("x", 40)))
    }

    @Test fun anOlderReadingOfTheSameImageNeverTakesTheNewerCopysPlace() {
        val kept = listOf(image("x", 40, pinned = true))
        assertEquals(kept, ClipboardRules.add(kept, image("x", 5)))
    }

    @Test fun fortyAreKeptInAllThePinnedAmongThem() {
        val recent = (1..45).map { CopiedClip("r$it", it.toLong()) }
        assertEquals((45 downTo 6).map { "r$it" }, words(ClipboardRules.current(recent, 50, null)))
        val pinned = (1..20).map { CopiedClip("p$it", it.toLong(), pinned = true) }
        assertEquals((20 downTo 1).map { "p$it" } + (45 downTo 26).map { "r$it" }, words(ClipboardRules.current(recent + pinned, 50, null)))
    }

    @Test fun theFortyFirstCopyPushesOutTheOldestUnpinnedNeverAPin() {
        val pin = CopiedClip("pin", 0, pinned = true)
        val items = (1..39).fold(listOf(pin)) { list, i -> ClipboardRules.add(list, CopiedClip("t$i", i.toLong())) }
        assertEquals(40, items.size)
        val after = ClipboardRules.add(items, CopiedClip("t40", 40))
        assertEquals(40, after.size)
        assertEquals(listOf("pin", "t40", "t39"), words(after).take(3))
        assertFalse(after.any { it.text == "t1" })
        assertTrue(after.any { it.text == "t2" })
    }

    @Test fun aTwentyFirstPinIsRefusedAndNoOtherPinIsLost() {
        val pinned = (1..20).map { CopiedClip("p$it", it.toLong(), pinned = true) }
        val items = pinned.reversed() + CopiedClip("one more", 30)
        assertTrue(ClipboardRules.canPin(items.drop(1)))
        assertFalse(ClipboardRules.canPin(items))
        assertEquals(items, ClipboardRules.pin(items, "text:one more", true))
        assertEquals(19, ClipboardRules.pin(items, "text:p1", false).count { it.pinned })
    }

    @Test fun deleteRemovesOneCopyPinnedOrNot() {
        val items = listOf(CopiedClip("a", 2, pinned = true), CopiedClip("b", 1), image("x", 0))
        assertEquals(listOf("text:b", "image:x.png"), ClipboardRules.delete(items, "text:a").map { it.key })
        assertEquals(listOf("text:a", "text:b"), ClipboardRules.delete(items, "image:x.png").map { it.key })
    }

    @Test fun clearLeavesThePinnedCopies() {
        val items = listOf(CopiedClip("p", 1, pinned = true), image("kept", 1, pinned = true), CopiedClip("a", 3), image("x", 2))
        assertEquals(items.take(2), ClipboardRules.clear(items))
    }

    @Test fun thePanelShowsATextsOwnLinesWithoutBlankOnes() {
        assertEquals("first\nsecond\nthird", ClipboardRules.preview("  first\n\n\n  second\nthird \n"))
    }

    @Test fun persistenceRunsOffTheCallerThreadCoalescesBurstsAndHonorsDelete() {
        val dir = Files.createTempDirectory("hex-clipboard-persist").toFile()
        val executor = Executors.newSingleThreadExecutor { Thread(it, "test-clipboard-writer").apply { isDaemon = true } }
        try {
            val target = File(dir, "clipboard-history.json")
            val firstStarted = CountDownLatch(1)
            val releaseFirst = CountDownLatch(1)
            val settled = CountDownLatch(2)
            val writerThread = AtomicReference<Thread>()
            val events = Collections.synchronizedList(ArrayList<String>())

            val persistence = ClipboardPersistence<String>(
                executor = executor,
                write = { file, snapshot ->
                    writerThread.set(Thread.currentThread())
                    if (snapshot == "v1") {
                        firstStarted.countDown()
                        assertTrue(releaseFirst.await(5, TimeUnit.SECONDS))
                    }
                    file.writeText(snapshot)
                    events.add("write:$snapshot")
                    settled.countDown()
                },
                remove = { file ->
                    file.delete()
                    events.add("delete")
                },
            )

            // v1 starts on the background thread; caller returns immediately without blocking on fsync.
            persistence.save(target, "v1")
            assertTrue(firstStarted.await(5, TimeUnit.SECONDS))
            assertNotEquals(Thread.currentThread(), writerThread.get())

            // Rapid intermediate snapshots v2..v19 coalesce into v20 while v1 is in flight.
            for (i in 2..20) persistence.save(target, "v$i")
            releaseFirst.countDown()
            assertTrue(settled.await(5, TimeUnit.SECONDS))
            executor.submit {}.get(5, TimeUnit.SECONDS)

            assertEquals(listOf("write:v1", "write:v20"), events.toList())
            assertEquals("v20", target.readText())

            // A delete queued after a write removes the file and never lets an earlier queued write win.
            val blockWrite = CountDownLatch(1)
            val writeEntered = CountDownLatch(1)
            val log = Collections.synchronizedList(ArrayList<String>())
            val deleting = ClipboardPersistence<String>(
                executor = executor,
                write = { file, snapshot ->
                    if (snapshot == "hold") {
                        writeEntered.countDown()
                        assertTrue(blockWrite.await(5, TimeUnit.SECONDS))
                    }
                    file.writeText(snapshot)
                    log.add("write:$snapshot")
                },
                remove = { file ->
                    file.delete()
                    log.add("delete")
                },
            )

            deleting.save(target, "hold")
            assertTrue(writeEntered.await(5, TimeUnit.SECONDS))
            deleting.save(target, "superseded")
            deleting.delete(target)
            blockWrite.countDown()
            executor.submit {}.get(5, TimeUnit.SECONDS)

            assertEquals(listOf("write:hold", "delete"), log.toList())
            assertFalse(target.exists())
        } finally {
            executor.shutdownNow()
            dir.deleteRecursively()
        }
    }
}
