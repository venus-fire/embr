package dev.venus.embr

import dev.venus.embr.data.InteractionIndex
import dev.venus.embr.data.TumblrPost
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The liked and reblogged state has to be derived, because Tumblr sends neither
 * flag. These check the two derivations the app relies on.
 */
class InteractionIndexTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @After
    fun clear() {
        InteractionIndex.liked.clear()
        InteractionIndex.rebloggedTo.clear()
    }

    @Test
    fun `a reblog records the root post and the blog it went to`() {
        val raw = """
            {
              "type": "text",
              "id": 900,
              "id_string": "900",
              "blog_name": "venus--fire",
              "trail": [
                {
                  "blog": { "name": "balileart" },
                  "is_root_item": true,
                  "post": { "id": "500" },
                  "content": "<p>art</p>"
                },
                {
                  "blog": { "name": "venus--fire" },
                  "content": "<p>mine now</p>"
                }
              ]
            }
        """.trimIndent()
        val post = json.decodeFromString<TumblrPost>(raw)
        InteractionIndex.recordReblogs(listOf(post))
        assertEquals("venus--fire", InteractionIndex.reblogDestination("500"))
    }

    @Test
    fun `an original post records nothing`() {
        val raw = """
            {
              "type": "text",
              "id": 901,
              "id_string": "901",
              "blog_name": "venus--fire",
              "trail": [
                {
                  "blog": { "name": "venus--fire" },
                  "is_root_item": true,
                  "post": { "id": "901" },
                  "content": "<p>original</p>"
                }
              ]
            }
        """.trimIndent()
        val post = json.decodeFromString<TumblrPost>(raw)
        InteractionIndex.recordReblogs(listOf(post))
        assertNull(InteractionIndex.reblogDestination("901"))
    }

    @Test
    fun `a reblog shows the like that sits on the post it came from`() {
        val raw = """
            {
              "id_string": "1200",
              "blog_name": "venus--fire",
              "trail": [
                { "is_root_item": true, "post": { "id": "700" }, "content": "<p>original</p>" },
                { "post": { "id": "1200" }, "content": "<p>mine</p>" }
              ]
            }
        """.trimIndent()
        val post = kotlinx.serialization.json.Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }.decodeFromString<TumblrPost>(raw)
        InteractionIndex.markLiked("700", true)
        assertTrue(InteractionIndex.isLikedAnywhere(post))
        assertEquals("700", InteractionIndex.likedKeyOf(post))
    }

    @Test
    fun `likes are remembered and can be undone`() = kotlinx.coroutines.runBlocking {
        InteractionIndex.markLiked("500", true)
        assertTrue(InteractionIndex.isLiked("500"))
        InteractionIndex.markLiked("500", false)
        assertTrue(!InteractionIndex.isLiked("500"))
    }
}
