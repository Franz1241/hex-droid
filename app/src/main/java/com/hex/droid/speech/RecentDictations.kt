package com.hex.droid.speech

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.system.Os
import android.system.OsConstants
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.util.UUID
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Shared by the IME, Home and sheets in Hex's process. All file and Keystore operations run in order on one worker. */
internal object RecentDictations {
    private const val ALIAS = "hex.recent.dictations"
    private const val STORE = "AndroidKeyStore"
    private val worker = ScheduledThreadPoolExecutor(1) { Thread(it, "Hex recent dictations") }
        .apply { removeOnCancelPolicy = true }
    private var expiry: ScheduledFuture<*>? = null
    private val rows = MutableStateFlow<List<RecentDictation>>(emptyList())
    val items = rows.asStateFlow()
    @Volatile private var generation = 0L

    // Only the IME knows the editor flags. Also protect a sheet opened over that editor.
    var passwordEditor = false
    var editorAllowsLearning = true

    /** Freeze privacy at microphone start. A field change or off/on cycle during decoding cannot grant permission. */
    fun permit(context: Context, privateRequest: Boolean): Long? =
        generation.takeIf { RecentDictation.allowed(SpeechPreferences(context).keepDictations,
            password = passwordEditor, learns = editorAllowsLearning, privateRequest = privateRequest) }

    fun remember(context: Context, permit: Long?, text: String, options: SpeechOptions, delivery: Delivery): String? {
        if (permit != generation || text.isBlank()) return null
        val item = RecentDictation(UUID.randomUUID().toString(), System.currentTimeMillis(),
            if (options.translate) "en" else options.spoken.code, delivery, RecentDictation.bounded(text))
        update(context) { listOf(item) + it }
        return item.id
    }

    fun refresh(context: Context) = update(context) { it }
    fun delete(context: Context, id: String) = update(context) { rows -> rows.filterNot { it.id == id } }
    fun delivered(context: Context, ids: List<String>, delivery: Delivery) {
        if (ids.isEmpty()) return
        update(context) { rows -> rows.map { if (it.id in ids) it.copy(delivery = delivery) else it } }
    }

    @Synchronized fun clear(context: Context) {
        generation++
        rows.value = emptyList()
        val app = context.applicationContext
        worker.execute {
            expiry?.cancel(false)
            runCatching { archive(app).clear() }
        }
    }

    private fun update(context: Context, change: (List<RecentDictation>) -> List<RecentDictation>) {
        val app = context.applicationContext
        val expected = generation
        worker.execute {
            if (expected != generation) return@execute
            val items = try {
                val file = archive(app)
                if (SpeechPreferences(app).keepDictations) file.update(System.currentTimeMillis(), change)
                else { file.clear(); emptyList() }
            } catch (_: Exception) {
                // Never fall back to plaintext, log an exception containing input, or interrupt delivery.
                emptyList()
            }
            synchronized(this) {
                if (expected != generation) return@execute
                rows.value = items
            }
            expiry?.cancel(false)
            expiry = items.minOfOrNull { it.time }?.let { oldest ->
                worker.schedule({ refresh(app) }, oldest + RecentDictation.LIFETIME - System.currentTimeMillis(),
                    TimeUnit.MILLISECONDS)
            }
        }
    }

    private fun keyStore() = KeyStore.getInstance(STORE).apply { load(null) }
    private fun key(create: Boolean): SecretKey {
        (keyStore().getKey(ALIAS, null) as? SecretKey)?.let { return it }
        check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
        }.generateKey()
    }

    private fun archive(context: Context): DictationArchive {
        val file = AtomicFile(File(context.noBackupFilesDir, "recent-dictations"))
        return DictationArchive(AesHistoryCipher(::key), read = {
            if (file.baseFile.exists()) file.readFully() else null
        }, write = { sealed ->
            if (sealed == null) {
                file.delete()
                keyStore().deleteEntry(ALIAS)
            } else {
                val out = file.startWrite()
                try {
                    Os.fchmod(out.fd, OsConstants.S_IRUSR or OsConstants.S_IWUSR)
                    out.write(sealed)
                    file.finishWrite(out)
                } catch (e: Exception) {
                    file.failWrite(out)
                    throw e
                }
            }
        })
    }
}
