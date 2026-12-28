package com.hex.droid.keyboard

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.SystemClock
import com.hex.droid.R

/** Keeps the keyboard's existing AudioRecord eligible for microphone access. Everything here runs on the
 * main thread, in the IME process. A notification can end its own recording but can never start one. */
class KeyboardMicService : Service() {
    internal class Session(private val unavailable: () -> Unit, val finish: () -> Unit, val discard: () -> Unit) {
        val id = SystemClock.elapsedRealtimeNanos().toString()
        var immediate = false
            private set
        var service: KeyboardMicService? = null

        fun start(context: Context) {
            current?.close()
            current = this
            try {
                val manager = context.getSystemService(NotificationManager::class.java)
                manager.createNotificationChannel(NotificationChannel(CHANNEL,
                    context.getString(R.string.dictation_channel), NotificationManager.IMPORTANCE_LOW))
                if (!available(context) || context.startForegroundService(Intent(context, KeyboardMicService::class.java)) == null)
                    failed()
            } catch (_: RuntimeException) {
                failed()
            }
        }

        /** Short dictations can stay deferred while ✓ and ✕ are on screen. */
        fun showControls() {
            if (immediate) return
            immediate = true
            // A second startForeground would recheck while-in-use access after the IME hid.
            val owner = service ?: return
            try {
                if (!available(owner)) failed()
                else owner.getSystemService(NotificationManager::class.java).notify(NOTIFICATION, owner.notification(this))
            } catch (_: RuntimeException) { failed() }
        }

        fun failed() {
            if (current !== this) return
            close()
            unavailable()
        }

        fun close() {
            if (current === this) current = null
            service?.stop()
            service = null
        }
    }

    // Someone can turn off the notification from the shade while the keyboard is hidden. Finish
    // instead of leaving a running microphone without its controls.
    private val blocked = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!available(context)) current?.takeIf { it.service === this@KeyboardMicService }?.finish?.invoke()
        }
    }

    override fun onCreate() {
        super.onCreate()
        val filter = IntentFilter(NotificationManager.ACTION_APP_BLOCK_STATE_CHANGED).apply {
            addAction(NotificationManager.ACTION_NOTIFICATION_CHANNEL_BLOCK_STATE_CHANGED)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(blocked, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(blocked, filter)
    }

    private var lastStart = 0
    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        val session = current
        when {
            intent?.action != null -> {
                // A delayed action (including a swipe on Android 14+) must not end the next recording.
                if (session == null) stopSelfResult(startId)
                else if (intent.identifier == session.id) when (intent.action) {
                    FINISH -> session.finish()
                    DISCARD -> session.discard()
                }
            }
            else -> {
                // Even a tap cancelled before this callback owes Android a startForeground call.
                session?.service = this
                promote(session)
                if (session == null) stop()
            }
        }
        return START_NOT_STICKY
    }

    private fun promote(session: Session?) {
        try {
            val notification = notification(session)
            startForeground(NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            if (!available(this) || foregroundServiceType and ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE == 0)
                session?.failed()
        } catch (_: RuntimeException) {
            // In particular, a while-in-use SecurityException can come at promotion, after a successful start.
            session?.failed()
        }
    }

    private fun notification(session: Session?): Notification {
        fun action(name: String) = PendingIntent.getService(this, 0,
            Intent(this, KeyboardMicService::class.java).setAction(name).setIdentifier(session?.id),
            PendingIntent.FLAG_IMMUTABLE)
        val finish = action(FINISH)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.hex_mark)
            .setContentTitle(getString(R.string.dictation_recording))
            .setOngoing(true).setShowWhen(false).setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(if (session?.immediate == true) Notification.FOREGROUND_SERVICE_IMMEDIATE
                else Notification.FOREGROUND_SERVICE_DEFERRED)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_check),
                getString(R.string.dictation_finish), finish).build())
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_cancel),
                getString(R.string.dictation_discard), action(DISCARD)).build())
            .setDeleteIntent(finish)
            .build()
    }

    private fun stop() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelfResult(lastStart)
    }

    override fun onDestroy() {
        unregisterReceiver(blocked)
        current?.takeIf { it.service === this }?.let { it.service = null; it.failed() }
        super.onDestroy()
    }

    internal companion object {
        const val CHANNEL = "keyboard_dictation"
        private const val NOTIFICATION = 1
        private const val FINISH = "com.hex.droid.FINISH"
        private const val DISCARD = "com.hex.droid.DISCARD"
        private var current: Session? = null

        /** Android allows a foreground service even with notifications blocked. Hex needs both actions. */
        fun available(context: Context) = try {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.areNotificationsEnabled() &&
                manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
        } catch (_: RuntimeException) { false }
    }
}
