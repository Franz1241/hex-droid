package com.hex.droid.keyboard

import android.content.SharedPreferences
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.lang.reflect.Proxy
import java.nio.file.Files
import com.hex.droid.typing.TypingPreferences
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Clipboard history's images (ClipboardImages.kt): which clips are read as one, the size limit, the files that come and
 * go with the entries, and which editors take one; and the settings the history starts with. */
class ClipboardImagesTest {
    private val root = Files.createTempDirectory("hex-clipboard-images").toFile()
    private val store = ClipImageStore(root)
    @After fun clean() { root.deleteRecursively() }

    private fun clip(name: String, at: Long, pinned: Boolean = false) = CopiedClip("", at, pinned, ClipImage(name, "image/png", 3))
    private fun save(name: String) = store.save(name, byteArrayOf(1, 2, 3), byteArrayOf(4))
    private fun names(dir: File) = dir.list().orEmpty().toSet()

    @Test fun aClipIsReadAsAnImageWhenItSaysSoOrHasOnlyAnAddress() {
        assertTrue(ClipImages.reads(saysImage = true, hasAddress = true, hasText = false))
        // A browser's image with its description beside it is the image.
        assertTrue(ClipImages.reads(saysImage = true, hasAddress = true, hasText = true))
        // A gallery's bare list of addresses: the address's own type decides next.
        assertTrue(ClipImages.reads(saysImage = false, hasAddress = true, hasText = false))
        assertFalse(ClipImages.reads(saysImage = false, hasAddress = true, hasText = true))
        assertFalse(ClipImages.reads(saysImage = true, hasAddress = false, hasText = false))
    }

    @Test fun anImageIsHeldToTheSamePrivacyRulesAsAText() {
        assertTrue(ClipboardRules.allows(sensitive = false, own = false, secureField = false, noLearning = false))
        assertFalse(ClipboardRules.allows(sensitive = true, own = false, secureField = false, noLearning = false))
        assertFalse(ClipboardRules.allows(sensitive = false, own = true, secureField = false, noLearning = false))
        assertFalse(ClipboardRules.allows(sensitive = false, own = false, secureField = true, noLearning = false))
        assertFalse(ClipboardRules.allows(sensitive = false, own = false, secureField = false, noLearning = true))
    }

    @Test fun anImageOverTheLimitIsNotReadToItsEnd() {
        assertArrayEquals(ByteArray(100) { 7 }, ClipImages.read(ByteArrayInputStream(ByteArray(100) { 7 }), max = 100))
        assertNull(ClipImages.read(ByteArrayInputStream(ByteArray(101)), max = 100))
        assertNull(ClipImages.read(ByteArrayInputStream(ByteArray(0))))
        var given = 0L
        val endless = object : InputStream() {
            override fun read() = 0
            override fun read(b: ByteArray, off: Int, len: Int): Int { given += len; return len }
        }
        assertNull(ClipImages.read(endless))
        assertTrue(given < ClipImages.MAX_BYTES + 1024 * 1024)
    }

    @Test fun aFileIsNamedByItsContentAndItsTypeReadBackFromTheName() {
        val hash = ClipImages.hash("image".toByteArray())
        assertEquals(64, hash.length)
        assertEquals("$hash.jpg", ClipImages.name(hash, "image/JPG"))
        for (type in listOf("image/png", "image/jpeg", "image/gif", "image/webp", "image/heic", "image/heif", "image/avif", "image/bmp"))
            assertEquals(type, ClipImages.mime(ClipImages.name(hash, type)))
        assertNull(ClipImages.name(hash, "image/svg+xml"))
        assertNull(ClipImages.mime("$hash.txt"))
        assertNull(ClipImages.mime(null))
    }

    @Test fun aThumbnailKeepsTheShapeAndNeverGrows() {
        assertEquals(427 to 320, ClipImages.thumb(4000, 3000))
        assertEquals(320 to 711, ClipImages.thumb(1080, 2400))
        assertEquals(50 to 40, ClipImages.thumb(50, 40))
        // A long screenshot is cut at three times the tile's side, and a line is still a pixel wide.
        assertEquals(96 to 960, ClipImages.thumb(1000, 10_000))
        assertEquals(1 to 960, ClipImages.thumb(1, 20_000))
    }

    @Test fun anEditorTakesAnImageOnlyWhenItListsItsType() {
        fun takes(vararg types: String) = ClipImages.accepted(types, "image/png")
        assertTrue(takes("image/png"))
        assertTrue(takes("image/gif", "IMAGE/PNG"))
        assertTrue(takes("image/*"))
        assertTrue(takes("*/*"))
        assertFalse(takes("image/gif", "image/jpeg"))
        assertFalse(takes("text/plain", "video/*"))
        assertFalse(takes())
        assertFalse(ClipImages.accepted(null, "image/png"))
        assertTrue(ClipImages.accepted(arrayOf("image/jpg"), "image/jpeg"))
    }

    // Files.

    @Test fun anImagesFilesGoWithItsEntry() {
        listOf("a.png", "b.png", "c.png").forEach(::save)
        var items = listOf(clip("a.png", 3), clip("b.png", 2, pinned = true), clip("c.png", 1), CopiedClip("words", 0))
        items = ClipboardRules.delete(items, "image:a.png")
        store.sweep(ClipboardRules.files(items))
        assertEquals(setOf("b.png", "c.png"), names(store.images))
        assertEquals(setOf("b.png", "c.png"), names(store.thumbs))
        items = ClipboardRules.clear(items)
        store.sweep(ClipboardRules.files(items))
        assertEquals(setOf("b.png"), names(store.images))
        // The history turned off.
        store.sweep(ClipboardRules.files(emptyList()))
        assertEquals(emptySet<String>(), names(store.images) + names(store.thumbs))
    }

    @Test fun anImagePushedOutByTheLimitOrExpiredTakesItsFilesWithIt() {
        save("old.png"); save("pin.png")
        val start = listOf(clip("pin.png", 0, pinned = true), clip("old.png", 1))
        val full = (2..40).fold(start) { list, i -> ClipboardRules.add(list, CopiedClip("t$i", i.toLong())) }
        assertEquals(setOf("pin.png"), ClipboardRules.files(full))
        store.sweep(ClipboardRules.files(full))
        assertEquals(setOf("pin.png"), names(store.images))
        assertEquals(setOf("pin.png"), ClipboardRules.files(ClipboardRules.current(start, ClipLifetime.Day.millis!! + 1, ClipLifetime.Day.millis)))
    }

    @Test fun aFileCutShortIsWrittenAgainAndAWholeOneIsLeftAlone() {
        save("a.png")
        store.image("a.png").writeBytes(byteArrayOf(1))
        save("a.png")
        assertArrayEquals(byteArrayOf(1, 2, 3), store.image("a.png").readBytes())
        store.image("a.png").setLastModified(1_000)
        save("a.png")
        assertEquals(1_000, store.image("a.png").lastModified())
    }

    @Test fun sweepingBeforeAnythingWasKeptDoesNothing() = store.sweep(emptySet())

    // The grid and the settings.

    @Test fun threeTilesAcrossAPhoneAndMoreOnAWiderScreen() {
        assertEquals(listOf(3, 3, 3, 5, 7, 8), listOf(320, 360, 412, 600, 900, 2000).map(ClipboardGrid::columns))
    }

    /** Settings saved as [saved], read-only. */
    private fun settings(vararg saved: Pair<String, Any>) = TypingPreferences(Proxy.newProxyInstance(javaClass.classLoader,
        arrayOf(SharedPreferences::class.java)) { _, method, args ->
            if (method.name == "contains") saved.toMap().containsKey(args[0]) else saved.toMap()[args[0]] ?: args[1]
        } as SharedPreferences)

    @Test fun theHistoryIsOnUnlessItWasTurnedOffByHandWhileItWasALab() {
        assertEquals("clipboardHistory", TypingPreferences.CLIPBOARD_HISTORY)
        assertTrue(settings().clipboardHistory)
        assertTrue(settings("clipboardHistory" to true).clipboardHistory)
        assertFalse(settings("clipboardHistory" to false).clipboardHistory)
    }

    @Test fun eachTurnOfTheSwitchStartsAnotherEraInTheSameSave() {
        val saved = HashMap<String, Any?>()
        val saves = mutableListOf<Set<String>>()
        lateinit var editor: SharedPreferences.Editor
        val edits = HashMap<String, Any?>()
        editor = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences.Editor::class.java)) { _, method, args ->
            if (method.name.startsWith("put")) { edits[args[0] as String] = args[1]; editor }
            else { saves += edits.keys.toSet(); saved += edits; edits.clear(); null }
        } as SharedPreferences.Editor
        val typing = TypingPreferences(Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences::class.java)) { _, method, args ->
            when (method.name) {
                "edit" -> editor
                "contains" -> saved.containsKey(args[0])
                else -> saved[args[0]] ?: args[1]
            }
        } as SharedPreferences)
        assertEquals(0, typing.clipEra)
        typing.clipboardHistory = true // already on: the file stays good
        assertEquals(0, typing.clipEra)
        typing.clipboardHistory = false
        assertEquals(1, typing.clipEra)
        typing.clipboardHistory = true
        assertEquals(2, typing.clipEra)
        assertEquals(List(2) { setOf("clipboardHistory", "clipboardEra") }, saves)
    }

    /** A password field (Hex's own API key field is one: Compose asks for the password variation): copies made while it is
     * open are not kept. */
    @Test fun aComposePasswordFieldIsSecure() {
        val type = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        assertTrue(FieldTyping.of(type, 0).secure)
    }

    @Test fun nothingIsForgottenByTimeUnlessChosen() {
        assertEquals(ClipLifetime.Never, settings().clipLifetime)
        for (it in ClipLifetime.entries) assertEquals(it, settings("clipboardLifetime" to it.key).clipLifetime)
        assertEquals(ClipLifetime.Never, settings("clipboardLifetime" to "a fortnight").clipLifetime)
    }
}
