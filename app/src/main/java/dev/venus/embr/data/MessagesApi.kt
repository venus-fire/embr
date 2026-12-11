package dev.venus.embr.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** One conversation in the inbox, flattened to what the list draws. */
data class Conversation(
    val id: String,
    val unread: Int,
    val blog: String,
    val title: String,
    val snippet: String,
    val timestamp: Long,
    val canSend: Boolean,
)

/** One line inside a conversation. */
data class Message(
    val id: String,
    val blog: String,
    val body: String,
    val timestamp: Long,
    val mine: Boolean,
    val postId: String?,
)

/**
 * Talks to Tumblr's web messenger API.
 *
 * The official Android client's chat endpoints are closed to other apps: a valid
 * user token gets `404 code 5003` on `/v2/chats/bulkshare/post`. The web client
 * uses a different, open surface on `www.tumblr.com/api/v2/conversations`, and
 * authorises it with a bearer token that its own page keeps in
 * `sessionStorage.krakenSession`. That token comes from the messenger WebView the
 * app already runs, so the requests below work without a second login.
 *
 * Headers other than the token are not optional: without `X-Version` and the
 * camelcase Accept, Tumblr answers 404.
 */
object MessagesApi {

    private const val BASE = "https://www.tumblr.com/api/v2"
    private const val VERSION = "redpop/3/0//redpop/"
    private const val ACCEPT = "application/json;format=camelcase"

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var token: String? = null

    @Volatile
    private var me: String? = null

    val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun setSession(bearer: String, myBlog: String) {
        token = bearer
        me = myBlog
    }

    fun forget() {
        token = null
    }

    /** The token, taken from the messenger page when it is not held yet. */
    suspend fun ensureToken(context: Context, blog: String): String? {
        token?.let { return it }
        val bearer = HeadlessMessenger.session(context, blog) ?: return null
        token = bearer
        me = blog
        return bearer
    }

    private fun cookies(): String = runCatching {
        android.webkit.CookieManager.getInstance().getCookie("https://www.tumblr.com")
    }.getOrNull().orEmpty()

    private fun get(path: String): String {
        val bearer = token ?: throw IOException("No messenger session")
        val request = Request.Builder()
            .url(BASE + path)
            .header("Authorization", "Bearer $bearer")
            .header("Accept", ACCEPT)
            .header("X-Version", VERSION)
            .header("X-Ad-Blocker-Enabled", "0")
            .apply { if (cookies().isNotBlank()) header("Cookie", cookies()) }
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (response.code == 401) {
                token = null
                throw IOException("The messenger session went stale")
            }
            if (!response.isSuccessful) throw IOException("Tumblr answered ${response.code}")
            return body
        }
    }

    private fun postForm(path: String, fields: List<Pair<String, String>>): String {
        val bearer = token ?: throw IOException("No messenger session")
        val form = fields.joinToString("&") {
            org.json.JSONObject.quote(it.first).trim('"') + "=" +
                java.net.URLEncoder.encode(it.second, "UTF-8")
        }
        val request = Request.Builder()
            .url(BASE + path)
            .post(form.toRequestBody("application/x-www-form-urlencoded; charset=utf-8".toMediaType()))
            .header("Authorization", "Bearer $bearer")
            .header("Accept", ACCEPT)
            .header("X-Version", VERSION)
            .header("X-Requested-With", "XMLHttpRequest")
            .apply { if (cookies().isNotBlank()) header("Cookie", cookies()) }
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (response.code == 401) {
                token = null
                throw IOException("The messenger session went stale")
            }
            if (!response.isSuccessful) {
                throw IOException("Tumblr answered ${response.code}: ${body.take(160)}")
            }
            return body
        }
    }

    suspend fun conversations(blog: String): List<Conversation> = withContext(Dispatchers.IO) {
        val body = get("/conversations?participant=$blog.tumblr.com")
        val response = json.parseToJsonElement(body).jsonObject["response"] ?: return@withContext emptyList()
        val list = when (response) {
            is JsonArray -> response
            is JsonObject -> (response["conversations"] as? JsonArray) ?: JsonArray(emptyList())
            else -> JsonArray(emptyList())
        }
        list.mapNotNull { element -> runCatching { element.jsonObject.toConversation(blog) }.getOrNull() }
            .sortedByDescending { it.timestamp }
    }

    suspend fun thread(blog: String, conversationId: String): List<Message> =
        withContext(Dispatchers.IO) {
            val body = get("/conversations/messages?participant=$blog.tumblr.com&conversation_id=$conversationId&limit=50")
            android.util.Log.i("EmbrMsg", "thread len=" + body.length + " head=" + body.take(500))
            val response = json.parseToJsonElement(body).jsonObject["response"]?.jsonObject
                ?: return@withContext emptyList()
            val messages = (response["messages"] as? JsonArray) ?: JsonArray(emptyList())
            android.util.Log.i("EmbrMsg", "thread keys=" + response.keys.joinToString(",") +
                " messages=" + messages.size)
            messages.mapNotNull { element -> runCatching { element.jsonObject.toMessage(blog) }.getOrNull() }
        }

    suspend fun sendText(blog: String, conversationId: String?, participant: String, text: String) =
        withContext(Dispatchers.IO) {
            val fields = mutableListOf(
                "participant" to "$participant.tumblr.com",
                "body" to text,
            )
            if (conversationId != null) fields += "conversation_id" to conversationId
            postForm("/conversations/messages", fields)
            Unit
        }

    /**
     * Sends a post into a conversation.
     *
     * The web client posts the same message endpoint with `post_id` and
     * `post_blog` beside the body, which is why this does not need the closed
     * `/v2/chats/bulkshare/post` route the official app calls.
     */
    suspend fun sendPost(blog: String, participant: String, postId: String, postBlog: String, text: String = "") =
        withContext(Dispatchers.IO) {
            postForm(
                "/conversations/messages",
                listOf(
                    "participant" to "$participant.tumblr.com",
                    "post_id" to postId,
                    "post_blog" to "$postBlog.tumblr.com",
                    "body" to text,
                ),
            )
            Unit
        }

    // A field can be an object or an array in this API, so only plain scalars are
    // read. Treating a nested object as a string threw and silently dropped every
    // message in the thread.
    private fun JsonObject.str(key: String): String? =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)
            ?.takeIf { it.isString }?.content

    private fun JsonObject.num(key: String): Long? =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)
            ?.content?.toLongOrNull()

    private fun JsonObject.toConversation(myBlog: String): Conversation {
        val others = (this["participants"] as? JsonArray ?: JsonArray(emptyList()))
            .mapNotNull { p -> p.jsonObject.str("name") }
            .filter { it != myBlog }
        val messages = (this["messages"] as? JsonArray ?: JsonArray(emptyList()))
        val last = messages.lastOrNull()?.jsonObject
        return Conversation(
            id = str("id").orEmpty(),
            unread = (num("unreadMessagesCount") ?: 0L).toInt(),
            blog = others.firstOrNull().orEmpty(),
            title = (this["participants"] as? JsonArray ?: JsonArray(emptyList()))
                .mapNotNull { p -> p.jsonObject.str("title") }
                .firstOrNull { it.isNotBlank() }
                .orEmpty(),
            snippet = last?.str("body")?.replace('\n', ' ')?.take(80).orEmpty(),
            timestamp = last?.num("ts") ?: num("lastModifiedTs") ?: 0L,
            canSend = (this["canSend"])?.let { runCatching { it.jsonPrimitive.content.toBoolean() }.getOrNull() } ?: true,
        )
    }

    private fun JsonObject.toMessage(myBlog: String): Message {
        val type = str("type")
        val body = str("body").orEmpty()
        val from = str("participant").orEmpty().removeSuffix(".tumblr.com")
        val postId = when {
            str("postId") != null -> str("postId")
            type == "POST" && str("id") != null -> str("id")
            else -> null
        }
        return Message(
            id = str("id").orEmpty(),
            blog = from,
            body = if (body.isNotBlank()) body else if (postId != null) "Sent a post" else "",
            timestamp = num("ts") ?: 0L,
            mine = from == myBlog,
            postId = postId,
        )
    }
}
