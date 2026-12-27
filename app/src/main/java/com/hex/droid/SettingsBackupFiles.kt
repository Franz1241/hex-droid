package com.hex.droid

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.IOException

/** [SettingsBackup] against this phone's stores and a document the owner chose. */
internal object SettingsBackupFiles {
    private fun words(context: Context) = File(context.filesDir, SettingsBackup.WORDS_FILE)

    fun read(context: Context): SettingsBackup.Contents {
        val stores = SettingsBackup.STORES.associateWith { name ->
            context.getSharedPreferences(name, Context.MODE_PRIVATE).all.mapNotNull { (key, value) -> value?.let { key to it } }.toMap()
        }.filterValues { it.isNotEmpty() }
        val words = try { words(context).takeIf { it.isFile }?.readText() } catch (_: IOException) { null }
        return SettingsBackup.Contents(stores, words, BuildConfig.VERSION_NAME)
    }

    /** Writes the settings to [uri]; false when the document can't be written. */
    fun export(context: Context, uri: Uri): Boolean = try {
        val text = SettingsBackup.encode(read(context))
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } != null
    } catch (_: IOException) { false } catch (_: SecurityException) { false }

    /** Reads [uri], or null when it can't be read or is larger than any settings file. */
    fun load(context: Context, uri: Uri): String? = try {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val bytes = input.readNBytes(SettingsBackup.MAX_BYTES + 1)
            if (bytes.size > SettingsBackup.MAX_BYTES) null else bytes.toString(Charsets.UTF_8)
        }
    } catch (_: IOException) { null } catch (_: SecurityException) { null }

    /** Replaces every store [contents] carries with its values, and the imported words with its list. Stores it
     * doesn't carry are emptied too: the phone ends as the exporting one was. */
    fun apply(context: Context, contents: SettingsBackup.Contents): Boolean {
        var ok = true
        for (name in SettingsBackup.STORES) {
            val edit = context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear()
            for ((key, value) in contents.stores[name].orEmpty()) when (value) {
                is Boolean -> edit.putBoolean(key, value)
                is Int -> edit.putInt(key, value)
                is Long -> edit.putLong(key, value)
                is Float -> edit.putFloat(key, value)
                is String -> edit.putString(key, value)
                is Set<*> -> edit.putStringSet(key, value.filterIsInstance<String>().toSet())
            }
            ok = edit.commit() && ok
        }
        try {
            val file = words(context)
            if (contents.words == null) file.delete() else {
                val temp = File(context.filesDir, "${SettingsBackup.WORDS_FILE}.restore")
                temp.writeText(contents.words)
                if (!temp.renameTo(file)) { temp.delete(); ok = false }
            }
        } catch (_: IOException) { ok = false }
        return ok
    }
}
