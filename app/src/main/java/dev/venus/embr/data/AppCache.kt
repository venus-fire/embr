package dev.venus.embr.data

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf

/**
 * Process-wide cache so switching bottom-bar tabs does not refetch what is
 * already on screen. It is deliberately dumb: a list per feed, replaced when a
 * newer page arrives. There is no expiry, because the app has no refresh
 * gesture yet and a stale list is preferable to a spinner on every tab change.
 */
object AppCache {
    val dashboard = mutableStateOf<List<TumblrPost>>(emptyList())
    val timelines = mutableStateMapOf<String, List<TumblrPost>>()
    val activity = mutableStateOf<List<ActivityItem>>(emptyList())

    fun timeline(blog: String): List<TumblrPost> = timelines[blog].orEmpty()

    fun putTimeline(blog: String, posts: List<TumblrPost>) {
        timelines[blog] = posts
    }
}
