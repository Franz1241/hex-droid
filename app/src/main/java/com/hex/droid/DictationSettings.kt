package com.hex.droid

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hex.droid.keyboard.KeyboardMicService
import com.hex.droid.keyboard.VoiceOnly
import com.hex.droid.speech.*
import com.hex.droid.typing.AdaptiveTouchStore
import com.hex.droid.typing.TypingPreferences
import com.hex.droid.words.WordsRows
import com.hex.droid.words.WordsStore

@Composable
internal fun DictationPage(speech: SpeechPreferences, typing: TypingPreferences, words: WordsStore, revision: Int, open: (Page) -> Unit) {
    val context = LocalContext.current
    val selectedLanguage = remember(revision) { speech.language }
    val automaticChoices = remember(revision, LocalConfiguration.current) { speech.automaticCandidates }
    val listening = selectedLanguage == null && automaticChoices.size > 1
    val style = remember(revision) { speech.style }
    val translate = remember(revision) { speech.translation }
    val translatable = remember(revision, LocalConfiguration.current) { speech.translatable }
    val clean = remember(revision) { speech.clean }
    val cleanAvailable = remember(revision, LocalConfiguration.current) { speech.canClean }
    val lowercase = remember(revision) { speech.lowercase }
    val endWithPeriod = remember(revision) { speech.endWithPeriod }
    val formatLists = remember(revision) { speech.formatLists }
    val spokenPunctuation = remember(revision) { speech.spokenPunctuation }
    val customVocabulary = remember(revision) { speech.customVocabulary }
    val imports = remember(revision) { words.imports }
    var vocabularyDraft by remember(imports) { mutableStateOf(speech.vocabularyTerms.joinToString("\n")) }
    val fastEnglish = remember(revision) { speech.fastEnglish }
    // Transcription › Cloud's provider while it is chosen, else null: the phone transcribes.
    val cloud = remember(revision) { if (speech.cloudOn) speech.cloudChoice else null }
    val pickModel = remember(revision) { speech.pickModel }
    // Pick the English model for this phone chose faster English dictation, and nobody turned it off since.
    val chosenForPhone = remember(revision) { pickModel && !speech.fastEnglishOffByHand && ModelChoiceStore(context).state.decided }
    val learnFixes = remember(revision) { speech.learnFixes }
    val fixStore = remember(context) { DictationFixStore(context) }
    val storedFixes = remember(revision) { fixStore.hasRecords() }
    val whisper = remember(revision) { speech.whisper }
    val english = ModelStore.english.state.collectAsState().value
    Section(R.string.recognition) {
        Entry(stringResource(R.string.transcription), cloud?.let { cloudName(it) + " · " + it.model }
            ?: stringResource(R.string.transcription_phone_detail),
            stringResource(if (cloud == null) R.string.transcription_phone else R.string.transcription_cloud_short),
            { open(Page.Transcription) })
        Rule()
        val size = ModelStore.english.megabytes
        val line = if (!fastEnglish || listening || cloud != null) null else if (chosenForPhone) when (english) {
            ModelStore.State.Ready -> stringResource(R.string.fast_english_chosen)
            ModelStore.State.WaitingForWifi -> stringResource(R.string.fast_english_chosen_waiting, size)
            is ModelStore.State.Loading -> stringResource(R.string.fast_english_chosen_loading, size, english.percent)
            is ModelStore.State.Retry -> stringResource(R.string.fast_english_chosen_problem, stringResource(modelProblem(english.problem)))
            ModelStore.State.Available -> null
        } else if (english == ModelStore.State.Ready) stringResource(R.string.fast_english_in_use) else null
        val memory = remember(context) { context.speechMemory()?.totalMem ?: 0L }
        val model = when (whisper.candidates(translate = false).first { it.offered(memory) }) {
            WhisperModel.Standard -> R.string.model_standard
            WhisperModel.High -> R.string.model_high
            WhisperModel.Maximum -> R.string.model_maximum
        }
        Entry(stringResource(R.string.model_title), line ?: stringResource(R.string.models_summary),
            stringResource(model), { open(Page.Models) })
        val npu = remember(revision, whisper) { Npu.settings(context, whisper) }
        if (npu != null) {
            Rule()
            val reason = Npu.explanation(whisper, npu)
            if (whisper.npuSuspended) {
                Entry(stringResource(R.string.dictation_npu), stringResource(R.string.npu_suspended), noteLines = Int.MAX_VALUE)
            } else {
                val automatic = remember(revision) { Npu.on(context) }
                val detail = if (automatic) reason ?: R.string.dictation_npu_detail else R.string.npu_off
                Toggle(stringResource(R.string.dictation_npu), stringResource(detail), automatic) { on ->
                    context.settingsAction { Npu.turn(it, whisper, on) }
                }
            }
        }
    }
    Card {
        val enabled = remember(revision) { speech.continueDictation }
        Toggle(stringResource(R.string.dictation_continue), stringResource(R.string.dictation_continue_detail), enabled) {
            speech.continueDictation = it
        }
        if (enabled) DictationNotificationAccess(inSettings = true)
    }
    Section(R.string.writing_style) {
        Entry(stringResource(R.string.settings_style), stringResource(R.string.style_summary),
            value = stringResource(style.label), action = { open(Page.Styles) })
        if (style != Style.Verbatim) {
            Rule()
            Toggle(stringResource(R.string.settings_clean),
                stringResource(if (cleanAvailable) R.string.settings_clean_detail else R.string.settings_clean_unavailable),
                clean && cleanAvailable, enabled = cleanAvailable) { speech.clean = it }
        }
        Rule()
        Toggle(stringResource(R.string.settings_translate), stringResource(when {
            !translatable -> R.string.settings_translate_needs_spanish
            listening -> R.string.settings_translate_heard
            else -> R.string.settings_translate_detail
        }), translate && translatable, enabled = translatable) { speech.translation = it }
    }
    Section(R.string.words_section) {
        Toggle(stringResource(R.string.learn_fixes), stringResource(R.string.learn_fixes_detail), learnFixes) {
            speech.learnFixes = it
        }
        if (learnFixes || storedFixes) {
            Rule()
            Entry(stringResource(R.string.learned_pairs), stringResource(R.string.learned_pairs_summary), action = { open(Page.Fixes) })
        }
        Rule(); Toggle(stringResource(R.string.dictation_vocabulary), stringResource(R.string.dictation_vocabulary_detail),
            customVocabulary) { speech.customVocabulary = it }
        if (customVocabulary) {
            val ink = colorResource(R.color.ink)
            BasicTextField(value = vocabularyDraft, onValueChange = {
                vocabularyDraft = it; speech.vocabularyTerms = it.split('\n'); words.edited()
            }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 14.dp),
                textStyle = TextStyle(color = ink, fontFamily = inter, fontSize = 16.sp),
                cursorBrush = SolidColor(ink), decorationBox = { field ->
                    Box { if (vocabularyDraft.isEmpty()) Label(stringResource(R.string.dictation_vocabulary_hint), muted = true); field() }
                })
        }
        WordsRows(speech, words, revision, customVocabulary, { open(Page.Replacements) }, { open(Page.WordsFile) })
    }
    RecentDictationRows(speech, revision, settings = true)
    Expandable(R.string.dictation_advanced) {
        Section(R.string.formatting) {
            Toggle(stringResource(R.string.dictation_lowercase), stringResource(R.string.dictation_lowercase_detail),
                lowercase) { speech.lowercase = it }
            if (style == Style.Verbatim) return@Section
            Rule(); Toggle(stringResource(R.string.dictation_format_lists), stringResource(R.string.dictation_format_lists_detail),
                formatLists) { speech.formatLists = it }
            Rule(); Toggle(stringResource(R.string.dictation_spoken_punctuation), stringResource(R.string.dictation_spoken_punctuation_detail),
                spokenPunctuation) { speech.spokenPunctuation = it }
            Rule(); Toggle(stringResource(R.string.dictation_end_with_period), stringResource(R.string.dictation_end_with_period_detail),
                endWithPeriod) { speech.endWithPeriod = it }
        }
        VoiceIntegrations(typing, revision, open)
    }
}

/** Ask in Hex, never over the editor that opened the keyboard. Android can block just this channel. */
@Composable
internal fun DictationNotificationAccess(inSettings: Boolean = false) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var available by remember { mutableStateOf(KeyboardMicService.available(context)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) available = KeyboardMicService.available(context)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    if (available) return
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        available = KeyboardMicService.available(context)
    }
    val allow = {
        val manager = context.getSystemService(NotificationManager::class.java)
        val setup = context.getSharedPreferences("setup", Context.MODE_PRIVATE)
        if (Build.VERSION.SDK_INT >= 33 && !manager.areNotificationsEnabled() &&
            !setup.getBoolean("askedNotifications", false)) {
            setup.edit().putBoolean("askedNotifications", true).apply()
            request.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            val settings = if (manager.areNotificationsEnabled())
                Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_CHANNEL_ID, KeyboardMicService.CHANNEL)
            else Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            context.startActivity(settings.putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        }
    }
    val row = @Composable {
        Entry(stringResource(R.string.dictation_notifications), stringResource(R.string.dictation_notifications_detail),
            action = allow)
    }
    if (inSettings) { Rule(); row() } else Card { row() }
}

@Composable
private fun VoiceIntegrations(typing: TypingPreferences, revision: Int, open: (Page) -> Unit) {
    val context = LocalContext.current
    val voiceOnly = remember(revision) { typing.voiceOnly }
    val voiceBarFromMenu = remember(revision) { typing.voiceBarFromMenu }
    val voiceBarFirst = remember(revision) { typing.voiceBarFirst }
    // Android owns these component switches.
    var quickDictation by remember { mutableStateOf(QuickDictation.enabled(context)) }
    var speechRequests by remember { mutableStateOf(SpeechRequests.enabled(context)) }
    var speechRecognizer by remember { mutableStateOf(SpeechRecognizerLab.enabled(context)) }
    Section(R.string.android_voice) {
        Toggle(stringResource(R.string.quick_dictation), stringResource(R.string.quick_dictation_detail),
            quickDictation) {
            QuickDictation.setEnabled(context, it); quickDictation = it
        }
        Rule()
        Toggle(stringResource(R.string.speech_recognizer), stringResource(R.string.speech_recognizer_detail),
            speechRecognizer) {
            SpeechRecognizerLab.setEnabled(context, it); speechRecognizer = it
        }
        Rule()
        Toggle(stringResource(R.string.speech_requests), stringResource(R.string.speech_requests_detail),
            speechRequests) {
            SpeechRequests.setEnabled(context, it); speechRequests = it
        }
    }
    Section(R.string.voice_modes) {
        Toggle(stringResource(R.string.voice_only_mode), stringResource(R.string.voice_only_detail),
            voiceOnly) {
            typing.voiceOnly = it; VoiceOnly.setEnabledFromSettings(context, it)
        }
        Rule()
        Toggle(stringResource(R.string.voice_bar_from_menu), stringResource(R.string.voice_bar_from_menu_detail),
            voiceBarFromMenu) { typing.voiceBarFromMenu = it }
        if (voiceBarFromMenu) {
            Rule()
            Toggle(stringResource(R.string.voice_bar_first), stringResource(R.string.voice_bar_first_detail),
                voiceBarFirst) { typing.voiceBarFirst = it }
        }
    }
    Section(R.string.hardware_keyboard) {
        HardwareKeyboardRows(typing, revision) { open(Page.HardwareShortcuts) }
    }
}

@Composable
internal fun ModelsPage(speech: SpeechPreferences, revision: Int) {
    val context = LocalContext.current
    val fastEnglish = remember(revision) { speech.fastEnglish }
    val pickModel = remember(revision) { speech.pickModel }
    val whisper = remember(revision) { speech.whisper }
    val english = ModelStore.english.state.collectAsState().value
    Card { SpeechModelRows(whisper) { speech.whisper = it } }
    Section(R.string.english_only) {
        val size = ModelStore.english.megabytes
        Toggle(stringResource(R.string.fast_english), stringResource(R.string.fast_english_detail, size),
            fastEnglish) {
            speech.fastEnglish = it
            // Off is the person's choice: Pick the English model for this phone never turns it
            // on again.
            speech.fastEnglishOffByHand = ModelChoice.offByHandWhenFasterEnglishTurned(it, speech.fastEnglishOffByHand)
            // Off stops a download under way and drops its partial file; a finished one stays
            // until Delete download.
            if (!it && english != ModelStore.State.Ready) context.settingsAction(ModelStore.english::delete)
        }
        if (fastEnglish) {
            Rule()
            // The download starts on this tap, with its size on the row, or by itself when Pick the
            // English model for this phone chose it. Like the first model's, it waits for Wi-Fi on a
            // network that charges for data, unless the person taps Use mobile data.
            when (english) {
                ModelStore.State.Available -> Entry(stringResource(R.string.fast_english_download, size), value = "",
                    action = { context.settingsAction(ModelStore.english::download) })
                ModelStore.State.WaitingForWifi -> Entry(stringResource(R.string.fast_english_waiting_wifi, size),
                    value = stringResource(R.string.model_use_mobile_data), action = { context.settingsAction(ModelStore.english::useMobileData) }, titleLines = 2)
                is ModelStore.State.Loading -> Entry(stringResource(R.string.fast_english_loading, size, english.percent))
                is ModelStore.State.Retry -> Entry(stringResource(modelProblem(english.problem)),
                    value = stringResource(R.string.model_try_again), action = { context.settingsAction(ModelStore.english::download) })
                ModelStore.State.Ready -> Entry(stringResource(R.string.fast_english_ready, size),
                    value = stringResource(R.string.fast_english_delete),
                    action = {
                        context.settingsAction(ModelStore.english::delete)
                        speech.fastEnglish = false
                        speech.fastEnglishOffByHand = ModelChoice.offByHandWhenFasterEnglishTurned(false, speech.fastEnglishOffByHand)
                    })
            }
        }
        Rule()
        // Pick the English model for this phone: off, nothing is measured or kept, and turning it
        // off deletes its numbers. A setting or download it already made stays, as an ordinary one.
        // On is a new request: an earlier by-hand off of faster English dictation no longer holds it.
        Toggle(stringResource(R.string.pick_model), stringResource(R.string.pick_model_detail, size),
            pickModel) {
            speech.fastEnglishOffByHand = ModelChoice.offByHandWhenLabTurned(it, speech.fastEnglishOffByHand)
            speech.pickModel = it
            if (!it) context.settingsAction { app -> ModelChoiceStore(app).clear() }
        }
    }
}

@Composable
internal fun FixesPage(speech: SpeechPreferences, typing: TypingPreferences, revision: Int) {
    val context = LocalContext.current
    val learnFixes = remember(revision) { speech.learnFixes }
    val fixStore = remember(context) { DictationFixStore(context) }
    val learnedFixes = remember(revision, learnFixes) { if (learnFixes) fixStore.learned() else emptyList() }
    val disabledFixes = remember(revision, learnFixes) { if (learnFixes) fixStore.disabled() else emptySet() }
    var forgetting by remember { mutableStateOf(false) }
    if (learnFixes) Card {
        if (learnedFixes.isEmpty()) {
            Label(stringResource(R.string.learn_fixes_empty), muted = true, size = 13,
                lines = Int.MAX_VALUE, mod = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
        } else learnedFixes.forEachIndexed { i, fix ->
            if (i != 0) Rule()
            Toggle(fix.heard + " → " + fix.meant,
                stringResource(R.string.learn_fixes_count, fix.count),
                fix.id !in disabledFixes) { on -> fixStore.disable(fix.id, !on) }
        }
    }
    // Deletion remains available even when learning stops.
    Card {
        if (forgetting) {
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
                .padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Label(stringResource(R.string.learn_fixes_delete_confirm), size = 14,
                    lines = 2, mod = Modifier.weight(1f))
                Action(stringResource(R.string.learn_fixes_cancel)) { forgetting = false }
                Action(stringResource(R.string.learn_fixes_delete_action)) {
                    fixStore.clear(); AdaptiveTouchStore.clear(context); typing.forgetFastTapsGain()
                    forgetting = false
                }
            }
        } else {
            Entry(stringResource(R.string.learn_fixes_delete), stringResource(R.string.delete_learning_summary), action = { forgetting = true })
        }
    }
}
