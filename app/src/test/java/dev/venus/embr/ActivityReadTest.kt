package dev.venus.embr

import dev.venus.embr.data.ActivityItem
import dev.venus.embr.data.ActivityRead
import dev.venus.embr.data.AppCache
import dev.venus.embr.data.applyPersisted
import dev.venus.embr.data.snapshotCache
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cleared activity dots have to survive a new id and a restart. */
class ActivityReadTest {

    private fun item(id: String, timestamp: Long = 1_700_000_000L) = ActivityItem(
        id = id,
        type = "like",
        timestamp = timestamp,
        unread = true,
        targetPostId = "555",
        targetBlog = "venus--fire",
        fromBlog = "someone",
    )

    @Test
    fun `an item with a new id but the same event still counts as read`() {
        AppCache.clear()
        ActivityRead.markRead(item("100"))
        // Tumblr rolls items up and hands back a different id for the same event.
        assertTrue(ActivityRead.isRead(item("200")))
        assertFalse(ActivityRead.isRead(item("300", timestamp = 1_700_000_001L)))
    }

    @Test
    fun `read state survives the cache file`() {
        AppCache.clear()
        ActivityRead.markRead(item("100"))

        val saved = snapshotCache()
        AppCache.clear()
        applyPersisted(saved)

        assertTrue(ActivityRead.isRead(item("100")))
        assertTrue(ActivityRead.isRead(item("999")))
    }
}
