package com.hex.droid

import android.Manifest
import android.app.ActivityManager
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.StrictMode
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.hex.droid.keyboard.ClipboardHistory
import com.hex.droid.keyboard.speechNote
import com.hex.droid.speech.*
import com.hex.droid.typing.AdaptiveTouchStore
import com.hex.droid.typing.TypingPreferences

internal data class Setup(val mic: Boolean = false, val enabled: Boolean = false, val chosen: Boolean = false,
                         val micNeedsSettings: Boolean = false) {
    val ready get() = mic && enabled && chosen
    /** Setup's one button: the next step Android needs a person for, in order, so a step already done is skipped. */
    val next get() = when {
        !mic -> if (micNeedsSettings) Next.MicrophoneSettings else Next.Microphone
        !enabled -> Next.Keyboard
        !chosen -> Next.Choose
        else -> Next.Try
    }
}
internal enum class Next(val label: Int) {
    Microphone(R.string.setup_next_microphone), MicrophoneSettings(R.string.setup_next_settings),
    Keyboard(R.string.setup_next_keyboard), Choose(R.string.setup_next_choose), Try(R.string.setup_next_try)
}

class MainActivity : ComponentActivity() {
    companion object {
        /** The keyboard’s Settings tool opens Typing using the original [PAGE_KEYBOARD] shortcut. */
        const val EXTRA_PAGE = "com.hex.droid.extra.page"
        const val PAGE_KEYBOARD = "keyboard"
        /** The keyboard's "Speed test done" line opens Privacy & about › Diagnostics. */
        const val PAGE_DIAGNOSTICS = "diagnostics"
    }
    private val prefs by lazy { getSharedPreferences("setup", MODE_PRIVATE) }
    private val imm by lazy { getSystemService(InputMethodManager::class.java) }
    private var setup by mutableStateOf(Setup())
    private var page by mutableIntStateOf(0)
    private var startPage: Page? = null
    private var launch by mutableIntStateOf(0)
    private val speech by lazy { SpeechPreferences(this) }
    private val typing by lazy { TypingPreferences(this) }
    private var phase by mutableStateOf(SpeechPhase.Idle)
    private var transcript by mutableStateOf("")
    private var transcriptId: String? = null
    private var notice by mutableStateOf<String?>(null)
    /** Enable was tapped: back from Android's keyboard list with Hex on, the keyboard picker opens by itself. Kept in
     * preferences, so it still does when Android ended Hex's process while its list was open. */
    private var enabling: Boolean
        get() = prefs.getBoolean("enabling", false)
        set(value) { prefs.edit().putBoolean("enabling", value).apply() }
    private lateinit var capture: MicCapture
    private val changed = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = refresh()
    }
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Updates can leave cards from the old standard launch mode. Only retire other Hex settings tasks.
        val currentTask = taskId
        val settings = componentName
        lifecycleScope.launch(Dispatchers.IO) {
            val tasks = runCatching { getSystemService(ActivityManager::class.java).appTasks }.getOrNull().orEmpty()
            for (task in tasks) runCatching {
                val info = task.taskInfo
                if (info.taskId != currentTask && info.baseIntent.component == settings &&
                    (info.numActivities == 0 || info.topActivity == settings)) task.finishAndRemoveTask()
            }
        }
        var stores by mutableStateOf<List<SharedPreferences>?>(null)
        lifecycleScope.launch {
            // The first getter can wait for the XML load. Warm all observed stores before composing rows.
            val loaded = withContext(Dispatchers.IO) {
                listOf("speech", "typing", AdaptiveTouchStore.FILE, ModelChoiceStore.FILE, "npu")
                    .map { getSharedPreferences(it, MODE_PRIVATE) }.onEach { it.contains("") }
            }
            if (!typing.clipboardHistory) ClipboardHistory.deleteAll(applicationContext)
            stores = loaded
        }
        capture = MicCapture(applicationContext, ChosenSpeech(applicationContext), DictationPlace.Home,
            // Leaving Home cancels, so the screen mustn't sleep mid-dictation.
            update = { next, reason -> phase = next; notice = speechNote(reason); window.keepAwake(next) },
            meter = {}, insert = { text, _, options, _, history ->
                transcriptId = RecentDictations.remember(this, history, text, options, Delivery.Home)
                transcript = text
            })
        // Setup is page 1 and its try page 2 (page 0, the welcome before them, is now part of page 1); Home is 3.
        page = prefs.getInt("page", 1).coerceIn(1, 3)
        launch = savedInstanceState?.getInt("launch") ?: 0
        if (savedInstanceState == null) handleShortcut(intent)
        else page = savedInstanceState.getInt("setupPage", page)
        // Debug builds only: am start --es cpu_capacity 300,300,1024,1024 (right after a force-stop, before any dictation)
        // rates the cores as given, so an emulator, which the kernel doesn't rate, keeps dictation's threads pinned.
        if (BuildConfig.DEBUG) intent.getStringExtra("cpu_capacity")?.let { given ->
            SpeechModel.capacityOverride = given.split(',').map { it.trim().toIntOrNull() }
        }
        for (name in listOf(Settings.Secure.DEFAULT_INPUT_METHOD, Settings.Secure.ENABLED_INPUT_METHODS))
            contentResolver.registerContentObserver(Settings.Secure.getUriFor(name), false, changed)
        refresh()
        WhisperModel.entries.forEach { ModelStore.whisper(it).refresh(this) }
        ModelStore.english.refresh(this)
        setContent {
            HexTheme {
                val loaded = stores
                if (loaded == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    return@HexTheme
                }
                BackHandler(page == 2) { go(1) }
                BackHandler(page == 1 && setup.ready) { go(3) }
                if (page == 3) key(launch) {
                    HexSettings(setup, speech, typing, loaded,
                        phase, transcript, transcriptId, notice, ::dictate, { capture.cancel(sound = true) }, { transcript = "" }, { go(it) },
                        { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }, startPage,
                        leaveShortcut = { moveTaskToBack(true); startPage = null; launch++ })
                } else SetupScreen(page, setup, ::go, ::askForMic,
                    enable = { enabling = true; startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) },
                    choose = { imm.showInputMethodPicker() }, model = ModelStore.small.state.collectAsState().value,
                    download = ::downloadModel, rowAction = ::modelRowAction,
                    language = remember(LocalConfiguration.current) { speech.phoneLanguage })
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("launch", launch)
        outState.putInt("setupPage", page)
        super.onSaveInstanceState(outState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShortcut(intent)
    }

    private fun handleShortcut(intent: Intent) {
        val shortcut = SettingsShortcut.resolve(intent.getStringExtra(EXTRA_PAGE), intent.flags, BuildConfig.DIAGNOSTICS)
        intent.removeExtra(EXTRA_PAGE)
        if (shortcut == null) return
        if (phase != SpeechPhase.Idle) capture.cancel()
        page = 3
        startPage = shortcut.page
        launch++ // Reset navigation even if the same shortcut was used twice.
    }

    private fun dictate() {
        when (phase) {
            SpeechPhase.Idle -> if (setup.mic) {
                transcript = ""; capture.start(speech.options(null))
            } else askForMic()
            SpeechPhase.Opening, SpeechPhase.Listening -> capture.finish()
            SpeechPhase.Transcribing -> Unit
        }
    }
    /** The speech model's download, from setup's first tap: it waits for Wi-Fi on mobile data (ModelStore). */
    private fun downloadModel() = settingsAction(ModelStore.small::download)
    /** The speech model row's action: Download or Try again, or, while it waits for Wi-Fi, the download on mobile data. */
    private fun modelRowAction() {
        if (ModelStore.small.state.value == ModelStore.State.WaitingForWifi) settingsAction(ModelStore.small::useMobileData)
        else downloadModel()
    }
    private fun go(target: Int) {
        startPage = null
        val next = target.coerceIn(1, 3)
        if (page == 3 && next != 3) { capture.cancel(); transcript = "" }
        page = next
        prefs.edit().putInt("page", next).apply()
    }
    private fun refresh() {
        val id = imm.enabledInputMethodList.firstOrNull { it.packageName == packageName }?.id
        val selected = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        val granted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (granted && prefs.getBoolean("asked", false)) prefs.edit().remove("asked").apply()
        setup = Setup(granted, id != null, id != null && id == selected,
            prefs.getBoolean("asked", false) && !granted && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO))
    }

    private fun askForMic() {
        if (setup.micNeedsSettings) startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + packageName)))
        else {
            prefs.edit().putBoolean("asked", true).apply()
            permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    override fun onResume() {
        super.onResume(); refresh()
        RecentDictations.refresh(this)
        // Dictation › Speech model › Pick the English model for this phone acts here, on a Hex screen, never from the keyboard.
        settingsAction { ModelChoiceStore(it).opened() }
    }

    // Another Hex activity and the keyboard can share this thread, even on different displays.
    private var previousPolicy: StrictMode.ThreadPolicy? = null
    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        if (!BuildConfig.DEBUG) return
        if (isTopResumedActivity && previousPolicy == null) {
            previousPolicy = StrictMode.getThreadPolicy()
            StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder()
                .detectDiskReads().detectDiskWrites().detectNetwork().detectCustomSlowCalls()
                .penaltyListener(mainExecutor) { violation ->
                    // Check composition and UI callbacks, not unrelated IME or platform lifecycle work.
                    val trace = violation.stackTrace
                    if (trace.none { it.className.startsWith("androidx.compose.") }) return@penaltyListener
                    val frame = trace.firstOrNull { it.className.startsWith("com.hex.droid.") }
                    if (frame != null) android.util.Log.w("HexSettings", "${violation.javaClass.simpleName} at $frame")
                }.build())
        } else if (!isTopResumedActivity) {
            previousPolicy?.let { StrictMode.setThreadPolicy(it) }
            previousPolicy = null
        }
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        refresh()
        // Android asks for two steps (turn Hex on, then pick it); this saves the second tap. Android only shows
        // the picker to the window it already treats as focused, which it learns just after this call.
        if (enabling && page == 1) {
            enabling = false
            if (setup.enabled && !setup.chosen) window.decorView.postDelayed({
                if (hasWindowFocus() && page == 1 && !setup.chosen) imm.showInputMethodPicker()
            }, 300)
        }
    }
    override fun onPause() { capture.cancel(); super.onPause() }
    override fun onDestroy() { capture.close(); contentResolver.unregisterContentObserver(changed); super.onDestroy() }
}

@Composable
internal fun HexTheme(content: @Composable () -> Unit) {
    val ink = colorResource(R.color.ink)
    val page = colorResource(R.color.page)
    val scheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(typography = hexTypography, colorScheme = scheme.copy(primary = ink, onPrimary = page, surface = page,
        background = page, onSurface = ink, onBackground = ink, onSurfaceVariant = colorResource(R.color.quiet),
        surfaceVariant = colorResource(R.color.sheet), outline = colorResource(R.color.rule)), content = content)
}

@Composable
private fun SetupScreen(page: Int, setup: Setup, go: (Int) -> Unit, ask: () -> Unit, enable: () -> Unit, choose: () -> Unit,
                        model: ModelStore.State, download: () -> Unit, rowAction: () -> Unit,
                        language: PhoneLanguage) {
    val colors = MaterialTheme.colorScheme
    var text by remember(page) { mutableStateOf("") }
    val keyboard = LocalSoftwareKeyboardController.current
    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().fillMaxHeight().padding(horizontal = 24.dp)) {
                Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (page == 2) IconButton(onClick = { go(1) }) {
                        Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back), Modifier.size(22.dp))
                    } else {
                        Icon(painterResource(R.drawable.hex_mark), null, Modifier.size(24.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    }
                }
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                    if (page == 2) Practice(text, { text = it }, setup, choose, model)
                    else {
                        // Moves on by itself once the last step is done here, as iPhone Hex's setup does
                        // (not when Back returns to a page that was already done).
                        var wasReady by remember { mutableStateOf(setup.ready) }
                        LaunchedEffect(setup.ready) {
                            if (setup.ready && !wasReady) { delay(800); go(2) }
                            wasReady = setup.ready
                        }
                        Spacer(Modifier.height(20.dp))
                        OnDevice()
                        Spacer(Modifier.height(14.dp))
                        Heading(stringResource(R.string.setup_welcome_title))
                        Spacer(Modifier.height(24.dp))
                        Column(Modifier.fillMaxWidth().background(colors.surfaceVariant, RoundedCornerShape(16.dp))
                            .padding(horizontal = 16.dp)) {
                            SetupRow(stringResource(R.string.setup_microphone), stringResource(
                                if (setup.micNeedsSettings) R.string.setup_microphone_blocked else R.string.setup_microphone_note), setup.mic)
                            HorizontalDivider(color = colors.outline)
                            SetupRow(stringResource(R.string.setup_keyboard), stringResource(when {
                                setup.chosen -> R.string.setup_keyboard_chosen
                                setup.enabled -> R.string.setup_keyboard_enabled
                                else -> R.string.setup_keyboard_off
                            }), setup.chosen)
                            HorizontalDivider(color = colors.outline)
                            ModelRow(model, rowAction)
                            HorizontalDivider(color = colors.outline)
                            SetupRow(stringResource(R.string.setup_language), languageNote(language), false)
                        }
                        // Said before Android's own warning, which every keyboard gets, so it isn't a surprise.
                        if (setup.next == Next.Keyboard) Detail(stringResource(R.string.setup_keyboard_warning))
                        Spacer(Modifier.height(16.dp))
                    }
                }
                if (page == 2 && text.isBlank()) {
                    TextButton(onClick = { keyboard?.hide(); go(3) }, modifier = Modifier.align(Alignment.End)) {
                        Text(stringResource(R.string.setup_skip))
                    }
                } else {
                    val next = setup.next
                    Button(onClick = {
                        if (page == 2) { keyboard?.hide(); go(3) }
                        else {
                            // The first tap starts the speech model's download, as Get started did.
                            download()
                            when (next) {
                                Next.Microphone, Next.MicrophoneSettings -> ask()
                                Next.Keyboard -> enable()
                                Next.Choose -> choose()
                                Next.Try -> go(2)
                            }
                        }
                    }, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().height(52.dp)) {
                        Text(stringResource(if (page == 2) R.string.setup_done else next.label), style = MaterialTheme.typography.titleMedium)
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

/** The try page: a field with Hex's keyboard up. A first dictation is confirmed, and when the smaller built-in model
 * wrote it (the download still running), that is said too, so its result isn't taken for Hex's own. */
@Composable
private fun Practice(text: String, change: (String) -> Unit, setup: Setup, choose: () -> Unit, model: ModelStore.State) {
    val keyboard = LocalSoftwareKeyboardController.current
    Spacer(Modifier.height(16.dp))
    Heading(stringResource(R.string.setup_try_title))
    Detail(stringResource(R.string.setup_try_detail))
    Spacer(Modifier.height(20.dp))
    val focus = remember { FocusRequester() }
    OutlinedTextField(value = text, onValueChange = change,
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
        placeholder = { Text(stringResource(R.string.setup_try_hint)) }, minLines = 2, maxLines = 4,
        shape = RoundedCornerShape(12.dp), keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.None))
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(windowFocused) {
        if (windowFocused) { focus.requestFocus(); keyboard?.show() }
    }
    if (!setup.chosen) TextButton(onClick = choose) { Text(stringResource(R.string.setup_choose_hex)) }
    // The keyboard and this page share Hex's process: a dictation the keyboard put in since the page opened.
    val before = remember { lastDictation.value }
    val last by lastDictation.collectAsState()
    // Null until a dictation went in. Its actual model can differ from the selected download.
    var builtIn by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(last) {
        val dictation = last
        if (dictation != null && dictation !== before && dictation.place == DictationPlace.Keyboard && dictation.insertedMs != null)
            builtIn = dictation.whisperId == "tiny"
    }
    val note = when {
        builtIn == true -> when (model) {
            is ModelStore.State.Loading -> stringResource(R.string.setup_try_built_in_loading, model.percent)
            ModelStore.State.Ready -> stringResource(R.string.setup_try_built_in_ready)
            else -> stringResource(R.string.setup_try_built_in)
        }
        builtIn == false -> null
        model is ModelStore.State.Loading -> stringResource(R.string.setup_try_model_loading, model.percent)
        model is ModelStore.State.Retry || model == ModelStore.State.WaitingForWifi -> modelStatus(model)
        else -> null
    }
    if (builtIn != null) {
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.setup_try_done), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
    }
    if (note != null) Detail(note)
}

@Composable private fun Heading(text: String) = Text(text, fontSize = 34.sp, lineHeight = 39.sp,
    letterSpacing = (-1).sp, fontWeight = FontWeight.SemiBold)

@Composable private fun Detail(text: String) {
    Spacer(Modifier.height(10.dp))
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun SetupRow(title: String, note: String, ready: Boolean) {
    Row(Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(note, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        if (ready) Text(stringResource(R.string.setup_ready), color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 12.dp))
    }
}

/** "100% on device", as the welcome page had it. */
@Composable private fun OnDevice() {
    Row(Modifier.height(28.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(50))
        .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.ic_lock), null, Modifier.size(13.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.setup_on_device), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** The language row's line: what Automatic dictates in and why, or the language chosen in Settings. */
@Composable private fun languageNote(language: PhoneLanguage): String {
    // Listening, Automatic chooses among these as you speak, as Settings and the Hex menu list them.
    val spoken = if (language.listensAmong.isEmpty()) language.spoken.label
        else language.listensAmong.joinToString(stringResource(R.string.language_list_separator)) { it.label }
    val others = language.others.map { it.label }
    return when {
        language.unsupported != null -> stringResource(R.string.setup_language_unsupported, spoken, language.unsupported)
        language.listensAmong.isNotEmpty() || !language.automatic -> spoken
        others.size >= 2 -> stringResource(R.string.setup_language_first, spoken, stringResource(R.string.setup_language_or, others[0], others[1]))
        others.size == 1 -> stringResource(R.string.setup_language_first, spoken, others[0])
        else -> stringResource(R.string.setup_language_phone, spoken)
    }
}

/** The speech model's state in a few words, the same in setup and in Dictation. */
@Composable internal fun modelStatus(state: ModelStore.State) = when (state) {
    ModelStore.State.Ready -> stringResource(R.string.model_ready)
    ModelStore.State.Available -> stringResource(R.string.model_available)
    is ModelStore.State.Retry -> stringResource(when (state.problem) {
        ModelStore.Problem.Connection -> R.string.model_no_connection
        ModelStore.Problem.Space -> R.string.model_no_space
        ModelStore.Problem.Server -> R.string.model_stopped
    })
    is ModelStore.State.Loading -> stringResource(R.string.model_loading, state.percent)
    ModelStore.State.WaitingForWifi -> stringResource(R.string.model_waiting_wifi)
}
internal fun modelAction(state: ModelStore.State) = when (state) {
    ModelStore.State.Available -> R.string.model_download
    is ModelStore.State.Retry -> R.string.model_try_again
    ModelStore.State.WaitingForWifi -> R.string.model_use_mobile_data
    else -> null
}

@Composable private fun ModelRow(state: ModelStore.State, download: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 54.dp)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.model_title), fontWeight = FontWeight.Medium)
                Text(if (state == ModelStore.State.Available) stringResource(R.string.setup_model_size) else modelStatus(state),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            // Setup's first tap starts the download; the row keeps Try again and, waiting for Wi-Fi, Use mobile data.
            if (state != ModelStore.State.Available) modelAction(state)?.let { TextButton(onClick = download) { Text(stringResource(it)) } }
        }
        if (state is ModelStore.State.Loading) LinearProgressIndicator(progress = { state.percent / 100f },
            modifier = Modifier.fillMaxWidth(), trackColor = MaterialTheme.colorScheme.outline)
    }
}
