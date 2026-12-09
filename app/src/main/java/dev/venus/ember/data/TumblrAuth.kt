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

data class AccessToken(
    val token: String,
    val tokenSecret: String,
)

/**
 * The three-leg OAuth 1.0a handshake. The consumer secret is compiled into the
 * app, so it is treated as public: it identifies the app, and every user still
 * authorizes on tumblr.com with their own account.
 *
 * Each leg is signed over exactly the parameters that are sent, which is why
 * the verifier goes in the Authorization header and the body stays empty: a
 * parameter in the body but not the signature is rejected as a bad signature.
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

        val params = execute(request, "request_token")
        val token = params["oauth_token"] ?: error("no oauth_token in: $params")
        val secret = params["oauth_token_secret"] ?: error("no oauth_token_secret in: $params")
        RequestToken(
            token = token,
            tokenSecret = secret,
            authorizeUrl = "https://www.tumblr.com/oauth/authorize?oauth_token=$token",
        )
    }

    suspend fun accessToken(request: RequestToken, verifier: String): AccessToken =
        withContext(Dispatchers.IO) {
            val url = "https://www.tumblr.com/oauth/access_token"
            val signer = OAuth1(
                consumerKey = consumerKey,
                consumerSecret = consumerSecret,
                token = request.token,
                tokenSecret = request.tokenSecret,
                verifier = verifier,
            )
            val call = Request.Builder()
                .url(url)
                .post(FormBody.Builder().build())
                .header("Authorization", signer.authorizationHeader("POST", url))
                .build()

            val params = execute(call, "access_token")
            AccessToken(
                token = params["oauth_token"] ?: error("no oauth_token in: $params"),
                tokenSecret = params["oauth_token_secret"] ?: error("no oauth_token_secret"),
            )
        }

    private fun execute(request: Request, leg: String): Map<String, String> =
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw java.io.IOException("$leg returned ${response.code}: $body")
            }
            body.split("&").mapNotNull { pair ->
                val cut = pair.indexOf('=')
                if (cut < 0) null else pair.substring(0, cut) to pair.substring(cut + 1)
            }.toMap()
        }
}
