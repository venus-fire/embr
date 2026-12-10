package dev.venus.embr

import dev.venus.embr.data.TumblrPost
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Tumblr sends explicit nulls for the fields a post type does not use. A link
 * post carries `link_author: null`, a text post carries `photos: null`, and one
 * such null used to fail the whole page with "Unexpected 'null' value instead of
 * string literal at path: $.response.posts[4].link_author".
 */
class TumblrPostDecodeTest {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    @Test
    fun linkPostWithNullFieldsDecodes() {
        val raw = """
            {
              "type": "link",
              "id": 835578000000000000,
              "id_string": "835578000000000000",
              "blog_name": "venus--fire",
              "url": "https://github.com/venus-fire/embr",
              "title": "I made my own tumblr app!",
              "description": "<p>Check it out!</p>",
              "link_author": null,
              "excerpt": null,
              "post_url": "https://venus--fire.tumblr.com/post/1"
            }
        """.trimIndent()

        val post = json.decodeFromString<TumblrPost>(raw)

        assertEquals("link", post.type)
        assertEquals("https://github.com/venus-fire/embr", post.url)
        assertEquals("", post.linkAuthor)
    }

    @Test
    fun nullListsBecomeEmpty() {
        val raw = """
            {
              "type": "text",
              "id": 1,
              "id_string": "1",
              "blog_name": "venus--fire",
              "body": "<p>hello</p>",
              "photos": null,
              "tags": null,
              "trail": null
            }
        """.trimIndent()

        val post = json.decodeFromString<TumblrPost>(raw)

        assertEquals(emptyList<String>(), post.tags)
        assertEquals(0, post.photos.size)
    }
}
