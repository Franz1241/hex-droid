package com.hex.droid

import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.hex.droid.diagnostics.DiagnosticsPage
import com.hex.droid.keyboard.KeyColor
import com.hex.droid.keyboard.ClipLifetime
import com.hex.droid.keyboard.ClipboardHistory
import com.hex.droid.keyboard.hexClip
import com.hex.droid.keyboard.HoldDelay
import com.hex.droid.keyboard.HoldSpace
import com.hex.droid.keyboard.KeyboardHeight
import com.hex.droid.speech.*
import com.hex.droid.typing.TypingPreferences
import com.hex.droid.words.WordReplacementsPage
import com.hex.droid.words.WordsFilePage
import com.hex.droid.words.WordsStore

/** A dictation style's name, in the app and the keyboard's menu. */
internal val Style.label get() = when (this) {
    Style.Polished -> R.string.style_polished
    Style.Casual -> R.string.style_casual
    Style.Notes -> R.string.style_notes
    Style.Verbatim -> R.string.style_verbatim
}

private val Style.summary get() = when (this) {
    Style.Polished -> R.string.style_polished_summary
    Style.Casual -> R.string.style_casual_summary
    Style.Notes -> R.string.style_notes_summary
    Style.Verbatim -> R.string.style_verbatim_summary
}

/** A keyboard height preset. */
internal val KeyboardHeight.label get() = when (this) {
    KeyboardHeight.ExtraShort -> R.string.keyboard_height_extra_short
    KeyboardHeight.Short -> R.string.keyboard_height_short
    KeyboardHeight.MidShort -> R.string.keyboard_height_mid_short
    KeyboardHeight.Normal -> R.string.keyboard_height_normal
    KeyboardHeight.MidTall -> R.string.keyboard_height_mid_tall
    KeyboardHeight.Tall -> R.string.keyboard_height_tall
    KeyboardHeight.ExtraTall -> R.string.keyboard_height_extra_tall
}

/** A Layout & keys › Hold delay step's name. */
internal val HoldDelay.label get() = when (this) {
    HoldDelay.VeryShort -> R.string.hold_delay_very_short
    HoldDelay.Short -> R.string.hold_delay_short
    HoldDelay.Default -> R.string.hold_delay_default
    HoldDelay.Long -> R.string.hold_delay_long
    HoldDelay.Custom -> R.string.hold_delay_custom
}

/** A Clipboard › Forget unpinned clips after choice's name. */
internal val ClipLifetime.label get() = when (this) {
    ClipLifetime.Never -> R.string.clip_lifetime_never
    ClipLifetime.Hour -> R.string.clip_lifetime_hour
    ClipLifetime.Day -> R.string.clip_lifetime_day
}

/** A Layout & keys › Hold space choice's name. */
internal val HoldSpace.label get() = when (this) {
    HoldSpace.Languages -> R.string.hold_space_languages
    HoldSpace.Cursor -> R.string.hold_space_cursor_choice
    HoldSpace.Dictation -> R.string.hold_space_dictation
}

/** A Layout & keys › Hold space choice's line under its name. */
private val HoldSpace.detail get() = when (this) {
    HoldSpace.Languages -> R.string.hold_space_languages_detail
    HoldSpace.Cursor -> R.string.hold_space_cursor_detail_choice
    HoldSpace.Dictation -> R.string.hold_space_dictation_detail
}

/** The same download problems on the speech model rows. */
internal fun modelProblem(problem: ModelStore.Problem) = when (problem) {
    ModelStore.Problem.Connection -> R.string.fast_english_no_connection
    ModelStore.Problem.Space -> R.string.fast_english_no_space
    ModelStore.Problem.Server -> R.string.fast_english_stopped
}

// Apply disk-backed actions in tap order, even when Back closes the page immediately.
private val settingsWork = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
internal fun enqueueSettingsAction(action: () -> Unit) {
    settingsWork.launch { action() }
}
internal fun Context.settingsAction(action: (Context) -> Unit) {
    val app = applicationContext
    enqueueSettingsAction { action(app) }
}

@Composable
internal fun HexSettings(setup: Setup, speech: SpeechPreferences, typing: TypingPreferences,
                         stores: List<SharedPreferences>,
                         phase: SpeechPhase, transcript: String, transcriptId: String?,
                         notice: String?, dictate: () -> Unit, cancel: () -> Unit, clear: () -> Unit, setupPage: (Int) -> Unit,
                         systemSettings: () -> Unit, startPage: Page?, leaveShortcut: () -> Unit) {
    var position by rememberSaveable {
        mutableStateOf(SettingsPosition(startPage ?: Page.Home, shortcut = startPage != null))
    }
    val page = position.page
    var licence by rememberSaveable { mutableStateOf("") }
    var practice by remember { mutableStateOf("") }
    val context = LocalContext.current
    // The activity and the IME write the same preferences.
    // Observe them even while trying the keyboard inside this page.
    var revision by remember { mutableIntStateOf(0) }
    DisposableEffect(stores) {
        val changed = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> revision++ }
        stores.forEach { it.registerOnSharedPreferenceChangeListener(changed) }
        onDispose { stores.forEach { it.unregisterOnSharedPreferenceChangeListener(changed) } }
    }
    val words = remember(context) { WordsStore(context) }
    val whisper = remember(revision) { speech.whisper }
    val style = remember(revision) { speech.style }
    val soundSet = remember(revision) { speech.soundSet }
    val height = remember(revision) { typing.height }
    val customHeight = remember(revision) { if (typing.customHeight) typing.customHeightPercent else null }
    val holdSpace = remember(revision) { typing.holdSpace }
    val holdDelay = remember(revision) { typing.holdDelay }
    val clipLifetime = remember(revision) { typing.clipLifetime }
    val keyColor = remember(revision) { typing.drawnKeyColor }
    val testOnHome = remember(revision) { typing.testKeyboardOnHome }
    val accentFirst = remember(revision) { typing.accentFirst }
    var copied by remember(transcript) { mutableStateOf(false) }
    // Only the contents belong to the page. Replacing the whole verticalScroll layer on navigation
    // can leave its previous frame on screen even though the new controls are already handling taps.
    val pages = rememberSaveableStateHolder()
    val scroll = rememberSaveable(page, saver = ScrollState.Saver) { ScrollState(position.offset) }
    val asset = when (page) {
        Page.Policy -> "privacy-policy.txt"
        Page.Licences -> "licenses/credits.txt"
        Page.Licence -> "licenses/$licence"
        else -> null
    }
    val document = if (asset != null) key(asset) { loadDocument(asset, page == Page.Licences) } else null
    // Measuring the short progress indicator mustn't clamp the credits list's saved offset to zero.
    val viewport = if (asset != null && document == null) rememberScrollState() else scroll
    fun open(next: Page) {
        if (phase != SpeechPhase.Idle) cancel()
        if (next == page.parent) pages.removeState(page.name)
        position = position.open(next, scroll.value)
    }
    fun back() = open(page.parent)
    // The toolbar arrow still goes up to the other settings. System Back returns to the caller.
    BackHandler(page != Page.Home) { if (position.shortcut) leaveShortcut() else back() }

    Box(Modifier.fillMaxSize().background(colorResource(R.color.page)).safeDrawingPadding(),
        contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().verticalScroll(viewport)
            .padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            pages.SaveableStateProvider(page.name) {
                Column {
                    Row(Modifier.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (page == Page.Home) Image(painterResource(R.drawable.hex_mark), null, Modifier.size(27.dp),
                            colorFilter = ColorFilter.tint(colorResource(R.color.ink)))
                        else Box(Modifier.size(44.dp).clickable(role = Role.Button) { back() },
                            contentAlignment = Alignment.CenterStart) {
                            Image(painterResource(R.drawable.ic_back), stringResource(R.string.back), Modifier.size(24.dp),
                                colorFilter = ColorFilter.tint(colorResource(R.color.ink)))
                        }
                        if (page == Page.Home) Spacer(Modifier.width(10.dp))
                        Label(if (page == Page.Licence) licence else stringResource(page.title),
                            size = 26, weight = FontWeight.SemiBold, lines = Int.MAX_VALUE,
                            mod = Modifier.semantics { heading() })
                    }
                    if (page == Page.Home) {
                        val model = ModelStore.whisper(whisper).state.collectAsState().value
                        val steps = listOf(setup.mic, setup.chosen).count { !it }
                        val status = when {
                            steps > 0 -> pluralStringResource(R.plurals.home_finish_setup, steps, steps)
                            // The selected download may still be running when the person leaves setup or Dictation.
                            model is ModelStore.State.Loading -> stringResource(R.string.home_ready_downloading, model.percent)
                            else -> stringResource(R.string.home_ready)
                        }
                        Row((if (steps > 0) Modifier.clickable(role = Role.Button) { setupPage(1) } else Modifier)
                            .heightIn(min = if (steps > 0) 44.dp else 26.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (steps == 0) Image(painterResource(R.drawable.ic_check), null, Modifier.size(16.dp),
                                colorFilter = ColorFilter.tint(colorResource(R.color.quiet)))
                            Spacer(Modifier.width(4.dp)); Label(status, muted = true, size = 14)
                            if (steps > 0) Label("  ›", muted = true)
                        }
                    }
                }
                when (page) {
                    Page.Home -> {
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(colorResource(R.color.ink))
                            .height(52.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f).fillMaxHeight().clickable(phase != SpeechPhase.Transcribing, role = Role.Button) { dictate() },
                                contentAlignment = Alignment.Center) {
                                Label(stringResource(when (phase) {
                                    SpeechPhase.Idle -> R.string.home_dictate
                                    SpeechPhase.Transcribing -> R.string.home_transcribing
                                    else -> R.string.home_finish
                                }), inverted = true, weight = FontWeight.SemiBold)
                            }
                            if (phase != SpeechPhase.Idle) Box(Modifier.fillMaxHeight().width(68.dp).clickable(role = Role.Button) { cancel() },
                                contentAlignment = Alignment.Center) { Label(stringResource(R.string.home_cancel), inverted = true, size = 14) }
                        }
                        if (transcript.isNotEmpty()) Card {
                            SelectionContainer { Label(transcript, mod = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp), lines = Int.MAX_VALUE) }
                            // iPhone Hex's Copy and Clear. Android 13 and later show their own copied preview.
                            Row(Modifier.padding(horizontal = 4.dp)) {
                                Action(stringResource(if (copied) R.string.home_copied else R.string.home_copy)) {
                                    context.getSystemService(ClipboardManager::class.java)
                                        ?.setPrimaryClip(hexClip(context.getString(R.string.app_name), transcript))
                                    RecentDictations.delivered(context, listOfNotNull(transcriptId), Delivery.Copied)
                                    copied = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                                }
                                Action(stringResource(R.string.home_clear), clear)
                            }
                        }
                        if (notice != null) Label(notice, muted = true, size = 14, lines = 3)
                        if (setup.ready && phase == SpeechPhase.Idle && remember(revision) { speech.continueDictation })
                            DictationNotificationAccess()
                        RecentDictationRows(speech, revision, settings = false)
                        if (testOnHome) PracticeCard(practice) { practice = it }
                        Card {
                            Page.destinations.forEachIndexed { i, dest ->
                                if (i != 0) Rule()
                                Entry(stringResource(dest.title), stringResource(checkNotNull(dest.summary)), action = { open(dest) })
                            }
                        }
                        Card {
                            Entry(stringResource(R.string.home_keyboard_settings), stringResource(R.string.android_settings_summary),
                                value = "↗", action = systemSettings)
                            Rule()
                            Entry(stringResource(R.string.home_run_setup), stringResource(R.string.setup_summary), action = { setupPage(1) })
                        }
                    }
                    Page.Languages, Page.Language, Page.LanguagesInUse, Page.Layout ->
                        LanguageSettings(page, speech, typing, revision, ::open)
                    Page.Learned -> LearnedPage(typing, revision)
                    Page.Typing -> TypingPage(typing, revision, ::open) {
                        if (!testOnHome) PracticeCard(practice) { practice = it }
                    }
                    Page.Keys -> KeysPage(typing, revision, ::open)
                    Page.Sound -> SoundPage(typing, speech, revision, ::open)
                    Page.Clipboard -> ClipboardSettingsPage(typing, revision, ::open)
                    Page.Dictation -> DictationPage(speech, typing, words, revision, ::open)
                    Page.Fixes -> FixesPage(speech, typing, revision)
                    Page.Models -> ModelsPage(speech, revision)
                    Page.Privacy -> PrivacyPage(speech, typing, revision, ::open)
                    Page.Diagnostics -> if (BuildConfig.DIAGNOSTICS) DiagnosticsPage()
                    Page.Replacements -> WordReplacementsPage(speech, words, revision)
                    Page.WordsFile -> WordsFilePage(speech, words, revision)
                    Page.Transcription -> TranscriptionPage(speech, revision)
                    Page.Height -> {
                        Card { CustomHeightRows(typing, revision) }
                        Card {
                            KeyboardHeight.entries.forEachIndexed { i, it ->
                                if (i != 0) Rule()
                                val ticked = if (customHeight != null) it.percent == customHeight else it == height
                                Entry(stringResource(it.label), stringResource(R.string.custom_height_percent, it.percent),
                                    value = if (ticked) "✓" else "", action = {
                                        typing.height = it
                                        if (customHeight != null) typing.customHeightPercent = it.percent
                                        back()
                                    })
                            }
                        }
                    }
                    Page.LetterHolds -> Card {
                        Entry(stringResource(R.string.hold_accent_first), stringResource(R.string.hold_accent_summary), value = if (accentFirst) "✓" else "",
                            action = { typing.accentFirst = true; back() }, titleLines = 2)
                        Rule(); Entry(stringResource(R.string.hold_symbol_first), stringResource(R.string.hold_symbol_summary), value = if (accentFirst) "" else "✓",
                            action = { typing.accentFirst = false; back() }, titleLines = 2)
                    }
                    Page.ClipLifetimes -> Card {
                        ClipLifetime.entries.forEachIndexed { i, it ->
                            if (i != 0) Rule()
                            Entry(stringResource(it.label), value = if (it == clipLifetime) "✓" else "", action = {
                                // What is older than the new choice goes now, whether or not the keyboard is running.
                                typing.clipLifetime = it; ClipboardHistory.purge(context); back()
                            })
                        }
                    }
                    Page.KeyColors -> Card {
                        KeyColor.entries.forEachIndexed { i, it ->
                            if (i != 0) Rule()
                            Entry(stringResource(it.label), value = if (it == keyColor) "✓" else "", action = {
                                typing.keyColor = it
                                typing.keyColors = it != KeyColor.Automatic
                                back()
                            })
                        }
                    }
                    Page.HoldDelays -> HoldDelayPage(typing, revision, holdDelay) { back() }
                    Page.Holds -> Card {
                        HoldSpace.entries.forEachIndexed { i, it ->
                            if (i != 0) Rule()
                            Entry(stringResource(it.label), stringResource(it.detail),
                                value = if (it == holdSpace) "✓" else "", action = { typing.holdSpace = it; back() })
                        }
                    }
                    Page.Sounds -> SoundSetPage(soundSet) { speech.soundSet = it }
                    Page.HardwareShortcuts -> HardwareShortcutPage(typing, revision) { back() }
                    Page.Styles -> Card {
                        Style.entries.forEachIndexed { i, it ->
                            if (i != 0) Rule()
                            Entry(stringResource(it.label), stringResource(it.summary), value = if (it == style) "✓" else "", action = { speech.style = it; back() })
                        }
                    }
                    Page.Policy, Page.Licences, Page.Licence -> {
                        if (document == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                        else DocumentPage(document) { licence = it; open(Page.Licence) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PrivacyPage(speech: SpeechPreferences, typing: TypingPreferences, revision: Int, open: (Page) -> Unit) {
    val cloud = remember(revision) { if (speech.cloudOn) speech.cloudChoice else null }
    Row(verticalAlignment = Alignment.Top) {
        Image(painterResource(R.drawable.ic_lock), null, Modifier.padding(top = 3.dp).size(15.dp), colorFilter = ColorFilter.tint(colorResource(R.color.ink)))
        Spacer(Modifier.width(8.dp)); Label(
            if (cloud == null) stringResource(R.string.settings_privacy_line) else stringResource(R.string.settings_privacy_line_cloud, cloudName(cloud)),
            weight = FontWeight.Medium, lines = Int.MAX_VALUE)
    }
    Label(stringResource(R.string.settings_privacy_detail), muted = true, size = 14, lines = Int.MAX_VALUE)
    Label(stringResource(R.string.recent_dictations), size = 16, weight = FontWeight.Medium)
    Label(stringResource(R.string.recent_dictations_privacy), muted = true, size = 14, lines = Int.MAX_VALUE)
    if (cloud != null) Label(stringResource(R.string.settings_privacy_cloud), muted = true, size = 14, lines = Int.MAX_VALUE)
    Section(R.string.settings_privacy) {
        Toggle(stringResource(R.string.password_manager_suggestions), stringResource(R.string.password_manager_suggestions_detail),
            remember(revision) { typing.passwordManagerSuggestions }) { typing.passwordManagerSuggestions = it }
        Rule()
        Entry(stringResource(R.string.settings_privacy_policy), stringResource(R.string.policy_summary), action = { open(Page.Policy) })
    }
    Section(stringResource(R.string.about_hex) + " · " + BuildConfig.VERSION_NAME) {
        Entry(stringResource(R.string.settings_licences), stringResource(R.string.licences_summary), action = { open(Page.Licences) })
        if (BuildConfig.DIAGNOSTICS) {
            Rule()
            Entry(stringResource(R.string.diagnostics), stringResource(R.string.diagnostics_detail), action = { open(Page.Diagnostics) })
        }
    }
    SettingsBackupRows()
    Expandable(R.string.privacy_advanced) {
        if (cloud == null) Label(stringResource(R.string.settings_privacy_cloud), muted = true, size = 14, lines = Int.MAX_VALUE)
        Card {
            Entry(stringResource(R.string.clipboard_history), stringResource(R.string.settings_privacy_clipboard))
            Rule()
            listOf(R.string.learn_fixes to R.string.settings_privacy_data_fixes,
                R.string.adaptive_touch to R.string.settings_privacy_data_touch,
                R.string.fast_taps to R.string.settings_privacy_data_fast_taps,
                R.string.pick_model to R.string.settings_privacy_data_model,
                R.string.imported_words to R.string.settings_privacy_data_words,
                R.string.learn_words to R.string.settings_privacy_data_learned).forEachIndexed { i, (name, keeps) ->
                if (i != 0) Rule()
                Entry(stringResource(name), stringResource(keeps), titleLines = Int.MAX_VALUE, noteLines = Int.MAX_VALUE)
            }
        }
        Label(stringResource(R.string.settings_privacy_speech_requests), muted = true, size = 14, lines = Int.MAX_VALUE)
        Label(stringResource(R.string.settings_privacy_speech_recognizer), muted = true, size = 14, lines = Int.MAX_VALUE)
    }
}

@Composable internal fun Label(text: String, size: Int = 16, weight: FontWeight = FontWeight.Normal,
                              muted: Boolean = false, inverted: Boolean = false, lines: Int = 1, mod: Modifier = Modifier) {
    BasicText(text, mod, style = TextStyle(fontFamily = inter, fontWeight = weight, fontSize = size.sp,
        lineHeight = (size + 5).sp, color = colorResource(if (inverted) R.color.page else if (muted) R.color.quiet else R.color.ink)),
        maxLines = lines, overflow = TextOverflow.Ellipsis)
}

private data class SettingsDocument(val paragraphs: List<SettingsParagraph>, val files: List<String>)
@Composable private fun loadDocument(asset: String, credits: Boolean): SettingsDocument? {
    val assets = LocalContext.current.assets
    return produceState<SettingsDocument?>(null, asset) {
        value = withContext(Dispatchers.IO) {
            val text = assets.open(asset).bufferedReader().use { it.readText() }
            val files = if (credits) assets.list("licenses").orEmpty().filter { it != "credits.txt" }.sorted() else emptyList()
            SettingsDocument(settingsParagraphs(text), files)
        }
    }.value
}

@Composable private fun DocumentPage(document: SettingsDocument, open: (String) -> Unit) {
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            for ((title, body) in document.paragraphs) {
                if (title != null) Column {
                    Label(title, size = 15, weight = FontWeight.SemiBold)
                    Label(body, size = 14, lines = Int.MAX_VALUE)
                } else Label(body, size = 14, lines = Int.MAX_VALUE)
            }
        }
    }
    if (document.files.isNotEmpty()) Card {
        document.files.forEachIndexed { i, file ->
            if (i != 0) Rule()
            Entry(file, action = { open(file) })
        }
    }
}

/** Plain text as paragraphs: hard-wrapped lines joined so they wrap to the screen, and a short first line
 * with no closing punctuation (the policy's section names) set as a heading. */
internal data class SettingsParagraph(val title: String?, val body: String)
internal fun settingsParagraphs(text: String) = buildList {
    for (block in text.trim().split(Regex("\\n\\s*\\n"))) {
        val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) continue
        val titled = lines.size > 1 && lines[0].length <= 40 && lines[0].last() !in ".,:;!?)"
        add(if (titled) SettingsParagraph(lines.first(), reflow(lines.drop(1))) else SettingsParagraph(null, reflow(lines)))
    }
}
/** Joins a line to the next unless it ends a sentence or a list entry, or ends with an address. */
private fun reflow(lines: List<String>) = buildString {
    for ((i, line) in lines.withIndex()) {
        append(line)
        if (i == lines.lastIndex) break
        val ends = line.last() in ".:;!?)" || line.substringAfterLast(' ').startsWith("http")
        append(if (ends) "\n" else " ")
    }
}
@Composable internal fun Action(text: String, onClick: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center) { Label(text, weight = FontWeight.Medium, size = 15) }
}
@Composable internal fun Card(mod: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(mod.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(colorResource(R.color.sheet)), content = content)
}
@Composable internal fun Rule() {
    Spacer(Modifier.fillMaxWidth().padding(start = 16.dp).height(1.dp).background(colorResource(R.color.rule)))
}
@Composable private fun RowScope.RowTitle(title: String, note: String?, noteLines: Int = Int.MAX_VALUE, titleLines: Int = Int.MAX_VALUE) {
    Column(Modifier.weight(1f)) {
        Label(title, weight = FontWeight.Medium, lines = titleLines)
        if (note != null) Label(note, size = 13, muted = true, lines = noteLines)
    }
}
@Composable internal fun Entry(title: String, note: String? = null, value: String = "›", action: (() -> Unit)? = null,
                               titleLines: Int = Int.MAX_VALUE, noteLines: Int = Int.MAX_VALUE, mod: Modifier = Modifier) {
    val click = if (action != null) Modifier.clickable(role = Role.Button, onClick = action) else Modifier
    Row(mod.fillMaxWidth().then(click).heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        RowTitle(title, note, noteLines, titleLines)
        if (action != null && value.isNotEmpty()) Label(value, muted = true, size = if (value == "›") 22 else 15,
            lines = Int.MAX_VALUE, mod = Modifier.widthIn(max = 144.dp))
    }
}
@Composable internal fun Toggle(title: String, note: String?, on: Boolean, enabled: Boolean = true, noteLines: Int = Int.MAX_VALUE,
                                change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = change)
        .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        RowTitle(title, note, noteLines)
        Box(Modifier.size(38.dp, 23.dp).background(colorResource(if (on) R.color.ink else R.color.modifier), RoundedCornerShape(50))
            .padding(3.dp), contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart) {
            Spacer(Modifier.size(17.dp).background(colorResource(if (on) R.color.page else R.color.key), RoundedCornerShape(50)))
        }
    }
}

/** The temporary practice field appears on Typing or Home. */
@Composable
private fun PracticeCard(practice: String, change: (String) -> Unit) {
    val ink = colorResource(R.color.ink)
    Card {
        BasicTextField(value = practice, onValueChange = change, maxLines = 4,
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            textStyle = TextStyle(color = ink, fontFamily = inter, fontSize = 16.sp),
            cursorBrush = SolidColor(ink), decorationBox = { field ->
                Box { if (practice.isEmpty()) Label(stringResource(R.string.settings_test_keyboard), muted = true); field() }
            })
    }
}
