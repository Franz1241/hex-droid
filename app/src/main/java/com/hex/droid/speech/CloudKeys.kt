package com.hex.droid.speech

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The person's API keys for Cloud transcription, one for each provider and only for the server
 * ([cloudOrigin]) it was typed for: with another address there is no key until a new one is typed. Each is encrypted with AES-GCM by a key that Android's Keystore made and never hands out, and only
 * the ciphertext is saved, in a preferences file of its own. That file stays on the phone like every other
 * (res/xml/data_extraction_rules.xml leaves out all of them, backup and transfer), and would be useless on another one.
 * Every dictation surface, the keyboard's service included, runs in Hex's one process and reads it here. The Keystore key
 * asks for no unlock, since the keyboard dictates whenever it shows. Every call reads or writes files and asks the Keystore,
 * so none belongs on the main thread. */
internal class CloudKeys(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** The server [provider]'s saved key belongs to, or null when none is saved. Each is saved as "origin ciphertext". */
    fun origin(provider: CloudProvider) = prefs.getString(provider.name, null)?.substringBefore(' ', "")?.takeIf(String::isNotEmpty)

    /** The key for [cloud]'s server, or null when there is none, it belongs to another or Android can no longer decrypt it. */
    fun key(cloud: CloudSpeech): String? {
        val origin = cloudOrigin(cloud.base) ?: return null
        if (origin(cloud.provider) != origin) return null
        val saved = prefs.getString(cloud.provider.name, null) ?: return null
        return try {
            val bytes = Base64.decode(saved.substringAfter(' '), Base64.NO_WRAP)
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, secret(create = false) ?: return null, GCMParameterSpec(128, bytes, 0, IV_BYTES))
            // The server is sealed with the key, so editing the file can't move a key to another one.
            cipher.updateAAD(sealedWith(cloud.provider, origin))
            cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES).decodeToString()
        } catch (_: Exception) {
            null
        }
    }

    /** Saves [key] for the server [origin] in place of [provider]'s last one; false when the Keystore failed, and nothing
     * is saved then. */
    fun save(provider: CloudProvider, origin: String, key: String): Boolean = try {
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.ENCRYPT_MODE, secret(create = true))
        cipher.updateAAD(sealedWith(provider, origin))
        val sealed = cipher.iv.also { check(it.size == IV_BYTES) } + cipher.doFinal(key.toByteArray())
        prefs.edit().putString(provider.name, origin + " " + Base64.encodeToString(sealed, Base64.NO_WRAP)).commit()
    } catch (_: Exception) {
        false
    }

    /** Forgets [provider]'s key, and the Keystore's with the last one. */
    fun clear(provider: CloudProvider) {
        prefs.edit().remove(provider.name).commit()
        if (prefs.all.isEmpty()) synchronized(CloudKeys) { runCatching { store().deleteEntry(ALIAS) } }
    }

    private fun sealedWith(provider: CloudProvider, origin: String) = (provider.name + "\n" + origin).toByteArray()

    private fun store() = KeyStore.getInstance(STORE).apply { load(null) }

    private fun secret(create: Boolean): SecretKey? = synchronized(CloudKeys) {
        (store().getKey(ALIAS, null) as? SecretKey) ?: if (!create) null else
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).apply {
                init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256).build())
            }.generateKey()
    }

    private companion object {
        const val FILE = "cloud_keys"
        const val STORE = "AndroidKeyStore"
        const val ALIAS = "hex.cloud.keys"
        const val CIPHER = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}
