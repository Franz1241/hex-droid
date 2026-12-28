package com.hex.droid.keyboard

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.hex.droid.R
import com.hex.droid.speech.ChosenSpeech
import com.hex.droid.speech.Delivery
import com.hex.droid.speech.DictationPlace
import com.hex.droid.speech.DictationTarget
import com.hex.droid.speech.MicCapture
import com.hex.droid.speech.RecentDictations
import com.hex.droid.speech.SpeechOptions
import com.hex.droid.speech.SpeechPhase

/** Android can unbind the IME while its microphone service is still running. Own the recording, queued
 * decodes and short-lived offer in the app process. Never retain a detached IME or an InputConnection. */
internal class KeyboardDictation private constructor(private val app: Context) {
    private var keyboard: HexKeyboard? = null
    val field = DictationField()
    val capture = MicCapture(app, ChosenSpeech(app), DictationPlace.Keyboard,
        update = { phase, note ->
            keyboard?.showStatus(phase, note)
            if (phase == SpeechPhase.Idle) closeIfDetached()
        },
        meter = { keyboard?.showLevel(it) }, insert = ::commit)
    private var recording: KeyboardRecording? = null
    private var session: KeyboardMicService.Session? = null
    private var warned = false
    val continuing get() = recording?.continues(capture.phase) == true

    fun start(options: SpeechOptions, enabled: Boolean, shown: Boolean) {
        if (!capture.canStart) return
        val original = DictationTarget(field.current, field.appOf(field.current))
        val route = KeyboardRecording(original, enabled, shown, enabled && shown && KeyboardMicService.available(app))
        recording = route
        if (enabled && shown && !route.needsService) warn(R.string.dictation_notifications_detail)
        val controls = if (!route.needsService) null else KeyboardMicService.Session(
            unavailable = {
                if (recording === route) {
                    if (route.serviceFailed()) capture.finish()
                    warn(R.string.dictation_continue_unavailable)
                }
            },
            finish = { if (recording === route && continuing) capture.finish() },
            discard = { if (recording === route && continuing) capture.cancelLatest() })
        session = controls
        controls?.start(app)
        capture.start(options, target = {
            val ime = keyboard
            route.target(field.current, field.appOf(field.current), ime?.dictationShown == true,
                ime?.currentInputConnection != null, RecentDictations.passwordEditor, RecentDictations.editorAllowsLearning)
        }, released = { muted ->
            controls?.close()
            if (recording === route) {
                recording = null
                session = null
                closeIfDetached()
            }
            if (muted && route.carried && keyboard?.dictationShown != true)
                Toast.makeText(app, R.string.keyboard_note_mic_muted, Toast.LENGTH_LONG).show()
        })
    }

    private fun warn(message: Int) {
        if (warned) return
        warned = true
        Toast.makeText(app, message, Toast.LENGTH_LONG).show()
    }

    fun leave(fieldGone: Boolean) {
        val keep = recording?.leave(capture.phase) == true
        capture.leave(fieldGone, keep)
        if (keep) session?.showControls()
    }

    fun detach(ime: HexKeyboard) {
        if (keyboard !== ime) return
        keyboard = null
        field.finished()
        val enabled = ime.preferences.continueDictation
        if (continuing || (enabled && capture.phase == SpeechPhase.Transcribing)) leave(fieldGone = true)
        else capture.cancel()
        if (!enabled || kept?.offered == true) dropKept()
        closeIfDetached()
    }

    private fun closeIfDetached() {
        if (shared !== this || keyboard != null || recording != null || kept != null || capture.phase != SpeechPhase.Idle) return
        shared = null
        capture.close()
    }

    /** The destination was chosen at the stop. A later editor can only get a manual offer. */
    private fun commit(text: String, heard: String, options: SpeechOptions, target: DictationTarget?, history: Long?) {
        if (target == null) return
        val ime = keyboard
        val inserted = if (ime != null && target.field != null &&
            field.takes(target.field, ime.currentInputConnection != null, ime.engine.secure))
            ime.insertSpoken(text, heard, options) else null
        val id = RecentDictations.remember(app, history.takeIf { target.history }, inserted ?: text, options,
            if (inserted == null) Delivery.MissingField else Delivery.Inserted)
        if (inserted == null && target.app != null) keep(text, heard, options, target.app, id)
        if (!continuing) ime?.leaveVoiceOnly()
    }

    /** Independent of Recent dictations. Only an explicit tap can deliver this, in the same app. */
    class Kept(val text: String, val heard: String, val options: SpeechOptions, val app: String, val ids: List<String>) {
        var offered = false
    }
    var kept: Kept? = null
        private set
    private val main = Handler(Looper.getMainLooper())
    private val forgetKept = Runnable { dropKept() }

    private fun keep(text: String, heard: String, options: SpeechOptions, app: String, id: String?) {
        val earlier = kept?.takeIf { it.app == app && !it.offered }
        kept = Kept(earlier?.let { it.text + " " + text } ?: text, earlier?.let { it.heard + " " + heard } ?: heard,
            options, app, earlier?.ids.orEmpty() + listOfNotNull(id))
        main.removeCallbacks(forgetKept)
        main.postDelayed(forgetKept, 120_000L)
        keyboard?.offerKept()
    }

    fun dropKept() {
        val offer = kept ?: return
        kept = null
        main.removeCallbacks(forgetKept)
        keyboard?.keptDropped(offer.offered)
        closeIfDetached()
    }

    companion object {
        private var shared: KeyboardDictation? = null
        fun attach(ime: HexKeyboard): KeyboardDictation {
            val dictation = shared ?: KeyboardDictation(ime.applicationContext).also { shared = it }
            dictation.keyboard = ime
            return dictation
        }
    }
}
