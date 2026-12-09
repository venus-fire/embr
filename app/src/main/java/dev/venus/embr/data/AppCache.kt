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

    fun clear() {
        dashboard.value = emptyList()
        timelines.clear()
        activity.value = emptyList()
        likes.value = emptyList()
        likesTotal.value = 0
        following.value = emptyList()
        followingTotal.value = 0
    }
}
