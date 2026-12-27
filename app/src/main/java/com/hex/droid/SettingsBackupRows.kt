package com.hex.droid

import android.content.ComponentName
import android.content.Intent
import android.os.Process
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Settings › Privacy & about › Backup: the settings out to a file the owner names, and back in from one. An import
 * replaces what is here, so it asks first, and restarts Hex Droid (the keyboard too) so nothing keeps an old value. */
@Composable internal fun SettingsBackupRows() {
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<Int?>(null) }
    var pending by remember { mutableStateOf<SettingsBackup.Contents?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(SettingsBackup.MIME_TYPE)) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { SettingsBackupFiles.export(app, uri) }
            status = if (ok) R.string.settings_exported else R.string.settings_export_failed
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            pending = null
            val read = withContext(Dispatchers.IO) {
                val text = SettingsBackupFiles.load(app, uri) ?: return@withContext Result.failure(SettingsBackup.Refused(SettingsBackup.Refusal.NotJson))
                runCatching { SettingsBackup.decode(text) }
            }
            pending = read.getOrNull()
            status = when ((read.exceptionOrNull() as? SettingsBackup.Refused)?.why) {
                null -> if (read.isSuccess) null else R.string.settings_import_unreadable
                SettingsBackup.Refusal.Newer -> R.string.settings_import_newer
                else -> R.string.settings_import_unreadable
            }
        }
    }
    Section(R.string.settings_backup) {
        Entry(stringResource(R.string.settings_export), stringResource(R.string.settings_export_detail), noteLines = Int.MAX_VALUE,
            action = { pending = null; status = null; save.launch(SettingsBackup.FILE_NAME) })
        Rule()
        Entry(stringResource(R.string.settings_import), stringResource(R.string.settings_import_detail), noteLines = Int.MAX_VALUE,
            action = { status = null; open.launch(arrayOf(SettingsBackup.MIME_TYPE, "text/plain", "application/octet-stream")) })
    }
    val chosen = pending
    if (chosen != null) {
        Label(stringResource(R.string.settings_import_confirm), size = 14, lines = Int.MAX_VALUE)
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Action(stringResource(R.string.settings_import_replace)) {
                pending = null
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { SettingsBackupFiles.apply(app, chosen) }
                    if (!ok) { status = R.string.settings_import_failed; return@launch }
                    // Every store was committed. A fresh process reads them; Android starts the keyboard again itself.
                    app.startActivity(Intent.makeRestartActivityTask(ComponentName(app, MainActivity::class.java)))
                    Process.killProcess(Process.myPid())
                }
            }
            Action(stringResource(R.string.settings_import_cancel)) { pending = null }
        }
    }
    status?.let { Label(stringResource(it), muted = true, size = 14, lines = Int.MAX_VALUE) }
}
