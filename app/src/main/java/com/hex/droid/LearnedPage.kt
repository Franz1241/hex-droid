package com.hex.droid

import android.content.ContentResolver
import android.provider.UserDictionary
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hex.droid.typing.TypingMemory
import com.hex.droid.typing.TypingPreferences
import com.hex.droid.typing.WordUse
import com.hex.droid.typing.WordUseStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A word in Android's personal dictionary: where Learn new words puts what it learns, with the words you added
 * yourself. Android does not say which is which, so the page shows them all. */
internal data class DictionaryWord(val id: Long, val word: String)

internal object LearnedDictionary {
    /** At most this many are listed, newest first. */
    const val SHOWN = 300

    /** The dictionary's words, newest first, without its text shortcuts; null when Android won't show them (Hex is
     * not an enabled keyboard). */
    fun read(resolver: ContentResolver): List<DictionaryWord>? = try {
        resolver.query(UserDictionary.Words.CONTENT_URI,
            arrayOf(UserDictionary.Words._ID, UserDictionary.Words.WORD, UserDictionary.Words.SHORTCUT),
            null, null, UserDictionary.Words._ID + " DESC")?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val word = cursor.getString(1)?.trim().orEmpty()
                    val shortcut = cursor.getString(2)?.trim().orEmpty()
                    if (word.isNotEmpty() && (shortcut.isEmpty() || shortcut.equals(word, ignoreCase = true))) add(DictionaryWord(cursor.getLong(0), word))
                }
            }
        }
    } catch (_: RuntimeException) { null }

    fun remove(resolver: ContentResolver, id: Long) = try {
        resolver.delete(UserDictionary.Words.CONTENT_URI, UserDictionary.Words._ID + "=?", arrayOf(id.toString())) > 0
    } catch (_: RuntimeException) { false }
}

/** Typing › What Hex has learned: everything typing has taught it, each line with its own Remove. */
@Composable
internal fun LearnedPage(typing: TypingPreferences, revision: Int) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var words by remember { mutableStateOf<List<DictionaryWord>?>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        words = withContext(Dispatchers.IO) { LearnedDictionary.read(context.contentResolver) }
        loaded = true
    }
    var local by remember { mutableIntStateOf(0) }
    val seen = remember(revision, local) { typing.seenWords.asReversed() }
    val rejected = remember(revision, local) { typing.rejections.asReversed() }
    val unreadable = remember(revision, local) { typing.unreadableRejections }

    Label(stringResource(R.string.learned_intro), muted = true, size = 13, lines = Int.MAX_VALUE,
        mod = Modifier.padding(horizontal = 16.dp))

    Section(R.string.learned_words) {
        val list = words
        when {
            !loaded -> Note(stringResource(R.string.learned_loading))
            list == null -> Note(stringResource(R.string.learned_words_unavailable))
            list.isEmpty() -> Note(stringResource(R.string.learned_words_empty))
            else -> {
                list.take(LearnedDictionary.SHOWN).forEachIndexed { i, entry ->
                    if (i != 0) Rule()
                    Line(entry.word, null) {
                        // Taken out by hand: counting never puts it back.
                        typing.forgetWord(entry.word)
                        words = list - entry
                        scope.launch(Dispatchers.IO) { LearnedDictionary.remove(context.contentResolver, entry.id) }
                    }
                }
                if (list.size > LearnedDictionary.SHOWN) {
                    Rule(); Note(stringResource(R.string.learned_words_more, list.size - LearnedDictionary.SHOWN))
                }
            }
        }
    }

    Section(R.string.learned_seen) {
        if (seen.isEmpty()) Note(stringResource(R.string.learned_seen_empty, TypingMemory.LEARN_AFTER))
        else seen.forEachIndexed { i, entry ->
            if (i != 0) Rule()
            Line(entry.word, stringResource(R.string.learned_seen_count, entry.count, TypingMemory.LEARN_AFTER)) {
                typing.unsee(entry.word, entry.language); local++
            }
        }
    }

    val use = remember { WordUseStore.get(context) }
    val used = remember(local) { use.top(USED_SHOWN) }
    Section(R.string.learned_used) {
        if (used.isEmpty()) Note(stringResource(R.string.learned_used_empty, WordUse.MIN_WORD))
        else {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Label(stringResource(R.string.learned_used_note), muted = true, size = 13, lines = Int.MAX_VALUE, mod = Modifier.weight(1f))
                Action(stringResource(R.string.learned_used_clear)) {
                    use.clear(); local++
                    scope.launch(Dispatchers.IO) { WordUseStore.save(context) }
                }
            }
            for ((word, count) in used) {
                Rule()
                Line(word, stringResource(R.string.learned_used_count, count)) {
                    use.forget(word); local++
                    scope.launch(Dispatchers.IO) { WordUseStore.save(context) }
                }
            }
        }
    }

    Section(R.string.learned_rejected) {
        if (rejected.isEmpty() && unreadable == 0) Note(stringResource(R.string.learned_rejected_empty))
        rejected.forEachIndexed { i, entry ->
            if (i != 0) Rule()
            Line(entry.original + " → " + entry.replacement,
                stringResource(if (entry.blocked) R.string.learned_rejected_blocked else R.string.learned_rejected_once)) {
                typing.rejections = typing.rejections - entry; local++
            }
        }
        if (unreadable > 0) {
            if (rejected.isNotEmpty()) Rule()
            Line(stringResource(R.string.learned_rejected_older, unreadable), stringResource(R.string.learned_rejected_older_detail)) {
                typing.forgetUnreadableRejections(); local++
            }
        }
    }
}

private const val USED_SHOWN = 60

@Composable
private fun Note(text: String) =
    Label(text, muted = true, size = 13, lines = Int.MAX_VALUE, mod = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))

@Composable
private fun Line(title: String, detail: String?, remove: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Entry(title, detail, value = "", titleLines = 2, mod = Modifier.weight(1f))
        Action(stringResource(R.string.learned_remove), onClick = remove)
    }
}
