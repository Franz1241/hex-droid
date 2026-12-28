package com.hex.droid.keyboard

import com.hex.droid.speech.DictationTarget
import com.hex.droid.speech.SpeechPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardRecordingTest {
    private val fields = DictationField().apply { started("notes") }
    private val original = DictationTarget(fields.current, "notes")
    private fun recording(enabled: Boolean = true, shown: Boolean = true, notifications: Boolean = true) =
        KeyboardRecording(original, enabled, shown, notifications)
    private fun KeyboardRecording.stop(shown: Boolean = true, connected: Boolean = true, secure: Boolean = false,
                                       learns: Boolean = true) =
        target(fields.current, fields.appOf(fields.current), shown, connected, secure, learns)

    @Test fun serviceRequiresOptInVisibleKeyboardAndNotificationActions() {
        for (enabled in listOf(false, true)) for (shown in listOf(false, true)) for (allowed in listOf(false, true)) {
            val route = recording(enabled, shown, allowed)
            val expected = enabled && shown && allowed
            assertEquals(expected, route.needsService)
            assertEquals(expected, route.leave(SpeechPhase.Listening))
            assertEquals(expected, route.carried)
        }
    }

    @Test fun onlyOpeningAndListeningFollowFocus() {
        val route = recording()
        assertFalse(route.leave(SpeechPhase.Idle))
        assertFalse(route.leave(SpeechPhase.Transcribing))
        assertFalse(route.carried)
        assertTrue(route.leave(SpeechPhase.Opening))
        assertTrue(route.leave(SpeechPhase.Listening))
        assertFalse(route.leave(SpeechPhase.Transcribing))
    }

    @Test fun disabledOrBlockedStopsOnHideAndSameEditorStillTakesIt() {
        for (route in listOf(recording(enabled = false), recording(notifications = false), recording(shown = false))) {
            assertFalse(route.leave(SpeechPhase.Listening))
            val target = route.stop(shown = false)
            assertEquals(original, target)
            assertTrue(fields.takes(target.field!!, connected = true, secure = false))
        }
    }

    @Test fun deniedBeforeHideKeepsListeningUntilHideAndNeverFollowsTheNewEditor() {
        val route = recording()
        assertFalse(route.serviceFailed())
        assertFalse(route.leave(SpeechPhase.Listening))
        fields.started("mail")
        assertEquals(original, route.stop())
        assertFalse(fields.takes(original.field!!, connected = true, secure = false))
    }

    @Test fun lateDenialAfterHideEvenIfShownAgainFinishesTheOriginal() {
        val route = recording()
        assertTrue(route.leave(SpeechPhase.Listening))
        fields.finished()
        fields.started("mail")
        assertTrue(route.serviceFailed())
        assertFalse(route.continues(SpeechPhase.Listening))
        assertEquals(original, route.stop())
    }

    @Test fun repeatedHidesAndAppChangesEndInTheLastVisibleEditor() {
        val route = recording()
        assertTrue(route.leave(SpeechPhase.Listening))
        fields.finished()
        assertTrue(route.leave(SpeechPhase.Listening))
        fields.started("mail")
        assertTrue(route.leave(SpeechPhase.Listening))
        fields.started("chat")
        val target = route.stop()
        assertEquals(DictationTarget(fields.current, "chat"), target)
        assertTrue(fields.takes(target.field!!, connected = true, secure = false))
    }

    @Test fun finishingHiddenNeverUsesARetainedConnectionEvenIfTheSameFieldReopens() {
        val route = recording()
        assertTrue(route.leave(SpeechPhase.Listening))
        val target = route.stop(shown = false)
        assertNull(target.field)
        assertEquals("notes", target.app)
        assertTrue(DictationField.offersKept(target.app, "notes", secure = false))
        assertFalse(DictationField.offersKept(target.app, "chat", secure = false))
    }

    @Test fun noEditorOrDisconnectionAtTimeLimitKeepsOnlyAnOfferForTheOrigin() {
        val route = recording()
        assertTrue(route.leave(SpeechPhase.Listening))
        fields.finished()
        val target = DictationTarget(null, "notes")
        assertEquals(target, route.stop(shown = false, connected = false))
        fields.started("mail")
        assertEquals(target, route.stop(connected = false))
    }

    @Test fun noInsertionOfferOrHistoryInPasswordAndNoHistoryInPrivateEditor() {
        val route = recording()
        assertTrue(route.leave(SpeechPhase.Listening))
        fields.started("bank")
        val blocked = route.stop(secure = true)
        assertNull(blocked.field)
        assertFalse(blocked.history)
        assertFalse(DictationField.offersKept(blocked.app, "notes", secure = true))
        val private = route.stop(learns = false)
        assertEquals(fields.current, private.field)
        assertFalse(private.history)
    }

    @Test fun passwordCanBePassedThroughWithoutStopping() {
        val route = recording()
        assertTrue(route.leave(SpeechPhase.Listening))
        fields.started("bank")
        assertTrue(route.leave(SpeechPhase.Listening))
        fields.started("mail")
        assertEquals(DictationTarget(fields.current, "mail"), route.stop())
    }

    @Test fun aFinishedResultCannotFollowALaterRecordingOrAFieldChangeDuringDecode() {
        val first = recording()
        first.leave(SpeechPhase.Listening)
        fields.started("mail")
        val stopped = first.stop()
        val second = KeyboardRecording(stopped, enabled = true, shown = true, notifications = true)
        second.leave(SpeechPhase.Listening)
        fields.started("notes")
        assertFalse(fields.takes(stopped.field!!, connected = true, secure = false))
        assertEquals("mail", stopped.app)
        assertTrue(fields.takes(second.stop().field!!, connected = true, secure = false))
    }
}
