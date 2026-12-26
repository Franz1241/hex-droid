package com.hex.droid

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hex.droid.keyboard.ScreenshotAccess
import com.hex.droid.typing.TypingPreferences

@Composable
internal fun ScreenshotRow(typing: TypingPreferences, revision: Int) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val since = remember(revision) { typing.screenshotsSince }
    // Also recheck on return from Android settings. Partial access cannot see the next screenshot.
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && typing.screenshotsSince != 0L && !ScreenshotAccess.full(context))
                typing.screenshotsSince = 0L
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (typing.clipboardHistory && ScreenshotAccess.full(context)) typing.screenshotsSince = System.currentTimeMillis()
    }
    Toggle(stringResource(R.string.add_screenshots), stringResource(R.string.add_screenshots_detail),
        since != 0L && ScreenshotAccess.full(context)) { on ->
        when {
            !on -> typing.screenshotsSince = 0L
            ScreenshotAccess.full(context) -> typing.screenshotsSince = System.currentTimeMillis()
            else -> request.launch(ScreenshotAccess.permissions())
        }
    }
}
