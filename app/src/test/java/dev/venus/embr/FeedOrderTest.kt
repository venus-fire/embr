package dev.venus.embr

import dev.venus.embr.data.TumblrPost
import dev.venus.embr.ui.orderedPosts
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Tumblr's dashboard endpoint has no sort parameter, so the newest-first setting
 * can only reorder the page that arrives. This pins that behaviour.
 */
class FeedOrderTest {
    private fun post(id: String, timestamp: Long) =
        TumblrPost(id = id.toLong(), idString = id, timestamp = timestamp)

    @Test
    fun newestFirstSortsByTimestamp() {
        val page = listOf(post("1", 300), post("2", 100), post("3", 200))

        val sorted = orderedPosts(page, chronological = true)

        assertEquals(listOf("1", "3", "2"), sorted.map { it.idString })
    }

    @Test
    fun tumblrOrderIsKeptWhenTheSettingIsOff() {
        val page = listOf(post("1", 300), post("2", 100), post("3", 200))

        val untouched = orderedPosts(page, chronological = false)

        assertEquals(listOf("1", "2", "3"), untouched.map { it.idString })
    }
}
