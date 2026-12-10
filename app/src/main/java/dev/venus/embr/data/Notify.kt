package dev.venus.embr.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import dev.venus.embr.MainActivity
import dev.venus.embr.R

/**
 * The activity notification.
 *
 * One channel, because the app only has one kind of thing worth interrupting
 * for: something happened to your posts. Messages are not here because Tumblr
 * gives no messaging endpoint — the messenger is a web page, and a worker
 * cannot sign into it.
 */
object Notify {

    const val CHANNEL_ACTIVITY = "activity"
    const val CHANNEL_UPDATES = "updates"
    const val CHANNEL_MESSAGES = "messages"
    private const val ACTIVITY_ID = 4101

    /** Where a tap should land, read by MainActivity when the app is opened. */
    object Route {
        /** Observed by the shell; null once the route is handled. */
        var pending by androidx.compose.runtime.mutableStateOf<String?>(null)

        fun send(value: String) {
            pending = value
        }

        fun clear() {
            pending = null
        }
    }

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val activity = NotificationChannel(
            CHANNEL_ACTIVITY,
            "Activity",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Likes, reblogs, replies and follows on your posts."
            enableVibration(false)
        }
        manager.createNotificationChannel(activity)
        val updates = NotificationChannel(
            CHANNEL_UPDATES,
            "Updates",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "A new version is ready to install."
            enableVibration(false)
        }
        manager.createNotificationChannel(updates)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_MESSAGES,
                "Messages",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply { description = "Unread direct messages." },
        )

    }

    /**
     * Posts one notification summarising what is new. [items] is newest first;
     * the text is Tumblr's own description of what happened.
     */
    fun showActivity(context: Context, items: List<ActivityItem>, blog: String) {
        if (items.isEmpty()) return
        val first = items.first()
        val title = headline(first)
        val body = when {
            items.size == 1 -> first.targetPostSummary.ifBlank { detail(first) }
            else -> "${items.size} new on $blog"
        }
        val route = when {
            first.targetPostId.isNotBlank() ->
                "post:${first.targetBlog}:${first.targetPostId}"
            else -> "activity"
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_ROUTE, route)
            data = Uri.parse("embr://$route")
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            route.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ACTIVITY)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            // The preview carries text other people wrote, so the lock screen
            // gets the title and not the sentence.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(ACTIVITY_ID, notification)
        }
    }

    /** A way back into the app once an update has installed. */
    fun showUpdated(context: Context) {
        createChannels(context)
        val open = PendingIntent.getActivity(
            context,
            14,
            Intent(context, dev.venus.embr.MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_UPDATES)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Embr is updated")
            .setContentText("Tap to open the new version.")
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(4103, notification)
        }
    }

    /**
     * An APK that finished downloading while the app was in the background. Android
     * will not let a background app open the installer, so the tap does it.
     */
    fun showInstallReady(context: Context, file: java.io.File) {
        val uri = androidx.core.content.FileProvider.getUriForFile(
            context,
            context.packageName + ".files",
            file,
        )
        // Addressed to the system installer by name. An unaddressed APK intent is
        // answered by whatever app claims the type, which on this phone was a
        // third-party APK editor rather than the installer.
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            clipData = android.content.ClipData.newRawUri(null, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            setPackage("com.google.android.packageinstaller")
            component = android.content.ComponentName(
                "com.google.android.packageinstaller",
                "com.android.packageinstaller.PackageInstallerActivity",
            )
        }
        val pending = PendingIntent.getActivity(
            context,
            77,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_UPDATES)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Embr update ready")
            .setContentText("Tap to install the new version.")
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(4102, notification)
        }
    }

    /** New direct messages. Tapping opens the Messages tab. */
    fun showMessages(context: Context, count: Int) {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_ROUTE, "messages")
            data = Uri.parse("embr://messages")
        }
        val pending = PendingIntent.getActivity(
            context,
            91,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(
                if (count == 1) "1 unread conversation" else "$count unread conversations",
            )
            .setContentText("Open Messages to read them.")
            .setAutoCancel(true)
            .setContentIntent(pending)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(4103, notification) }
    }

    /** "userblog liked your post", which is the shape Tumblr itself uses. */
    fun headline(item: ActivityItem): String {
        val who = item.fromBlog.ifBlank { "someone" }
        val what = when (item.type) {
            "like" -> "liked your post"
            "reblog" -> "reblogged your post"
            "reply" -> "replied to your post"
            "follow" -> "followed you"
            "mention" -> "mentioned you"
            "ask" -> "sent you an ask"
            "answer" -> "answered your ask"
            "post_attribution" -> "credited you in a post"
            "poll_end" -> "poll on your post ended"
            else -> "did something on your post"
        }
        return "$who $what"
    }

    private fun detail(item: ActivityItem): String =
        item.addedText ?: item.replyText ?: ""
}
