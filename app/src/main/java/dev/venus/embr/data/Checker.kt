package dev.venus.embr.data

import android.content.Context
import dev.venus.embr.BuildConfig

/**
 * What a check actually does, shared by the periodic worker and the foreground
 * service so both report the same things.
 */
object Checker {

    /**
     * Compares the activity feed with what was seen last time and notifies about
     * anything new. Returns the number of new items.
     */
    suspend fun checkActivity(context: Context): Int {
        val settings = AppSettings(context)
        val session = CredentialStore(context).load() ?: return 0
        if (session.blogName.isBlank()) return 0
        val api = TumblrApi(
            apiKey = BuildConfig.TUMBLR_CONSUMER_KEY,
            consumerSecret = BuildConfig.TUMBLR_CONSUMER_SECRET,
        )
        val page = runCatching {
            api.activity(blog = session.blogName, session = session, limit = 20)
        }.getOrNull() ?: return 0

        val newest = page.items.firstOrNull()?.id.orEmpty()
        if (newest.isBlank()) return 0
        val seen = settings.lastActivityId
        if (seen.isBlank()) {
            settings.lastActivityId = newest
            return 0
        }
        val fresh = page.items.takeWhile { it.id != seen }
        if (fresh.isNotEmpty()) {
            // Put what was found into the cache the Activity tab reads, so the tab
            // is current without a pull of its own.
            val known = AppCache.activity.value.mapTo(HashSet()) { it.id }
            AppCache.activity.value = fresh.filterNot { it.id in known } + AppCache.activity.value
            AppCache.activityRevision.value += 1
            CacheWriter.saveNow()
            Notify.createChannels(context)
            Notify.showActivity(context, fresh, session.blogName)
        }
        settings.lastActivityId = newest
        return fresh.size
    }

    /**
     * Reads the unread message count from the messenger page and notifies when it
     * rises. Returns the count, or null when the page could not say.
     */
    suspend fun checkMessages(context: Context, allowHeavyRead: Boolean = true): Int? {
        val settings = AppSettings(context)
        val session = CredentialStore(context).load() ?: return null
        // The session's own page is already open, so asking it is one script call.
        // Building a fresh WebView is the expensive fallback, used when that page
        // has no session or has not been created.
        val unread = MessengerSession.unreadCount(context, session.blogName)
            ?: if (allowHeavyRead) {
                HeadlessMessenger.unreadCount(context, session.blogName)
            } else {
                null
            }
        android.util.Log.i("Embr", "dm count = $unread")
        if (unread != null) {
            val previous = settings.lastUnreadMessages
            if (previous >= 0 && unread > previous) {
                Notify.createChannels(context)
                Notify.showMessages(context, unread)
            }
            settings.lastUnreadMessages = unread
        }
        return unread
    }
}
