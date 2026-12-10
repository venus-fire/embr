package dev.venus.embr.data

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.venus.embr.BuildConfig
import java.util.concurrent.TimeUnit

/**
 * Background activity check.
 *
 * Tumblr has no messaging endpoint, so this cannot watch direct messages: the
 * messenger is a web page that needs a browser session, and a worker has none.
 * It watches the activity feed, which is a real API and covers likes, reblogs,
 * replies, follows, mentions and asks.
 *
 * The first run only records a baseline. Notifying about everything already in
 * the feed the first time the setting is switched on would be a wall of old
 * interactions.
 */
class ActivityWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val settings = AppSettings(applicationContext)
        if (!settings.backgroundChecks) return Result.success()
        val session = CredentialStore(applicationContext).load() ?: return Result.success()
        if (session.blogName.isBlank()) return Result.success()

        val api = TumblrApi(
            apiKey = BuildConfig.TUMBLR_CONSUMER_KEY,
            consumerSecret = BuildConfig.TUMBLR_CONSUMER_SECRET,
        )
        val page = runCatching {
            api.activity(blog = session.blogName, session = session, limit = 20)
        }.getOrNull() ?: return Result.retry()

        val newest = page.items.firstOrNull()?.id.orEmpty()
        if (newest.isBlank()) return Result.success()

        // Direct messages are checked whether or not the activity feed has
        // anything new, and a first run only records where things stand.
        val unread = HeadlessMessenger.unreadCount(applicationContext, session.blogName)
        android.util.Log.i("Embr", "dm count = " + unread)
        if (unread != null) {
            val previous = settings.lastUnreadMessages
            if (previous >= 0 && unread > previous) {
                Notify.createChannels(applicationContext)
                Notify.showMessages(applicationContext, unread)
            }
            settings.lastUnreadMessages = unread
        }

        val seen = settings.lastActivityId
        if (seen.isBlank()) {
            settings.lastActivityId = newest
            return Result.success()
        }
        val fresh = page.items.takeWhile { it.id != seen }
        if (fresh.isNotEmpty()) {
            Notify.createChannels(applicationContext)
            Notify.showActivity(applicationContext, fresh, session.blogName)
        }
        settings.lastActivityId = newest
        return Result.success()
    }

    companion object {
        private const val NAME = "activity-check"

        /**
         * Fifteen minutes is WorkManager's floor, not a choice: Android will not
         * run a periodic job more often. The interval above it comes from
         * `AppSettings.checkIntervalMinutes`, and the exact moment is still the
         * system's to decide.
         */
        fun sync(context: Context) {
            val settings = AppSettings(context)
            val manager = WorkManager.getInstance(context)
            if (!settings.backgroundChecks) {
                manager.cancelUniqueWork(NAME)
                return
            }
            val request = PeriodicWorkRequestBuilder<ActivityWorker>(
                    settings.checkIntervalMinutes.coerceAtLeast(15).toLong(),
                    TimeUnit.MINUTES,
                )
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .build()
            manager.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}
