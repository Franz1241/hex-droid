package com.hex.droid

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hex.droid.speech.ModelStore
import com.hex.droid.speech.Npu
import com.hex.droid.speech.SpeechModel
import com.hex.droid.speech.WhisperModel
import com.hex.droid.speech.npuSuspended
import com.hex.droid.speech.speechMemory

/** Choosing a model and downloading it are separate taps. Installed alternatives remain available as fallbacks. */
@Composable
internal fun SpeechModelRows(preferred: WhisperModel, choose: (WhisperModel) -> Unit) {
    val context = LocalContext.current
    val total = remember(context) { context.speechMemory()?.totalMem ?: 0L }
    val selected = preferred.candidates(translate = false).first { it.offered(total) }
    // Mention Turbo acceleration only after an NPU dictation has succeeded here.
    val npu = remember(context) { if (Npu.on(context)) Npu.settings(context, WhisperModel.High)?.takeIf { it.worked && it.refusal == null } else null }
    Entry(stringResource(R.string.model_title), stringResource(R.string.model_fallback), noteLines = Int.MAX_VALUE)
    Column(Modifier.selectableGroup()) {
        for (model in WhisperModel.entries) {
            if (!model.offered(total)) continue
            val store = ModelStore.whisper(model)
            val state = store.state.collectAsState().value
            val (title, detail) = when (model) {
                WhisperModel.Standard -> R.string.model_standard to R.string.model_standard_detail
                WhisperModel.High -> R.string.model_high to
                    if (npu?.usable(model) == true) R.string.model_high_detail_npu else R.string.model_high_detail
                WhisperModel.Maximum -> R.string.model_maximum to R.string.model_maximum_detail
            }
            Rule()
            Row(Modifier.fillMaxWidth().selectable(selected == model, role = Role.RadioButton) { choose(model) }
                .padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Label(stringResource(title), weight = FontWeight.Medium, lines = 2)
                    Label(stringResource(detail, store.megabytes), size = 13, muted = true, lines = Int.MAX_VALUE)
                    if (model.npuSuspended) Label(stringResource(R.string.npu_suspended), size = 13, muted = true, lines = Int.MAX_VALUE)
                }
                if (selected == model) Label("✓", mod = Modifier.padding(start = 8.dp))
            }
            val size = store.megabytes
            when (state) {
                ModelStore.State.Available -> if (selected == model)
                    Entry(stringResource(R.string.fast_english_download, size), action = { context.settingsAction(store::download) })
                ModelStore.State.Ready -> Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Label(stringResource(R.string.fast_english_ready, size), size = 13, muted = true, lines = 2, mod = Modifier.weight(1f))
                    Action(stringResource(R.string.fast_english_delete)) {
                        context.settingsAction { store.delete(it); SpeechModel.releaseSoon() }
                    }
                }
                ModelStore.State.WaitingForWifi -> Entry(stringResource(R.string.fast_english_waiting_wifi, size),
                    value = stringResource(R.string.model_use_mobile_data), action = { context.settingsAction(store::useMobileData) }, titleLines = 3)
                is ModelStore.State.Retry -> Entry(stringResource(modelProblem(state.problem)),
                    value = stringResource(R.string.model_try_again), action = { context.settingsAction(store::download) }, titleLines = 2)
                is ModelStore.State.Loading -> Entry(stringResource(R.string.fast_english_loading, size, state.percent), titleLines = 2)
            }
            if (state is ModelStore.State.Loading || state == ModelStore.State.WaitingForWifi || state is ModelStore.State.Retry)
                Entry(stringResource(R.string.fast_english_delete), value = "", action = { context.settingsAction(store::delete) })
        }
    }
}
