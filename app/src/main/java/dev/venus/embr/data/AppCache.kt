package dev.venus.embr.data

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf

/**
 * Process-wide cache so switching tabs does not refetch what is already on
 * screen. It is deliberately dumb: a list per feed, replaced when a newer page
 * arrives. There is no expiry, so a stale list is preferable to a spinner on
 * every tab change, and a pull to refresh is what forces a new read.
 */
object AppCache {
    val dashboard = mutableStateOf<List<TumblrPost>>(emptyList())
    val timelines = mutableStateMapOf<String, List<TumblrPost>>()
    val activity = mutableStateOf<List<ActivityItem>>(emptyList())

    /**
     * Notes per post, so reopening a post does not refetch the first page. Keyed
     * by blog and post id, and kept in memory for the session only.
     */
    val notes = mutableStateMapOf<String, NotesMemory>()

    fun noteKey(blog: String, postId: String) = blog + "/" + postId

    /** The account's likes, and the total Tumblr reports for them. */
    val likes = mutableStateOf<List<TumblrPost>>(emptyList())
    val likesTotal = mutableStateOf(0)

    /** The blogs this account follows. */
    val following = mutableStateOf<List<FollowedBlog>>(emptyList())
    val followingTotal = mutableStateOf(0)

    /** Every blog on the account, so My blog can switch between them. */
    val myBlogs = mutableStateOf<List<UserBlog>>(emptyList())

    fun timeline(blog: String): List<TumblrPost> = timelines[blog].orEmpty()

    fun putTimeline(blog: String, posts: List<TumblrPost>) {
        timelines[blog] = posts
    }

    /**
     * Blogs with a new post the app has not shown yet, counted per blog. A reblog
     * marks its destination here, and the timeline clears the mark and refetches
     * when that tab is opened, so no fetch happens for a screen nobody is on.
     */
    val revisions = mutableStateMapOf<String, Int>()

    fun bump(blog: String) {
        if (blog.isNotBlank()) revisions[blog] = (revisions[blog] ?: 0) + 1
    }

    /**
     * Where each feed was scrolled to, so a cold start puts the reader back.
     * Keyed by destination key and persisted with the feeds themselves, which is
     * why every loaded page has to reach the cache too.
     */
    val positions = mutableStateMapOf<String, Pair<Int, Int>>()

    /** The post id at the top of each feed, which is the identity to restore to. */
    val topKeys = mutableStateMapOf<String, String>()

    /**
     * Where the tab button should return to. Separate from [topKeys] because the
     * feed keeps overwriting that as the reader moves, and a tap on the tab has
     * to survive a refresh and an app update between the two taps.
     */
    val navReturn = mutableStateMapOf<String, String>()

    /** Row and pixel offset of the spot the tab button returns to. */
    val navReturnPos = mutableStateMapOf<String, Pair<Int, Int>>()

    /**
     * Posts this phone has shown in a feed. The timeline can hide them, which is
     * what makes it possible to scroll a dashboard without re-reading it.
     */
    val seenPosts = mutableStateMapOf<String, Boolean>()

    /**
     * Activity the reader has opened or cleared. Tumblr keeps reporting an item as
     * unread until you read it on the web, so the app keeps its own answer.
     */
    val readActivity = mutableStateMapOf<String, Boolean>()

    /** Bumped when the seen set changes, so filters can key on it. */
    val seenVersion = androidx.compose.runtime.mutableStateOf(0)

    /** Bumped when the background check finds activity the screens should show. */
    val activityRevision = androidx.compose.runtime.mutableStateOf(0)

    /** Turns a post id back into a row number, registered by each feed. */
    val resolvers = mutableMapOf<String, (String) -> Int?>()

    fun clear() {
        dashboard.value = emptyList()
        timelines.clear()
        activity.value = emptyList()
        likes.value = emptyList()
        likesTotal.value = 0
        following.value = emptyList()
        followingTotal.value = 0
        positions.clear()
        topKeys.clear()
        navReturn.clear()
        activityRevision.value = 0
        readActivity.clear()
        seenPosts.clear()
        navReturnPos.clear()
    }
}

/** What the detail screen remembers about a post's notes between visits. */
data class NotesMemory(
    val notes: List<Note>,
    val total: Int,
    val nextBefore: Long?,
)
