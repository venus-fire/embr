package dev.venus.embr.data

/**
 * Which activity items have been read on this phone.
 *
 * Tumblr's item ids are not stable across fetches: a rolled-up item comes back with
 * a different id when something new joins it, which is why a cleared dot used to
 * return after a restart. Every item is therefore recorded under its id and under a
 * signature built from what the item is about, and either one counts as read.
 */
object ActivityRead {

    fun keysOf(item: ActivityItem): List<String> {
        val keys = mutableListOf<String>()
        if (item.id.isNotBlank()) keys += "id:" + item.id
        val signature = listOf(
            item.type,
            item.fromBlog,
            item.targetBlog,
            item.targetPostId.ifBlank { item.postId },
            item.timestamp.toString(),
        ).joinToString("|")
        if (signature.any { it.isLetterOrDigit() }) keys += "sig:" + signature
        return keys
    }

    fun isRead(item: ActivityItem): Boolean =
        keysOf(item).any { AppCache.readActivity[it] == true }

    fun markRead(item: ActivityItem) {
        var changed = false
        keysOf(item).forEach { key ->
            if (AppCache.readActivity[key] != true) {
                AppCache.readActivity[key] = true
                changed = true
            }
        }
        if (changed) CacheWriter.saveNow()
    }

    fun anyUnread(items: List<ActivityItem>): Boolean =
        items.any { it.unread && !isRead(it) }

    fun countUnread(items: List<ActivityItem>): Int =
        items.count { it.unread && !isRead(it) }

    fun markAllRead(items: List<ActivityItem>) {
        var changed = false
        items.filter { it.unread }.forEach { item ->
            keysOf(item).forEach { key ->
                if (AppCache.readActivity[key] != true) {
                    AppCache.readActivity[key] = true
                    changed = true
                }
            }
        }
        if (changed) CacheWriter.saveNow()
    }
}
