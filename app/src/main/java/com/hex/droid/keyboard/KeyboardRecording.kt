package com.hex.droid.keyboard

import com.hex.droid.speech.DictationTarget
import com.hex.droid.speech.SpeechPhase

/** One recording. Only this ticket can change editors, and only until the microphone stops. */
internal class KeyboardRecording(private val original: DictationTarget, enabled: Boolean, shown: Boolean,
                                 notifications: Boolean) {
    val needsService = enabled && shown && notifications
    private var supported = needsService
    var carried = false
        private set

    fun continues(phase: SpeechPhase) = supported &&
        (phase == SpeechPhase.Opening || phase == SpeechPhase.Listening)

    /** A hide may race the service's onStartCommand. Remember it so a refused promotion finishes the
     * original ticket even if the keyboard has since come back. */
    fun leave(phase: SpeechPhase): Boolean {
        if (!continues(phase)) return false
        carried = true
        return true
    }

    fun serviceFailed(): Boolean {
        supported = false
        return carried
    }

    /** A hidden editor can still have a live connection. In that case the result is an offer only,
     * scoped to the app where recording began. A private destination cannot grant history permission. */
    fun target(field: Int, app: String?, shown: Boolean, connected: Boolean, secure: Boolean,
               learns: Boolean): DictationTarget {
        if (!supported) return original
        val usable = shown && connected && !secure
        return DictationTarget(field.takeIf { usable }, if (usable) app else original.app,
            history = !secure && learns)
    }
}
