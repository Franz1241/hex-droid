package com.hex.droid.speech

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal enum class Delivery { Inserted, Copied, MissingField, Home, Returned }

internal data class RecentDictation(val id: String, val time: Long, val language: String,
                                    val delivery: Delivery, val text: String) {
    override fun toString() = "RecentDictation(redacted)"
    fun current(now: Long) = time > 0 && time <= now && now - time < LIFETIME

    companion object {
        const val LIFETIME = 7L * 24 * 60 * 60 * 1000
        const val LIMIT = 3
        const val MAX_CHARS = 8192

        fun allowed(enabled: Boolean, password: Boolean, learns: Boolean, privateRequest: Boolean) =
            enabled && !password && learns && !privateRequest

        fun bounded(text: String): String {
            if (text.length <= MAX_CHARS) return text
            return text.take(if (text[MAX_CHARS - 1].isHighSurrogate()) MAX_CHARS - 1 else MAX_CHARS)
        }
    }
}

internal interface HistoryCipher {
    fun seal(plain: ByteArray): ByteArray
    fun open(sealed: ByteArray): ByteArray
}

/** The provider supplies a fresh random IV for every write. The key stays in Android Keystore. */
internal class AesHistoryCipher(private val key: (create: Boolean) -> SecretKey) : HistoryCipher {
    override fun seal(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        return cipher.iv.also { check(it.size == 12) } + cipher.doFinal(plain)
    }

    override fun open(sealed: ByteArray): ByteArray {
        if (sealed.size < 28) throw AEADBadTagException()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, sealed, 0, 12))
        return cipher.doFinal(sealed, 12, sealed.size - 12)
    }
}

/** Only ciphertext crosses the storage boundary. A missing, damaged or unauthenticated file yields no entries. */
internal class DictationArchive(private val cipher: HistoryCipher, private val read: () -> ByteArray?,
                                  private val write: (ByteArray?) -> Unit) {
    private fun decode(bytes: ByteArray) = DataInputStream(cipher.open(bytes).inputStream()).use { input ->
        require(input.readInt() == 1)
        List(input.readInt().also { require(it in 0..RecentDictation.LIMIT) }) {
            RecentDictation(input.readUTF(), input.readLong(), input.readUTF(), Delivery.valueOf(input.readUTF()),
                input.readUTF().also { require(it.length <= RecentDictation.MAX_CHARS) })
        }
    }

    private fun save(items: List<RecentDictation>) {
        if (items.isEmpty()) return write(null)
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeInt(1)
            out.writeInt(items.size)
            for (item in items) {
                out.writeUTF(item.id)
                out.writeLong(item.time)
                out.writeUTF(item.language)
                out.writeUTF(item.delivery.name)
                out.writeUTF(item.text)
            }
        }
        write(cipher.seal(bytes.toByteArray()))
    }

    fun clear() = write(null)

    fun update(now: Long, change: (List<RecentDictation>) -> List<RecentDictation> = { it }): List<RecentDictation> {
        // A damaged GCM tag must not prevent the next save. Transient Keystore failures still propagate
        // to the worker so an unavailable key never causes us to replace a valid archive.
        val old = try { read()?.let(::decode).orEmpty() } catch (_: AEADBadTagException) { emptyList() }
        val items = change(old.filter { it.current(now) }).filter { it.current(now) && it.text.isNotBlank() }
            .take(RecentDictation.LIMIT).map { it.copy(text = RecentDictation.bounded(it.text)) }
        if (items != old) save(items)
        return items
    }
}
