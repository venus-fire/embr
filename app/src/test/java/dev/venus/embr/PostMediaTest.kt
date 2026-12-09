package dev.venus.embr

import dev.venus.embr.data.TumblrPost
import dev.venus.embr.ui.postImages
import dev.venus.embr.ui.postVideo
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Media extraction, checked against the shapes Tumblr actually returns. The
 * samples here are trimmed from real responses: they keep only the fields the
 * extraction uses, but the nesting and the nulls are real.
 */
class PostMediaTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Test
    fun `an mp4 video post plays in place`() {
        val raw = """
            {
              "type": "video",
              "id": 150838453855,
              "id_string": "150838453855",
              "blog_name": "blumineck",
              "video_url": "https://va.media.tumblr.com/tumblr_odzdvjuqxz1qi4a8f_720.mp4",
              "thumbnail_url": "https://64.media.tumblr.com/tumblr_odzdvjuqxz1qi4a8f_frame1.jpg",
              "thumbnail_width": 1080,
              "thumbnail_height": 1920
            }
        """.trimIndent()
        val post = json.decodeFromString<TumblrPost>(raw)
        val video = postVideo(post)
        assertTrue("expected an mp4", video?.isPlayable == true)
        assertEquals(post.videoUrl, video?.url)
        assertEquals(1920, video?.height)
    }

    @Test
    fun `a youtube embed post has a thumbnail and no mp4`() {
        val raw = """
            {
              "type": "video",
              "id": 175886162376,
              "id_string": "175886162376",
              "blog_name": "blumineck",
              "post_url": "https://blumineck.tumblr.com/post/175886162376/x",
              "video": { "youtube": { "video_id": "xzBYYGtbpqc", "width": 356, "height": 200 } },
              "thumbnail_url": "https://i.ytimg.com/vi/xzBYYGtbpqc/hqdefault.jpg",
              "thumbnail_width": 480,
              "thumbnail_height": 360
            }
        """.trimIndent()
        val post = json.decodeFromString<TumblrPost>(raw)
        val video = postVideo(post)
        assertEquals("", post.playableVideoUrl)
        assertFalse("an embed is not playable", video?.isPlayable ?: true)
        assertTrue(video?.thumbnailUrl?.isNotBlank() == true)
    }

    @Test
    fun `an image appears once even when photos and html carry it`() {
        val raw = """
            {
              "type": "photo",
              "id": 1,
              "id_string": "1",
              "blog_name": "somebody",
              "photos": [
                {
                  "caption": "",
                  "original_size": { "url": "https://64.media.tumblr.com/aaa/one.jpg", "width": 800, "height": 600 },
                  "alt_sizes": [
                    { "url": "https://64.media.tumblr.com/aaa/s1280x1920/one.jpg", "width": 1280, "height": 960 }
                  ]
                }
              ],
              "trail": [
                {
                  "blog": { "name": "somebody" },
                  "content": "<p>look</p><img src=\"https://64.media.tumblr.com/aaa/s1280x1920/one.jpg\" width=\"1280\" height=\"960\">"
                }
              ]
            }
        """.trimIndent()
        val post = json.decodeFromString<TumblrPost>(raw)
        val images = postImages(post)
        assertEquals("the same picture must not appear twice", 1, images.size)
        assertEquals(1280, images.first().width)
    }

    @Test
    fun `a photo set keeps both pictures and drops the html copies`() {
        val raw = """
            {
              "type": "photo",
              "id": 3,
              "id_string": "3",
              "blog_name": "somebody",
              "photos": [
                {
                  "caption": "one",
                  "original_size": { "url": "https://64.media.tumblr.com/x/aa/first.jpg", "width": 1080, "height": 1350 },
                  "alt_sizes": [{ "url": "https://64.media.tumblr.com/x/s1280x1920/first.jpg", "width": 1280, "height": 1600 }]
                },
                {
                  "caption": "two",
                  "original_size": { "url": "https://64.media.tumblr.com/x/bb/second.jpg", "width": 1080, "height": 1920 },
                  "alt_sizes": [{ "url": "https://64.media.tumblr.com/x/s1280x1920/second.jpg", "width": 1280, "height": 2276 }]
                }
              ],
              "trail": [
                {
                  "blog": { "name": "somebody" },
                  "content": "<img src=\"https://64.media.tumblr.com/x/s1280x1920/first.jpg\"><img src=\"https://64.media.tumblr.com/x/s1280x1920/second.jpg\">"
                }
              ]
            }
        """.trimIndent()
        val post = json.decodeFromString<TumblrPost>(raw)
        val images = postImages(post)
        assertEquals("a photo set keeps both pictures", 2, images.size)
        assertEquals(listOf("one", "two"), images.map { it.caption })
    }

    @Test
    fun `emoji images are not treated as post images`() {
        val raw = """
            {
              "type": "text",
              "id": 2,
              "id_string": "2",
              "blog_name": "somebody",
              "body": "<p>hi <img src=\"https://assets.tumblr.com/emoji/thing.png\" width=\"20\" height=\"20\"></p>"
            }
        """.trimIndent()
        val post = json.decodeFromString<TumblrPost>(raw)
        assertTrue(postImages(post).isEmpty())
    }
}
