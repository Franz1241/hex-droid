package com.hex.droid.keyboard

import android.Manifest.permission
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore.Images.Media
import android.provider.Settings
import java.util.concurrent.Executors
import com.hex.droid.typing.TypingPreferences

internal object ScreenshotAccess {
    // Request both on 14+ to opt out of compatibility mode, in which a partial grant can look full.
    fun permissions(sdk: Int = Build.VERSION.SDK_INT) = when {
        sdk >= 34 -> arrayOf(permission.READ_MEDIA_IMAGES, permission.READ_MEDIA_VISUAL_USER_SELECTED)
        sdk >= 33 -> arrayOf(permission.READ_MEDIA_IMAGES)
        else -> arrayOf(permission.READ_EXTERNAL_STORAGE)
    }

    fun full(sdk: Int, granted: (String) -> Boolean) = granted(permissions(sdk).first())
    fun full(context: Context) = full(Build.VERSION.SDK_INT) {
        context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
    }
}

/** Bound to the input method, not to an editor. A screenshot is a new media item, independent of
 * the system clipboard and the currently focused field. Only the default keyboard imports it. */
internal class ScreenshotObserver(private val context: Context, private val prefs: TypingPreferences) {
    private val resolver = context.contentResolver
    private val main = Handler(Looper.getMainLooper())
    private val images = Media.EXTERNAL_CONTENT_URI
    private val observer = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) { if (watching) schedule() }
    }
    private var watching = false
    private var scanning = false
    private var again = false
    @Volatile private var generation = 0

    private fun enabled() = prefs.clipboardHistory && prefs.screenshotsSince > 0 && ScreenshotAccess.full(context) &&
        Settings.Secure.getString(resolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.let(ComponentName::unflattenFromString)?.packageName == context.packageName

    /** At service start, on preference changes and each time the keys appear, including after a process restart. */
    fun sync() {
        if (!enabled()) return stop()
        if (!watching) {
            watching = runCatching { resolver.registerContentObserver(images, true, observer) }.isSuccess
        }
        schedule()
    }

    fun stop() {
        generation++
        main.removeCallbacks(scan)
        again = false
        if (watching) resolver.unregisterContentObserver(observer)
        watching = false
    }

    // MediaStore announces intermediate changes as well as publication. Coalesce bursts and never
    // queue a separate image job per notification. The next scan retries any row still pending.
    private fun schedule() {
        if (scanning) again = true
        else if (!main.hasCallbacks(scan)) main.postDelayed(scan, 200)
    }

    private val scan = Runnable {
        if (!enabled()) return@Runnable stop()
        val session = generation
        val since = prefs.screenshotsSince
        scanning = true
        worker.execute {
            fun active() = session == generation && since == prefs.screenshotsSince && enabled()
            try {
                if (active()) runCatching {
                    for (shot in recent(since)) {
                        if (!active()) break
                        val uri = ContentUris.withAppendedId(images, shot.id)
                        runCatching { ClipboardHistory.screenshot(context, shot, uri, ::active) }
                    }
                }
            } finally {
                main.post {
                    scanning = false
                    if (again) { again = false; schedule() }
                }
            }
        }
    }

    private fun recent(since: Long): List<Screenshot> {
        val now = System.currentTimeMillis()
        val columns = arrayOf(Media._ID, Media.DATE_ADDED, Media.DATE_TAKEN, Media.RELATIVE_PATH,
            Media.BUCKET_DISPLAY_NAME, Media.IS_PENDING)
        val selection = "${Media.DATE_ADDED} >= ? AND ${Media.IS_PENDING} = 0 AND ${Media.IS_TRASHED} = 0 " +
            "AND (${Media.SIZE} IS NULL OR ${Media.SIZE} <= ${ClipImages.MAX_BYTES}) " +
            "AND (${Media.RELATIVE_PATH} LIKE ? OR ${Media.BUCKET_DISPLAY_NAME} LIKE ?)"
        val args = arrayOf((maxOf(since, now - JustCopied.FRESH_MS) / 1000L).toString(), "%/Screenshots/", "Screenshots")
        val found = mutableListOf<Screenshot>()
        resolver.query(images, columns, selection, args, "${Media.DATE_ADDED} DESC, ${Media._ID} DESC")?.use { cursor ->
            while (found.size < ClipboardRules.TOTAL && cursor.moveToNext()) {
                val shot = ScreenshotRules.candidate(cursor.getLong(0), cursor.getLong(1), cursor.getLong(2),
                    cursor.getString(3), cursor.getString(4), cursor.getInt(5) != 0, since, now)
                if (shot != null) found.add(shot)
            }
        }
        return found
    }

    private companion object {
        val worker = Executors.newSingleThreadExecutor { Thread(it, "Hex screenshots").apply { isDaemon = true } }
    }
}
