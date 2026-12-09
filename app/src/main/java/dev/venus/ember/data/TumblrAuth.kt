package dev.venus.ember.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request

data class RequestToken(
    val token: String,
    val tokenSecret: String,
    val authorizeUrl: String,
)

/**
 * The first leg of the OAuth 1.0a handshake. The consumer secret is compiled
 * into the app, so it is treated as public: this only proves which app is
 * asking, and every user still authorizes on tumblr.com with their own account.
 */
class TumblrAuth(
    private val consumerKey: String,
    private val consumerSecret: String,
    private val callback: String,
    private val client: OkHttpClient = OkHttpClient(),
) {
    suspend fun requestToken(): RequestToken = withContext(Dispatchers.IO) {
        val url = "https://www.tumblr.com/oauth/request_token"
        val signer = OAuth1(consumerKey, consumerSecret, callback = callback)
        val request = Request.Builder()
            .url(url)
            .post(FormBody.Builder().build())
            .header("Authorization", signer.authorizationHeader("POST", url))
            .build()

        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            check(response.isSuccessful) { "request_token returned ${response.code}: $body" }
            val params = body.split("&").mapNotNull { pair ->
                val cut = pair.indexOf('=')
                if (cut < 0) null else pair.substring(0, cut) to pair.substring(cut + 1)
            }.toMap()
            val token = params["oauth_token"] ?: error("no oauth_token in: $body")
            val secret = params["oauth_token_secret"] ?: error("no oauth_token_secret in: $body")
            RequestToken(
                token = token,
                tokenSecret = secret,
                authorizeUrl = "https://www.tumblr.com/oauth/authorize?oauth_token=$token",
            )
        }
    }
}
