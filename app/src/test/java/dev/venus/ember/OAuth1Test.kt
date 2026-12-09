package dev.venus.ember

import dev.venus.ember.data.OAuth1
import dev.venus.ember.data.TumblrAuth
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class OAuth1Test {

    @Test
    fun `percent encoding follows rfc3986`() {
        assertEquals("a%20b", OAuth1.encode("a b"))
        assertEquals("%21%2A%28%29", OAuth1.encode("!*()"))
        assertEquals("a-z_0.9~", OAuth1.encode("a-z_0.9~"))
        assertEquals("%C3%A9", OAuth1.encode("é"))
        assertEquals("%2F%3F%26%3D", OAuth1.encode("/?&="))
    }

    @Test
    fun `url normalization lowercases host and drops default port`() {
        assertEquals(
            "https://www.tumblr.com/oauth/request_token",
            OAuth1.normalizeUrl("HTTPS://WWW.Tumblr.com:443/oauth/request_token"),
        )
        assertEquals(
            "http://example.com/path",
            OAuth1.normalizeUrl("http://example.com:80/path"),
        )
    }

    @Test
    fun `signature is stable for fixed inputs`() {
        // Same nonce and timestamp must produce the same signature, or the
        // encoding or the sort order drifted.
        val signer = OAuth1(consumerKey = "key", consumerSecret = "secret", callback = "https://example.com/cb")
        val params = mapOf("b" to "2", "a" to "1")
        val base = signer.baseString("POST", "https://example.com/x", params)
        assertEquals("POST&https%3A%2F%2Fexample.com%2Fx&a%3D1%26b%3D2", base)
    }

    @Test
    fun `request token is issued by tumblr`() = runBlocking {
        val key = BuildConfig.TUMBLR_CONSUMER_KEY
        val secret = BuildConfig.TUMBLR_CONSUMER_SECRET
        assumeTrue("no credentials in secret.properties", key.isNotBlank() && secret.isNotBlank())

        val issued = TumblrAuth(key, secret, BuildConfig.TUMBLR_CALLBACK).requestToken()
        assertTrue("token looks short: ${issued.token}", issued.token.length >= 16)
        assertTrue("secret looks short", issued.tokenSecret.length >= 16)
        assertTrue(issued.authorizeUrl.startsWith("https://www.tumblr.com/oauth/authorize?oauth_token="))
    }
}
