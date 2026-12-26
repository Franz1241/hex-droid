package com.hex.droid

import android.content.ClipboardManager
import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hex.droid.keyboard.hexClip
import com.hex.droid.speech.*

internal fun RecentDictation.description(context: Context): String {
    val date = DateUtils.formatDateTime(context, time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME)
    val destination = context.getString(when (delivery) {
        Delivery.Inserted -> R.string.recent_inserted
        Delivery.Copied -> R.string.home_copied
        Delivery.MissingField -> R.string.recent_missing
        Delivery.Home -> R.string.recent_home
        Delivery.Returned -> R.string.recent_returned
    })
    return listOf(date, DictationLanguage.matching(language)?.label ?: language, destination).joinToString(" · ")
}

@Composable
internal fun RecentDictationRows(speech: SpeechPreferences, revision: Int, settings: Boolean) {
    val enabled = remember(revision) { speech.keepDictations }
    if (!settings && !enabled) return
    val context = LocalContext.current
    val recent by RecentDictations.items.collectAsState()
    val rows = recent.filter { it.current(System.currentTimeMillis()) }
    Section(R.string.recent_dictations) {
        if (settings) {
            Toggle(stringResource(R.string.keep_dictations), stringResource(R.string.recent_dictations_privacy), enabled) {
                speech.keepDictations = it
            }
            if (enabled) Rule()
        }
        if (!enabled) return@Section
        if (rows.isEmpty()) {
            Entry(stringResource(R.string.recent_empty))
            return@Section
        }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(stringResource(R.string.recent_copy), muted = true, size = 14, lines = 2, mod = Modifier.weight(1f))
            Action(stringResource(R.string.home_clear)) { RecentDictations.clear(context) }
        }
        for (item in rows) {
            Rule()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Entry(item.text, item.description(context), value = "", titleLines = 2, mod = Modifier.weight(1f), action = {
                    if (speech.keepDictations && item.current(System.currentTimeMillis()) && item in RecentDictations.items.value) {
                        context.getSystemService(ClipboardManager::class.java)
                            ?.setPrimaryClip(hexClip(context.getString(R.string.app_name), item.text))
                        RecentDictations.delivered(context, listOf(item.id), Delivery.Copied)
                    }
                })
                Action(stringResource(R.string.keyboard_clipboard_delete)) { RecentDictations.delete(context, item.id) }
            }
        }
    }
}
