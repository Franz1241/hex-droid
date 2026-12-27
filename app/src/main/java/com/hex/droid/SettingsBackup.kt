package com.hex.droid

import com.hex.droid.words.Json
import com.hex.droid.words.JsonRefusal
import com.hex.droid.words.StrictJson

/** Settings › Privacy & about › Export settings and Import settings: Hex Droid's preferences as one JSON file the
 * owner saves and opens themselves, to carry them over a reinstall. The preference stores in [STORES], value for
 * value and type for type, and the imported word list. Never in it: cloud API keys (their encryption key cannot leave
 * this phone's Keystore), clipboard history, recent dictations, speech model files or anything Hex keeps about the
 * phone itself (the NPU's record, download choices, the feedback install id). */
internal object SettingsBackup {
    const val FORMAT = "hex-droid-settings"
    const val VERSION = 1
    const val MIME_TYPE = "application/json"
    const val FILE_NAME = "hex-droid-settings.json"
    /** Larger than any real file: 50,000 imported words are about half a megabyte. */
    const val MAX_BYTES = 16 * 1024 * 1024
    const val WORDS_FILE = "imported-words.txt"
    /** The stores a file may carry. Any other name in a file is ignored, so a file can never write elsewhere. */
    val STORES = listOf("typing", "speech", "modelChoice", "adaptiveTouch", "androidx.emoji2.emojipicker.preferences")

    /** What a file holds: each store's values as SharedPreferences gives them (Boolean, Int, Long, Float, String or
     * Set<String>), and the imported words' text, or null for none. */
    data class Contents(val stores: Map<String, Map<String, Any>>, val words: String?, val app: String = "")

    /** Why a file was refused. */
    enum class Refusal { NotJson, NotSettings, Newer }
    class Refused(val why: Refusal) : Exception(why.name, null, false, false)

    fun encode(contents: Contents): String = buildString {
        append("{\n\"format\":"); string(FORMAT); append(",\n\"version\":").append(VERSION)
        append(",\n\"app\":"); string(contents.app)
        append(",\n\"stores\":{")
        var firstStore = true
        for (name in STORES) {
            val values = contents.stores[name] ?: continue
            if (!firstStore) append(','); firstStore = false
            append('\n'); string(name); append(":{")
            var first = true
            for ((key, value) in values.toSortedMap()) {
                val text = value(value) ?: continue
                if (!first) append(','); first = false
                append('\n'); string(key); append(':').append(text)
            }
            append('}')
        }
        append("},\n\"files\":{")
        if (contents.words != null) { string(WORDS_FILE); append(':'); string(contents.words) }
        append("}\n}\n")
    }

    /** A value as `[type, value]`. Longs and floats travel as text: JSON numbers lose a long's last digits in some
     * readers and have no NaN. Null for a type SharedPreferences never holds. */
    private fun value(value: Any): String? = when (value) {
        is Boolean -> "[\"b\",$value]"
        is Int -> "[\"i\",$value]"
        is Long -> "[\"l\",\"$value\"]"
        is Float -> "[\"f\",\"$value\"]"
        is String -> buildString { append("[\"s\","); string(value); append(']') }
        is Set<*> -> buildString {
            append("[\"S\",[")
            value.filterIsInstance<String>().sorted().forEachIndexed { i, item -> if (i > 0) append(','); string(item) }
            append("]]")
        }
        else -> null
    }

    private fun StringBuilder.string(text: String) {
        append('"')
        for (c in text) when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c == '\n' -> append("\\n")
            c == '\r' -> append("\\r")
            c == '\t' -> append("\\t")
            c < ' ' || c == '\u2028' || c == '\u2029' || c.isSurrogate() -> append("\\u").append("%04x".format(c.code))
            else -> append(c)
        }
        append('"')
    }

    /** The file's contents, or [Refused]. A value whose type or shape isn't one [encode] writes refuses the whole
     * file: half a set of settings is worse than none. */
    fun decode(text: String): Contents {
        val root = try { StrictJson.parse(text) as? Json.Obj } catch (_: JsonRefusal) { null } ?: throw Refused(Refusal.NotJson)
        fun no(): Nothing = throw Refused(Refusal.NotSettings)
        if ((root.members["format"] as? Json.Str)?.value != FORMAT) no()
        val version = (root.members["version"] as? Json.Num)?.text?.toIntOrNull() ?: no()
        if (version > VERSION) throw Refused(Refusal.Newer)
        if (version < 1) no()
        val stores = (root.members["stores"] as? Json.Obj ?: no()).members.filterKeys { it in STORES }.mapValues { (_, store) ->
            (store as? Json.Obj ?: no()).members.mapValues { (_, entry) ->
                val pair = (entry as? Json.Arr)?.items?.takeIf { it.size == 2 } ?: no()
                val held = pair[1]
                when ((pair[0] as? Json.Str)?.value) {
                    "b" -> (held as? Json.Bool)?.value
                    "i" -> (held as? Json.Num)?.text?.toIntOrNull()
                    "l" -> (held as? Json.Str)?.value?.toLongOrNull()
                    "f" -> (held as? Json.Str)?.value?.toFloatOrNull()
                    "s" -> (held as? Json.Str)?.value
                    "S" -> (held as? Json.Arr)?.items?.map { (it as? Json.Str)?.value ?: no() }?.toSet()
                    else -> null
                } ?: no()
            }
        }
        val files = root.members["files"] as? Json.Obj ?: no()
        val words = files.members[WORDS_FILE]?.let { (it as? Json.Str)?.value ?: no() }
        return Contents(stores, words, (root.members["app"] as? Json.Str)?.value.orEmpty())
    }
}
