package dev.venus.embr.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import dev.venus.embr.MainActivity
import dev.venus.embr.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * The continuous check.
 *
 * WorkManager will not run a job more often than every fifteen minutes, so
 * anything faster has to be a foreground service, and Android requires one to
 * show an ongoing notification for as long as it runs. That is the trade: a
 * permanent notification in exchange for a check every minute or so.
 *
 * Messages are read from a WebView, which costs a few seconds and a slice of
 * memory each time, so they are checked at most every five minutes even when the
 * activity feed is checked more often.
 */
class CheckService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private var lastMessageCheck = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        // The ongoing notification names the interval, so it has to start from the
        // setting rather than a placeholder, or it lies until the first check.
        startForeground(
            NOTIFICATION_ID,
            buildNotification(AppSettings(this).checkIntervalMinutes.coerceAtLeast(1)),
        )
        if (job == null) job = scope.launch { loop() }
        return START_STICKY
    }

    private suspend fun loop() {
        while (scope.isActive) {
            val settings = AppSettings(applicationContext)
            if (!settings.backgroundChecks || !settings.continuousChecks) {
                stopSelf()
                return
            }
            val minutes = settings.checkIntervalMinutes.coerceAtLeast(1)
            val result = runCatching { Checker.checkActivity(applicationContext) }
            // Every minute is fine for the session's own page; the WebView-building
            // fallback is limited to once every five minutes.
            val heavy = System.currentTimeMillis() - lastMessageCheck >= 5 * 60_000L
            if (heavy) lastMessageCheck = System.currentTimeMillis()
            val messages = runCatching {
                Checker.checkMessages(applicationContext, allowHeavyRead = heavy)
            }.getOrNull()
            notifyForeground(
                buildNotification(minutes, result.getOrDefault(0), messages),
            )
            // Sleep in slices so a changed interval takes effect at once instead of
            // after the old interval has run out, and so the notification's text
            // cannot sit there naming an interval that is no longer selected.
            var waited = 0L
            val slice = 15_000L
            while (waited < minutes * 60_000L && scope.isActive) {
                delay(slice)
                waited += slice
                val now = AppSettings(applicationContext)
                if (!now.backgroundChecks || !now.continuousChecks) break
                if (now.checkIntervalMinutes != minutes) {
                    notifyForeground(buildNotification(now.checkIntervalMinutes.coerceAtLeast(1)))
                    break
                }
            }
        }
    }

    private fun notifyForeground(notification: Notification) {
        runCatching {
            androidx.core.app.NotificationManagerCompat.from(this)
                .notify(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(
        minutes: Int,
        newItems: Int = 0,
        unread: Int? = null,
    ): Notification {
        createChannel()
        val open = PendingIntent.getActivity(
            this,
            12,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this,
            13,
            Intent(this, CheckService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val detail = buildString {
            append(if (minutes <= 1) "Checking every minute" else "Checking every $minutes minutes")
            if (newItems > 0) append(" · $newItems new")
            if (unread != null) append(" · $unread unread")
        }
        return NotificationCompat.Builder(this, CHANNEL_FOREGROUND)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Embr is checking for activity")
            .setContentText(detail)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_FOREGROUND,
            "Background checks",
            NotificationManager.IMPORTANCE_MIN,
        ).apply {
            description = "Shown while Embr is checking for activity in the background."
            setShowBadge(false)
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(channel)
    }

    override fun onDestroy() {
        job?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_FOREGROUND = "background-check"
        private const val NOTIFICATION_ID = 4100
        private const val ACTION_STOP = "dev.venus.embr.STOP_CHECK"

        /** Starts or stops the service to match the setting. */
        fun sync(context: Context) {
            val settings = AppSettings(context)
            val wanted = settings.backgroundChecks && settings.continuousChecks
            val intent = Intent(context, CheckService::class.java)
            if (!wanted) {
                runCatching { context.stopService(intent) }
                return
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        /** Declares the foreground type Android 14 wants for a data job. */
        fun type(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
    }
}
