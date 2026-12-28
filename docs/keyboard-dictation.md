# Keyboard dictation across apps

## Check on the Galaxy

Use two ordinary editable drafts in different apps. Leave both unsent. In Hex, choose on-device
transcription, check **Dictation › Keep dictating when the keyboard closes**, and tap **Allow dictation
notifications** if it appears. Allow notifications in Android. For the history checks, use **Keep my last 3
dictations** only if already comfortable saving the test phrases. The strip offer also works with history off.

1. **Short recording.** In the first draft tap Hex, say “the garden is quiet” and tap ✓. The draft
   should get that sentence. Android may hide the notification for short recordings. No recording
   notification should remain during transcription.
2. **Test sound during the gap.** Start another recording and say “red apples”. Hide the keyboard
   with Back and wait two seconds. While the keyboard is still hidden, say “the train leaves on
   Thursday”. Wait another two seconds. Reopen the same draft, check the moving waveform and ✓ and ✕,
   say “blue flowers” and tap ✓. Look for **all three** phrases in order. The middle phrase is the
   evidence of background sound. A running notification and a working waveform after reopening prove
   only that the controls survived. Repeat with a longer middle phrase if recognition is ambiguous.
3. **Change apps.** Start in the first draft, go to the launcher, speak a different sentence there,
   then focus the second draft. The live controls should reappear without a new start. Tap ✓. Only the
   second draft should get the whole recording. Repeat, switching between two fields of the same app.
4. **Finish while hidden.** Start in the first draft, hide Hex, speak and expand **Hex is dictating**.
   Tap **Finish**. The notification should disappear promptly. Neither draft gets automatic text. After
   transcription, Home should show an uninserted result if history is enabled. Within two minutes,
   open a normal field in the first app. **Insert dictation** should insert it once. Repeat and leave
   the offer untouched for over two minutes to check that it expires.
5. **Discard.** Repeat the hidden test with **Discard**. Expect no insertion, offer or new history
   entry. Repeat with ✕ after reopening Hex. Start another dictation promptly to check cleanup.
   On phones that allow swiping away an ongoing notification, swiping it away finishes the recording.
6. **Password protection.** Use an empty password or PIN field and harmless spoken words. Enter no
   credentials. Start in an ordinary field, move to the password field, then return to an ordinary
   field and finish. Recording should continue via the notification. The password field should show
   no waveform, transcript or offer and receive nothing. Repeat and finish from the notification
   while still in the password field. Expect only a temporary offer back in the original app and
   no new history entry.
7. **Timing.** Leave a recording hidden while speaking near the beginning and again after 50 seconds.
   It should finish at about one minute from the original start, with both phrases recoverable as in
   step 4. Repeat with the second draft open at the minute mark. It should receive the text.
8. **Switch during transcription.** Record a long sentence, tap ✓, then immediately move to the
   second app while the spinner runs. The second app must get nothing. If the original field closed
   before insertion, look for the offer back in that app.
9. **Fallback.** Turn the switch off and hide Hex mid-sentence. Recording should stop immediately
   without a notification. The same connected field can still receive the result. Switching apps
   instead leaves the offer for the original app. Turn the switch back on and block notifications
   for Hex to test the same fallback. Restore notifications and the preferred settings afterwards.

If Hex reports a muted microphone or the middle phrase alone is repeatedly missing, check Android
microphone access, Samsung Modes and Routines, and whether another app is using the microphone.
Repeat with the keyboard always visible as a control. If the notification never appears when hidden,
check the app and **Keyboard dictation** notification settings. A background-unavailable warning
with both allowed points to the phone refusing the service. Record the phone build, which step
failed, whether the controls remained visible and which parts were heard. No audio, transcript,
screenshot of private text or device log is needed.

## Android behavior behind these checks

Android lists the current input method as an exception to the general background service start
restriction. The [separate while-in-use rules](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start)
do not give every IME unconditional microphone access. AOSP gives the visible IME a
[capability-bearing binding](https://github.com/aosp-mirror/platform_frameworks_base/blob/master/services/core/java/com/android/server/inputmethod/InputMethodBindingController.java)
and drops the visible connection when it hides. The
[while-in-use check](https://android.googlesource.com/platform/frameworks/base.git/+/master/services/core/java/com/android/server/am/ActiveServices.java#8420)
accepts a foreground UID. The [window manager](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/core/java/com/android/server/wm/ActivityTaskManagerService.java#5690)
includes [visible system windows](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/core/java/com/android/server/wm/WindowState.java#3439)
such as the IME in that determination. Samsung’s build still needs the audio check in step 2.

Hex requests the [microphone service](https://developer.android.com/develop/background-work/services/fgs/service-types#microphone)
when starting from a visible keyboard. It changes the existing notification to immediate display
on leaving the editor. Android may [defer a short recording’s notification](https://developer.android.com/reference/android/app/Notification.Builder#setForegroundServiceBehavior(int)).
Android 13 and later can [hide the notification drawer controls](https://developer.android.com/develop/ui/compose/notifications/notification-permission)
even when a service is permitted to run. Hex requires those controls for continuation.
The [Android 15 and 16 changes](https://developer.android.com/develop/background-work/services/fgs/changes)
and [Android 17 audio changes](https://developer.android.com/about/versions/17/changes/bg-audio)
give no promise of uninterrupted capture on a particular phone. Android can also
[silence a recorder when another app takes priority](https://developer.android.com/media/platform/sharing-audio-input).
