package com.hex.droid

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.net.URI
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.hex.droid.keyboard.ClipboardHistory
import com.hex.droid.speech.CloudAnswer
import com.hex.droid.speech.CloudCalling
import com.hex.droid.speech.CloudFailure
import com.hex.droid.speech.CloudKeys
import com.hex.droid.speech.CloudProvider
import com.hex.droid.speech.CloudRoute
import com.hex.droid.speech.CloudSpeech
import com.hex.droid.speech.SpeechPreferences
import com.hex.droid.speech.cloudBase
import com.hex.droid.speech.cloudKey
import com.hex.droid.speech.cloudOrigin
import com.hex.droid.speech.cloudRoute
import com.hex.droid.speech.cloudTest

/** Where the page's keys are read and written, one after another, off the main thread and past the page's own life. */
private val keyThread = Dispatchers.IO.limitedParallelism(1)
private val keyWork = CoroutineScope(SupervisorJob() + keyThread)

/** Who gets the audio with Cloud on: the provider, or Custom's host once its address is usable. */
@Composable
internal fun cloudName(cloud: CloudSpeech): String =
    cloud.provider.label ?: cloud.base?.let { URI(it).host } ?: stringResource(R.string.cloud_custom)

/** Settings › Dictation › Transcription: this phone, or a cloud provider with the person's own API key. The provider's rows
 * show only while Cloud is chosen; its settings and keys are kept while it isn't. */
@Composable
internal fun TranscriptionPage(speech: SpeechPreferences, revision: Int) {
    val on = remember(revision) { speech.cloudOn }
    val cloud = remember(revision) { speech.cloudChoice }
    Card {
        Entry(stringResource(R.string.transcription_phone), stringResource(R.string.transcription_phone_detail),
            value = if (on) "" else "✓", action = { speech.cloudOn = false })
        Rule()
        Entry(stringResource(R.string.transcription_cloud), stringResource(R.string.transcription_cloud_detail),
            value = if (on) "✓" else "", action = { speech.cloudOn = true }, noteLines = Int.MAX_VALUE)
    }
    if (!on) return
    Label(stringResource(R.string.cloud_statement, cloudName(cloud)), size = 14, weight = FontWeight.Medium, lines = Int.MAX_VALUE)
    Card {
        CloudProvider.entries.forEachIndexed { i, it ->
            if (i != 0) Rule()
            Entry(it.label ?: stringResource(R.string.cloud_custom), value = if (it == cloud.provider) "✓" else "",
                action = { speech.cloudProvider = it })
        }
    }
    key(cloud.provider) { ProviderCard(speech, cloud) }
    // Translate what I say is on, and these dictations stay on the phone.
    if (remember(revision) { cloudRoute(speech.options(null)) } == CloudRoute.Phone)
        Label(stringResource(R.string.cloud_translate_phone), muted = true, size = 14, lines = Int.MAX_VALUE)
}

/** One provider's address, model, key and Test. A field is saved when it loses the focus, on the keyboard's ✓ or as the
 * page closes, never while it is typed: a dictation into the address field mustn't go to half an address. A key is saved for the
 * address's server alone, so another one asks for its own. Keys are read and written on [keyWork], never on the main thread. */
@Composable
private fun ProviderCard(speech: SpeechPreferences, cloud: CloudSpeech) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val provider = cloud.provider
    val keys by remember(context) { lazy { CloudKeys(context) } }
    var address by remember { mutableStateOf(speech.cloudAddress) }
    var model by remember { mutableStateOf(speech.cloudModel(provider)) }
    // The server the saved key belongs to, null for none; [known] once it was read.
    var savedFor by remember { mutableStateOf<String?>(null) }
    var known by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { savedFor = withContext(keyThread) { keys.origin(provider) }; known = true }
    // Never rememberSaveable, which would write the key into Android's saved state.
    var draft by remember { mutableStateOf("") }
    var keyProblem by remember { mutableStateOf<Int?>(null) }
    var result by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    var call by remember { mutableStateOf<CloudCalling?>(null) }

    fun saveAddress() { if (provider == CloudProvider.Custom && address.trim() != speech.cloudAddress) { speech.cloudAddress = address; result = null } }
    fun saveModel() {
        if (model.trim() != speech.cloudModel(provider)) { speech.setCloudModel(provider, model); result = null }
        model = speech.cloudModel(provider)
    }
    fun saveKey() {
        if (draft.isBlank()) return
        val key = cloudKey(draft)
        if (key == null) { keyProblem = R.string.cloud_key_problem; return }
        // However it got here (Paste, or the keyboard's own Clipboard page), the copy of it leaves Clipboard history, with and
        // without what cloudKey took off, even if the key still waits for an address or can't be saved.
        for (copy in setOf(draft, key)) keyWork.launch { ClipboardHistory.forget(context.applicationContext, copy) }
        // A key belongs to a server, so Custom's address comes first; the draft waits for it. This card's provider, not the one
        // chosen now: picking another closes this card with its draft still to save.
        val origin = cloudOrigin(if (provider == CloudProvider.Custom) speech.cloudAddress else provider.base)
        if (origin == null) { keyProblem = R.string.cloud_address_problem; return }
        val typed = draft
        // Not the page's own scope: a key typed just before leaving is still saved.
        keyWork.launch {
            val done = keys.save(provider, origin, key)
            withContext(Dispatchers.Main) {
                if (done) { savedFor = origin; keyProblem = null; result = null; if (draft == typed) draft = "" }
                else keyProblem = R.string.cloud_key_unsaved
            }
        }
    }
    fun forgetKey() {
        draft = ""; keyProblem = null; result = null; savedFor = null
        // Null again after it, as a save still on its way there would have shown its key.
        keyWork.launch { keys.clear(provider); withContext(Dispatchers.Main) { savedFor = null } }
    }
    fun saveAll() { saveAddress(); saveModel(); saveKey() }
    DisposableEffect(Unit) { onDispose { call?.cancel(); saveAll() } }

    fun test() {
        saveAll()
        focus.clearFocus()
        if (testing) return
        val choice = speech.cloudChoice
        if (choice.base == null) { result = context.getString(R.string.cloud_address_problem); return }
        testing = true
        scope.launch {
            // After the save above, which keyWork does first.
            val request = withContext(keyThread) { keys.key(choice)?.let { cloudTest(choice, it) } }
            result = if (request == null) context.getString(R.string.cloud_test_no_key) else {
                call = request
                val started = System.nanoTime()
                val answer = withContext(Dispatchers.IO) { request.answer() }
                testResult(context, choice, answer, (System.nanoTime() - started) / 1_000_000)
            }
            call = null
            testing = false
        }
    }

    Card {
        if (provider == CloudProvider.Custom) CloudField(stringResource(R.string.cloud_address), address, "https://example.com/v1",
            problem = R.string.cloud_address_problem.takeIf { address.isNotBlank() && cloudBase(address) == null },
            type = KeyboardType.Uri, save = { saveAddress(); saveKey() }) { address = it }
        else Entry(stringResource(R.string.cloud_address), provider.base)
        Rule()
        CloudField(stringResource(R.string.cloud_model), model, provider.model, save = ::saveModel) { model = it }
        Rule()
        val server = cloudOrigin(cloud.base)
        if (!known || savedFor != null && savedFor == server) Row(Modifier.fillMaxWidth().padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Entry(stringResource(R.string.cloud_key), if (known) stringResource(R.string.cloud_key_saved) else null) }
            if (known) Action(stringResource(R.string.cloud_key_clear), ::forgetKey)
        } else Row(Modifier.fillMaxWidth().padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                CloudField(stringResource(R.string.cloud_key), draft, stringResource(R.string.cloud_key_hint), problem = keyProblem,
                    type = KeyboardType.Password, save = ::saveKey) { draft = it; keyProblem = null }
            }
            if (draft.isNotEmpty() || savedFor != null) Action(stringResource(R.string.cloud_key_clear), ::forgetKey)
            Action(stringResource(R.string.cloud_key_paste)) {
                draft = context.getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }
                    ?.getItemAt(0)?.text?.toString().orEmpty()
                saveKey()
            }
        }
        // The address changed to another server: the saved key stays with its own, and is never sent to this one.
        if (known && server != null) savedFor?.takeIf { it != server }?.let {
            Label(stringResource(R.string.cloud_key_other_address, URI(it).host), size = 13, muted = true, lines = Int.MAX_VALUE,
                mod = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp))
        }
        Rule()
        Entry(stringResource(R.string.cloud_test),
            if (testing) stringResource(R.string.cloud_testing) else result ?: stringResource(R.string.cloud_test_detail),
            action = ::test, noteLines = Int.MAX_VALUE)
    }
}

/** What Test says: the provider's own error after its HTTP status, as it came. */
private fun testResult(context: Context, cloud: CloudSpeech, answer: CloudAnswer, millis: Long): String? = when (answer) {
    is CloudAnswer.Text -> context.getString(R.string.cloud_test_works, cloud.model, millis)
    CloudAnswer.Abandoned -> null
    is CloudAnswer.Failed -> when {
        answer.why == CloudFailure.Unreadable -> context.getString(R.string.cloud_test_unreadable)
        answer.status != null -> listOfNotNull("HTTP ${answer.status}", answer.detail).joinToString(": ")
        answer.why == CloudFailure.Timeout -> context.getString(R.string.cloud_test_timeout)
        answer.why == CloudFailure.BadAddress -> context.getString(R.string.cloud_address_problem)
        else -> context.getString(R.string.cloud_test_no_connection)
    }
}

/** A titled one-line field that keeps what is typed as typed. As a password field it is masked, and Hex's own keyboard, like
 * any other, suggests, learns and dictates nothing in it. */
@Composable
private fun CloudField(title: String, value: String, hint: String, problem: Int? = null, type: KeyboardType = KeyboardType.Ascii,
                       save: () -> Unit, change: (String) -> Unit) {
    val ink = colorResource(R.color.ink)
    val focus = LocalFocusManager.current
    val current by rememberUpdatedState(save)
    var focused by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Label(title, size = 13, muted = true)
        BasicTextField(value = value, onValueChange = change, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics { contentDescription = title }
                .onFocusChanged { if (focused && !it.isFocused) current(); focused = it.isFocused },
            textStyle = TextStyle(color = ink, fontFamily = inter, fontSize = 16.sp), cursorBrush = SolidColor(ink),
            visualTransformation = if (type == KeyboardType.Password) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = type, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            decorationBox = { field -> Box { if (value.isEmpty()) Label(hint, muted = true); field() } })
        if (problem != null && !focused) Label(stringResource(problem), size = 13, muted = true, lines = 2)
    }
}
