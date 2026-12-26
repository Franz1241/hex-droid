package com.hex.droid.speech

import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Test

class DictationArchiveTest {
    private var disk: ByteArray? = null
    private val fake = object : HistoryCipher {
        override fun seal(plain: ByteArray) = plain.reversedArray()
        override fun open(sealed: ByteArray) = sealed.reversedArray()
    }
    private fun store(cipher: HistoryCipher = fake) = DictationArchive(cipher, { disk }, { disk = it })
    private val now = 1_800_000_000_000L
    private fun item(n: Int) = RecentDictation("id$n", now + n, "es", Delivery.MissingField, "Prueba $n")

    @Test fun newestThreeSurviveReopeningAndOnlyCiphertextReachesDisk() {
        for (n in 1..5) store().update(now + n) { listOf(item(n)) + it }
        assertFalse(disk!!.decodeToString().contains("Prueba"))
        assertEquals(listOf(item(5), item(4), item(3)), store().update(now + 6))
        assertFalse(item(5).toString().contains("Prueba"))
    }

    @Test fun expiresIndividuallyAtSevenDaysAndErasesEmptyArchive() {
        val store = store()
        store.update(now + 1) { listOf(item(1), item(0)) }
        assertEquals(2, store.update(now + RecentDictation.LIFETIME - 1).size)
        assertEquals(listOf(item(1)), store.update(now + RecentDictation.LIFETIME))
        assertTrue(store.update(now + RecentDictation.LIFETIME + 1).isEmpty())
        assertNull(disk)
    }

    @Test fun boundedUnicodeAndWhitespaceOnlyResults() {
        val prefix = "a".repeat(RecentDictation.MAX_CHARS - 1)
        store().update(now) { listOf(item(0).copy(text = prefix + "🙂"), item(0).copy(text = "  ")) }
        assertEquals(prefix, store().update(now).single().text)
    }

    @Test fun settingPasswordsPrivateEditorsAndPrivateRequestsEachVetoSaving() {
        for (mask in 0..15) {
            assertEquals(mask == 0, RecentDictation.allowed(enabled = mask and 1 == 0, password = mask and 2 != 0,
                learns = mask and 4 == 0, privateRequest = mask and 8 != 0))
        }
    }

    @Test fun deleteAndDeliveryUpdatesNeverRecreateAnEntry() {
        val store = store()
        store.update(now + 1) { listOf(item(1), item(0)) }
        store.update(now + 1) { list -> list.filterNot { it.id == "id0" } }
        val copied = store.update(now + 1) { list -> list.map { it.copy(delivery = Delivery.Copied) } }
        assertEquals(listOf(item(1).copy(delivery = Delivery.Copied)), copied)
        store.clear()
        assertTrue(store.update(now + 2).isEmpty())
        assertNull(disk)
    }

    @Test fun realGcmWithAnEphemeralKeyUsesFreshIvsAndRejectsChanges() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val cipher = AesHistoryCipher { key }
        val plain = "Test 🌎".toByteArray()
        val first = cipher.seal(plain)
        assertArrayEquals(plain, cipher.open(first))
        assertFalse(first.contentEquals(cipher.seal(plain)))
        first[first.lastIndex] = (first.last().toInt() xor 1).toByte()
        assertThrows(AEADBadTagException::class.java) { cipher.open(first) }
        assertThrows(AEADBadTagException::class.java) { cipher.open(ByteArray(8)) }
        store(cipher).update(now) { listOf(item(0)) }
        assertEquals(item(0), store(cipher).update(now).single())
        disk!![0] = (disk!![0].toInt() xor 1).toByte()
        assertTrue(store(cipher).update(now).isEmpty())
        store(cipher).update(now + 1) { listOf(item(1)) }
        assertEquals(item(1), store(cipher).update(now + 1).single())
    }
}
