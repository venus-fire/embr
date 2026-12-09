package dev.venus.ember.data

import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * OAuth 1.0a signing, HMAC-SHA1, as Tumblr requires. Tumblr accepts the
 * parameters in the Authorization header, so nothing is added to the query or
 * the body by this class: the caller must keep them identical to what the
 * server sees, which is why query and body params are passed in here rather
 * than appended elsewhere.
 */
class OAuth1(
    private val consumerKey: String,
    private val consumerSecret: String,
    private val token: String = "",
    private val tokenSecret: String = "",
    private val callback: String? = null,
    private val verifier: String? = null,
) {
    fun authorizationHeader(
        method: String,
        url: String,
        queryParams: Map<String, String> = emptyMap(),
        bodyParams: Map<String, String> = emptyMap(),
    ): String {
        val oauth = linkedMapOf(
            "oauth_consumer_key" to consumerKey,
            "oauth_nonce" to nonce(),
            "oauth_signature_method" to "HMAC-SHA1",
            "oauth_timestamp" to (System.currentTimeMillis() / 1000).toString(),
            "oauth_version" to "1.0",
        )
        if (token.isNotEmpty()) oauth["oauth_token"] = token
        if (callback != null) oauth["oauth_callback"] = callback
        if (verifier != null) oauth["oauth_verifier"] = verifier

        // The base string covers every parameter except oauth_signature.
        val signature = hmacSha1(
            key = encode(consumerSecret) + "&" + encode(tokenSecret),
            data = baseString(method, url, oauth + queryParams + bodyParams),
        )
        oauth["oauth_signature"] = signature

        return "OAuth " + oauth.entries
            .sortedBy { it.key }
            .joinToString(", ") { (k, v) -> "${encode(k)}=\"${encode(v)}\"" }
    }

    fun baseString(method: String, url: String, params: Map<String, String>): String {
        val normalized = params.entries
            .map { (k, v) -> encode(k) to encode(v) }
            .sortedWith(compareBy({ it.first }, { it.second }))
            .joinToString("&") { (k, v) -> "$k=$v" }
        return listOf(method.uppercase(), encode(normalizeUrl(url)), encode(normalized))
            .joinToString("&")
    }

    companion object {
        private val unreserved: Set<Char> = (('A'..'Z') + ('a'..'z') + ('0'..'9') + listOf('-', '.', '_', '~')).toSet()

        /** RFC 3986 percent encoding. Not URLEncoder: that turns a space into '+' and leaves '~' alone. */
        fun encode(value: String): String {
            val out = StringBuilder()
            for (byte in value.toByteArray(Charsets.UTF_8)) {
                val c = byte.toInt() and 0xFF
                val ch = c.toChar()
                if (ch in unreserved) {
                    out.append(ch)
                } else {
                    out.append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 0x0F])
                }
            }
            return out.toString()
        }

        /** scheme://host[:port]/path, lowercased scheme and host, default port dropped. */
        fun normalizeUrl(url: String): String {
            val schemeEnd = url.indexOf("://")
            require(schemeEnd > 0) { "not an absolute url: $url" }
            val scheme = url.substring(0, schemeEnd).lowercase()
            val rest = url.substring(schemeEnd + 3)
            val pathStart = rest.indexOf('/').let { if (it < 0) rest.length else it }
            val authority = rest.substring(0, pathStart).lowercase()
            val path = if (pathStart >= rest.length) "/" else rest.substring(pathStart)
            val trimmed = when {
                scheme == "https" && authority.endsWith(":443") -> authority.dropLast(4)
                scheme == "http" && authority.endsWith(":80") -> authority.dropLast(3)
                else -> authority
            }
            return "$scheme://$trimmed$path"
        }

        private fun nonce(): String {
            val bytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
            return bytes.joinToString("") { "%02x".format(it) }
        }

        private fun hmacSha1(key: String, data: String): String {
            val mac = Mac.getInstance("HmacSHA1")
            mac.init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), "HmacSHA1"))
            val digest = mac.doFinal(data.toByteArray(Charsets.UTF_8))
            return java.util.Base64.getEncoder().encodeToString(digest)
        }
    }
}
