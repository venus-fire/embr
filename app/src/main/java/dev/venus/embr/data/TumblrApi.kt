package dev.venus.embr.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * Read-only access to the public v2 API. These endpoints take the consumer key
 * only, with no user token, which is why the timeline works before login.
 */
/**
 * A blog name is data that arrives from Tumblr or from a link. Encoding it keeps a
 * crafted value from turning into a different path on the same host.
 */
internal fun blogSegment(blog: String): String =
    java.net.URLEncoder.encode(blog, "UTF-8")

class TumblrApi(
    private val apiKey: String,
    private val consumerSecret: String = "",
    private val client: OkHttpClient = OkHttpClient(),
) {
    private val json = Json {
        ignoreUnknownKeys = true
        // Tumblr sends explicit nulls for fields it does not use on a type, such
        // as link_author on a text post. Without this, one null in one post fails
        // the whole page.
        coerceInputValues = true
        isLenient = true
    }

    /**
     * A blog's posts. Signed with the user token when there is one, because
     * Tumblr hides some blogs from anonymous API access entirely: asking for
     * shadowbignaturals with only a consumer key answers 404, and the same
     * request signed with the account returns the blog normally.
     */
    suspend fun blogPosts(
        blog: String,
        limit: Int = 20,
        offset: Int = 0,
        session: Session? = null,
    ): PostsResponse = withContext(Dispatchers.IO) {
        val base = "https://api.tumblr.com/v2/blog/${blogSegment(blog)}/posts"
        val params = linkedMapOf("limit" to limit.toString(), "offset" to offset.toString())
        val builder = base.toHttpUrl().newBuilder()
        params.forEach { (key, value) -> builder.addQueryParameter(key, value) }

        val auth = session?.let {
            OAuth1(apiKey, consumerSecret, it.token, it.tokenSecret)
                .authorizationHeader("GET", base, queryParams = params)
        }
        if (auth == null) builder.addQueryParameter("api_key", apiKey)

        val request = Request.Builder().url(builder.build())
            .apply { if (auth != null) header("Authorization", auth) }
            .header("User-Agent", USER_AGENT)
            .build()

        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("Tumblr answered ${response.code}: ${body.take(300)}")
            }
            val envelope = json.decodeFromString<PostsEnvelope>(body)
            envelope.meta?.let { meta ->
                if (meta.status != 200) throw IOException("Tumblr said ${meta.status}: ${meta.msg}")
            }
            envelope.response
        }
    }

    companion object {
        private const val USER_AGENT = "Embr/0.1 (Android)"
    }

    /** Notes for one post. Signed with the user token; the endpoint 404s without it. */
    suspend fun notes(
        blog: String,
        postId: String,
        session: Session,
        before: Long? = null,
        limit: Int = 20,
        mode: String = "all",
    ): NotesPage = withContext(Dispatchers.IO) {
        val base = "https://api.tumblr.com/v2/blog/${blogSegment(blog)}/notes"
        val query = linkedMapOf(
            "id" to postId,
            "mode" to mode,
            "limit" to limit.toString(),
        )
        if (before != null) query["before_timestamp"] = before.toString()

        val signer = OAuth1(
            consumerKey = apiKey,
            consumerSecret = consumerSecret,
            token = session.token,
            tokenSecret = session.tokenSecret,
        )
        val builder = base.toHttpUrl().newBuilder()
        query.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        val request = Request.Builder().url(builder.build())
            .header("Authorization", signer.authorizationHeader("GET", base, queryParams = query))
            .header("User-Agent", USER_AGENT)
            .build()

        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("notes answered ${response.code}: ${body.take(300)}")
            }
            val page = json.decodeFromString<NotesEnvelope>(body).response
            NotesPage(
                notes = page.notes,
                totalNotes = page.totalNotes,
                nextBefore = page.links?.next?.queryParams?.beforeTimestamp?.toLongOrNull(),
            )
        }
    }

    /**
     * A blog's activity feed: likes, reblogs, replies, follows, mentions and
     * milestones on her own posts. This is the endpoint the Tumblr app's
     * Activity tab reads, and it is documented under /notifications.
     */
    suspend fun activity(
        blog: String,
        session: Session,
        before: Long? = null,
        limit: Int = 20,
    ): ActivityPage = withContext(Dispatchers.IO) {
        val base = "https://api.tumblr.com/v2/blog/${blogSegment(blog)}/notifications"
        val query = linkedMapOf("limit" to limit.toString())
        if (before != null) query["before"] = before.toString()

        val signer = OAuth1(apiKey, consumerSecret, session.token, session.tokenSecret)
        val builder = base.toHttpUrl().newBuilder()
        query.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        val request = Request.Builder().url(builder.build())
            .header("Authorization", signer.authorizationHeader("GET", base, queryParams = query))
            .header("User-Agent", USER_AGENT)
            .build()

        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("notifications answered ${response.code}: ${body.take(300)}")
            }
            val page = json.decodeFromString<ActivityEnvelope>(body).response
            ActivityPage(
                items = page.notifications,
                nextBefore = page.links?.next?.queryParams?.before?.toLongOrNull(),
            )
        }
    }

    /**
     * Like or unlike a post. Both are POSTs to /v2/user and both need the
     * reblog key, which is why every post model carries it.
     */
    /**
     * Sends a post into a direct message conversation.
     *
     * The endpoint is `/v2/chats/bulkshare/post`, found in the official client's
     * Retrofit service rather than in any published API reference. It lives on
     * api.tumblr.com, so it can be signed with the user's OAuth token instead of
     * needing the web session. The body is the client's own shape: the post, the
     * blog that sent it, and a list of conversations, each naming the other
     * participant.
     */
    suspend fun sharePostAsMessage(
        session: Session,
        myBlog: String,
        postId: String,
        postBlog: String,
        recipient: String,
        text: String = "",
    ): Unit = withContext(Dispatchers.IO) {
        val base = "https://api.tumblr.com/v2/chats/bulkshare/post"
        fun host(blog: String): String {
            val clean = blog.trim().removePrefix("http://").removePrefix("https://")
                .trimEnd('/').removeSuffix(".tumblr.com")
            return "$clean.tumblr.com"
        }
        val payload = kotlinx.serialization.json.buildJsonObject {
            put("post_id", kotlinx.serialization.json.JsonPrimitive(postId))
            put("post_blog", kotlinx.serialization.json.JsonPrimitive(host(postBlog)))
            put("blog", kotlinx.serialization.json.JsonPrimitive(host(myBlog)))
            put("text_content", kotlinx.serialization.json.JsonPrimitive(text))
            put(
                "dm_conversations",
                kotlinx.serialization.json.buildJsonArray {
                    add(
                        kotlinx.serialization.json.buildJsonObject {
                            put(
                                "participants",
                                kotlinx.serialization.json.JsonPrimitive(host(recipient)),
                            )
                        },
                    )
                },
            )
        }
        val body = payload.toString()
            .toRequestBody("application/json; charset=utf-8".toMediaType())
        val signer = OAuth1(apiKey, consumerSecret, session.token, session.tokenSecret)
        val request = Request.Builder()
            .url(base.toHttpUrl())
            .post(body)
            .header(
                "Authorization",
                // A JSON body is not part of an OAuth 1.0a signature.
                signer.authorizationHeader("POST", base, bodyParams = emptyMap()),
            )
            .header("User-Agent", USER_AGENT)
            .build()
        client.newCall(request).execute().use { response ->
            val answer = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("Tumblr answered ${response.code}: ${answer.take(300)}")
            }
        }
    }

    suspend fun like(session: Session, postId: String, reblogKey: String, liked: Boolean) =
        withContext(Dispatchers.IO) {
            val path = if (liked) "like" else "unlike"
            val base = "https://api.tumblr.com/v2/user/$path"
            val params = linkedMapOf("id" to postId)
            if (reblogKey.isNotBlank()) params["reblog_key"] = reblogKey
            val signer = OAuth1(apiKey, consumerSecret, session.token, session.tokenSecret)
            // Tumblr wants POST parameters in a form body, not on the query
            // string; sending them in the query is answered with a 400 and the
            // unhelpful detail "Internet strangeness. Try again."
            val form = okhttp3.FormBody.Builder()
                .apply { params.forEach { (key, value) -> add(key, value) } }
                .build()
            val request = Request.Builder()
                .url(base.toHttpUrl())
                .post(form)
                .header(
                    "Authorization",
                    signer.authorizationHeader("POST", base, bodyParams = params),
                )
                .header("User-Agent", USER_AGENT)
                .build()
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException("Tumblr answered ${response.code}: ${body.take(300)}")
                }
            }
        }

    /**
     * Reblog a post, optionally with a comment. A comment here is the only
     * comment the public API accepts: it becomes the caption of the reblog,
     * because the note/reply comment form is web-only and not exposed.
     */
    suspend fun reblog(
        session: Session,
        blog: String,
        postId: String,
        reblogKey: String,
        comment: String = "",
        tags: String = "",
    ) = withContext(Dispatchers.IO) {
        val base = "https://api.tumblr.com/v2/blog/${blogSegment(blog)}/post/reblog"
        val params = linkedMapOf(
            "id" to postId,
            "reblog_key" to reblogKey,
        )
        if (comment.isNotBlank()) params["comment"] = comment
        if (tags.isNotBlank()) params["tags"] = tags

        val signer = OAuth1(apiKey, consumerSecret, session.token, session.tokenSecret)
        val form = okhttp3.FormBody.Builder()
            .apply { params.forEach { (key, value) -> add(key, value) } }
            .build()
        val request = Request.Builder()
            .url(base.toHttpUrl())
            .post(form)
            .header(
                "Authorization",
                signer.authorizationHeader("POST", base, bodyParams = params),
            )
            .header("User-Agent", USER_AGENT)
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("Tumblr answered ${response.code}: ${body.take(300)}")
            }
        }
    }

    /** Everything this account has liked, newest first. */
    suspend fun likes(
        session: Session,
        limit: Int = 20,
        offset: Int = 0,
    ): LikesPage = withContext(Dispatchers.IO) {
        val base = "https://api.tumblr.com/v2/user/likes"
        val params = linkedMapOf("limit" to limit.toString(), "offset" to offset.toString())
        val signer = OAuth1(apiKey, consumerSecret, session.token, session.tokenSecret)
        val builder = base.toHttpUrl().newBuilder()
        params.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        val request = Request.Builder().url(builder.build())
            .header("Authorization", signer.authorizationHeader("GET", base, queryParams = params))
            .header("User-Agent", USER_AGENT)
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("likes answered ${response.code}: ${body.take(300)}")
            }
            val page = json.decodeFromString<LikesEnvelope>(body).response
            LikesPage(posts = page.likedPosts, total = page.likedCount)
        }
    }

    /** The blogs this account follows. */
    suspend fun following(
        session: Session,
        limit: Int = 50,
        offset: Int = 0,
    ): FollowingPage = withContext(Dispatchers.IO) {
        val base = "https://api.tumblr.com/v2/user/following"
        val params = linkedMapOf("limit" to limit.toString(), "offset" to offset.toString())
        val signer = OAuth1(apiKey, consumerSecret, session.token, session.tokenSecret)
        val builder = base.toHttpUrl().newBuilder()
        params.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        val request = Request.Builder().url(builder.build())
            .header("Authorization", signer.authorizationHeader("GET", base, queryParams = params))
            .header("User-Agent", USER_AGENT)
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("following answered ${response.code}: ${body.take(300)}")
            }
            val page = json.decodeFromString<FollowingEnvelope>(body).response
            FollowingPage(blogs = page.blogs, total = page.totalBlogs)
        }
    }

    /**
     * Creates a post on the account's blog. [fields] carries the content for the
     * type: title and body for text, quote and source for a quote, url, title and
     * description for a link. Tags go in as a comma separated string.
     */
    suspend fun createPost(
        session: Session,
        blog: String,
        type: String,
        fields: List<Pair<String, String>>,
        images: List<ByteArray> = emptyList(),
    ) = withContext(Dispatchers.IO) {
        val base = "https://api.tumblr.com/v2/blog/${blogSegment(blog)}/post"
        val params = listOf("type" to type) + fields
        val signer = OAuth1(apiKey, consumerSecret, session.token, session.tokenSecret)
        val authorization = signer.authorizationHeader(
            "POST",
            base,
            bodyParams = LinkedHashMap<String, String>().apply {
                params.forEach { (key, value) -> put(key, value) }
            },
        )

        val body: okhttp3.RequestBody = if (images.isEmpty()) {
            okhttp3.FormBody.Builder()
                .apply { params.forEach { (key, value) -> add(key, value) } }
                .build()
        } else {
            // Pictures go as repeated "data" file parts, which is the only shape
            // the API accepts more than one of; a repeated text field collapses.
            MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .apply {
                    params.forEach { (key, value) -> addFormDataPart(key, value) }
                    images.forEachIndexed { index, bytes ->
                        // Numbered part names for more than one picture; a single
                        // plain "data" part for one, which is what the API wants.
                        val name = if (images.size == 1) "data" else "data[$index]"
                        addFormDataPart(
                            name,
                            "image$index.jpg",
                            bytes.toRequestBody("image/jpeg".toMediaType()),
                        )
                    }
                }
                .build()
        }

        val request = Request.Builder()
            .url(base.toHttpUrl())
            .post(body)
            .header("Authorization", authorization)
            .header("User-Agent", USER_AGENT)
            .build()
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                android.util.Log.w("Embr", "create post ${response.code}: $text")
                throw IOException("post answered ${response.code}: ${text.take(300)}")
            }
        }
    }

    /** Tumblr wants the blog's url on this endpoint, not the bare name. */
    private fun buildBlogUrl(blog: String): String =
        if (blog.contains("tumblr.com")) "https://" + blog.removePrefix("https://")
        else "https://" + blog.removeSuffix(".tumblr.com") + ".tumblr.com"

    /** Follows a blog by name. The endpoint takes the full tumblr.com url. */
    suspend fun follow(session: Session, blog: String) =
        userAction(session, "follow", blog)

    suspend fun unfollow(session: Session, blog: String) =
        userAction(session, "unfollow", blog)

    private suspend fun userAction(session: Session, action: String, blog: String) =
        withContext(Dispatchers.IO) {
            val base = "https://api.tumblr.com/v2/user/$action"
            val params = linkedMapOf("url" to buildBlogUrl(blog))
            val form = okhttp3.FormBody.Builder()
                .apply { params.forEach { (key, value) -> add(key, value) } }
                .build()
            val signer = OAuth1(apiKey, consumerSecret, session.token, session.tokenSecret)
            val request = Request.Builder()
                .url(base.toHttpUrl())
                .post(form)
                .header(
                    "Authorization",
                    signer.authorizationHeader("POST", base, bodyParams = params),
                )
                .header("User-Agent", USER_AGENT)
                .build()
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    android.util.Log.w("Embr", "$action ${response.code}: $body")
                    throw IOException("$action answered ${response.code}: ${body.take(200)}")
                }
            }
        }

    /** Deletes a post from the account's own blog. */
    suspend fun deletePost(session: Session, blog: String, postId: String) =
        withContext(Dispatchers.IO) {
            val base = "https://api.tumblr.com/v2/blog/${blogSegment(blog)}/post/delete"
            val params = linkedMapOf("id" to postId)
            val form = okhttp3.FormBody.Builder()
                .apply { params.forEach { (key, value) -> add(key, value) } }
                .build()
            val signer = OAuth1(apiKey, consumerSecret, session.token, session.tokenSecret)
            val request = Request.Builder()
                .url(base.toHttpUrl())
                .post(form)
                .header(
                    "Authorization",
                    signer.authorizationHeader("POST", base, bodyParams = params),
                )
                .header("User-Agent", USER_AGENT)
                .build()
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException("delete answered ${response.code}: ${body.take(300)}")
                }
            }
        }

    /**
     * Edits a post the account owns. Only the fields a type actually has are
     * sent, because the endpoint replaces the post with what it receives.
     */
    suspend fun editPost(
        session: Session,
        blog: String,
        postId: String,
        type: String,
        fields: Map<String, String>,
    ) = withContext(Dispatchers.IO) {
        val base = "https://api.tumblr.com/v2/blog/${blogSegment(blog)}/post/edit"
        val params = linkedMapOf("id" to postId, "type" to type).apply { putAll(fields) }
        val form = okhttp3.FormBody.Builder()
            .apply { params.forEach { (key, value) -> add(key, value) } }
            .build()
        val signer = OAuth1(apiKey, consumerSecret, session.token, session.tokenSecret)
        val request = Request.Builder()
            .url(base.toHttpUrl())
            .post(form)
            .header(
                "Authorization",
                signer.authorizationHeader("POST", base, bodyParams = params),
            )
            .header("User-Agent", USER_AGENT)
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("edit answered ${response.code}: ${body.take(300)}")
            }
        }
    }

    /** One post by id, used to open the post an activity item points at. */
    suspend fun post(blog: String, id: String, session: Session? = null): TumblrPost? =
        withContext(Dispatchers.IO) {
            val base = "https://api.tumblr.com/v2/blog/${blogSegment(blog)}/posts"
            val params = linkedMapOf("id" to id)
            val builder = base.toHttpUrl().newBuilder()
            params.forEach { (key, value) -> builder.addQueryParameter(key, value) }
            val auth = session?.let {
                OAuth1(apiKey, consumerSecret, it.token, it.tokenSecret)
                    .authorizationHeader("GET", base, queryParams = params)
            }
            if (auth == null) builder.addQueryParameter("api_key", apiKey)
            val request = Request.Builder().url(builder.build())
                .apply { if (auth != null) header("Authorization", auth) }
                .header("User-Agent", USER_AGENT)
                .build()
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) return@withContext null
                json.decodeFromString<PostsEnvelope>(body).response.posts.firstOrNull()
            }
        }

    /** Public blog metadata, including the theme colors the cards borrow. */
    suspend fun blogInfo(blog: String, session: Session? = null): BlogInfo = withContext(Dispatchers.IO) {
        val base = "https://api.tumblr.com/v2/blog/${blogSegment(blog)}/info"
        val builder = base.toHttpUrl().newBuilder()
        val auth = session?.let {
            OAuth1(apiKey, consumerSecret, it.token, it.tokenSecret)
                .authorizationHeader("GET", base)
        }
        if (auth == null) builder.addQueryParameter("api_key", apiKey)

        val request = Request.Builder().url(builder.build())
            .apply { if (auth != null) header("Authorization", auth) }
            .header("User-Agent", USER_AGENT)
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("blog/$blog/info answered ${response.code}: ${body.take(200)}")
            }
            json.decodeFromString<BlogInfoEnvelope>(body).response.blog
        }
    }

    /** The signed-in dashboard. Needs the user token; the consumer key alone answers 401. */
    /**
     * Posts carrying a tag, across all of Tumblr. Public: the consumer key is
     * enough, no user token, and no signing.
     */
    suspend fun tagged(tag: String, limit: Int = 20, before: Long? = null): List<TumblrPost> =
        withContext(Dispatchers.IO) {
            val url = "https://api.tumblr.com/v2/tagged".toHttpUrl().newBuilder()
                .addQueryParameter("tag", tag)
                .addQueryParameter("limit", limit.toString())
                .addQueryParameter("api_key", apiKey)
                .apply { if (before != null) addQueryParameter("before", before.toString()) }
                .build()
            val response = client.newCall(Request.Builder().url(url).get().build()).execute()
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) error("search failed: ${response.code}")
            json.decodeFromString<List<TumblrPost>>(
                Json.parseToJsonElement(body).jsonObject.getValue("response").toString(),
            )
        }

    suspend fun dashboard(session: Session, limit: Int = 20, offset: Int = 0): List<TumblrPost> =
        withContext(Dispatchers.IO) {
            val base = "https://api.tumblr.com/v2/user/dashboard"
            val query = mapOf("limit" to limit.toString(), "offset" to offset.toString())
            val signer = OAuth1(
                consumerKey = apiKey,
                consumerSecret = consumerSecret,
                token = session.token,
                tokenSecret = session.tokenSecret,
            )
            val url = base.toHttpUrl().newBuilder()
                .addQueryParameter("limit", limit.toString())
                .addQueryParameter("offset", offset.toString())
                .build()
            val request = Request.Builder().url(url)
                .header("Authorization", signer.authorizationHeader("GET", base, queryParams = query))
                .header("User-Agent", USER_AGENT)
                .build()

            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException("dashboard answered ${response.code}: ${body.take(300)}")
                }
                json.decodeFromString<DashboardEnvelope>(body).response.posts
            }
        }

    /** The authenticated account, and with it the real blog name rather than a guess. */
    suspend fun userInfo(session: Session): TumblrUser = withContext(Dispatchers.IO) {
        val url = "https://api.tumblr.com/v2/user/info"
        val signer = OAuth1(
            consumerKey = apiKey,
            consumerSecret = consumerSecret,
            token = session.token,
            tokenSecret = session.tokenSecret,
        )
        val request = Request.Builder().url(url)
            .header("Authorization", signer.authorizationHeader("GET", url))
            .header("User-Agent", USER_AGENT)
            .build()

        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("user/info answered ${response.code}: ${body.take(300)}")
            }
            json.decodeFromString<UserInfoEnvelope>(body).response.user
        }
    }
}

@Serializable
data class PostsEnvelope(
    val meta: Meta? = null,
    val response: PostsResponse = PostsResponse(),
)

@Serializable
data class Meta(
    val status: Int = 0,
    val msg: String = "",
)

@Serializable
data class PostsResponse(
    val blog: BlogInfo? = null,
    val posts: List<TumblrPost> = emptyList(),
    @SerialName("total_posts") val totalPosts: Int = 0,
)

@Serializable
data class BlogInfo(
    val name: String = "",
    val title: String = "",
    val description: String = "",
    val url: String = "",
    val posts: Int = 0,
    val theme: BlogTheme? = null,
)

/**
 * The colors a blog chose for its own theme. The API only includes these on
 * /blog/<name>/info, never on timeline or dashboard posts, which is why the app
 * has to ask per blog and cache the answer.
 */
@Serializable
data class BlogTheme(
    @SerialName("background_color") val backgroundColor: String? = null,
    @SerialName("title_color") val titleColor: String? = null,
    @SerialName("link_color") val linkColor: String? = null,
)

@Serializable
data class TumblrPost(
    val id: Long = 0,
    @SerialName("id_string") val idString: String = "",
    val type: String = "",
    val date: String = "",
    val timestamp: Long = 0,
    val title: String? = null,
    val body: String? = null,
    val summary: String? = null,
    val caption: String? = null,
    @SerialName("note_count") val noteCount: Int = 0,
    @SerialName("post_url") val postUrl: String = "",
    @SerialName("blog_name") val blogName: String = "",
    @SerialName("reblog_key") val reblogKey: String = "",
    @SerialName("parent_post_url") val parentPostUrl: String = "",
    /** Link posts carry these; text, photo and quote posts leave them empty. */
    @SerialName("url") val url: String = "",
    @SerialName("description") val description: String = "",
    @SerialName("link_author") val linkAuthor: String = "",
    @SerialName("reblogged_from_name") val rebloggedFromName: String = "",
    @SerialName("reblogged_root_name") val rebloggedRootName: String = "",
    val tags: List<String> = emptyList(),
    val photos: List<Photo> = emptyList(),
    @SerialName("video_url") val videoUrl: String = "",
    @SerialName("audio_url") val audioUrl: String = "",
    @SerialName("audio_source_url") val audioSourceUrl: String = "",
    val audio: PostAudio? = null,
    val video: PostVideo? = null,
    @SerialName("thumbnail_url") val thumbnailUrl: String = "",
    @SerialName("thumbnail_width") val thumbnailWidth: Int = 0,
    @SerialName("thumbnail_height") val thumbnailHeight: Int = 0,
    val trail: List<TrailEntry> = emptyList(),
) {
    /**
     * The blog this post was reblogged from, read from parent_post_url. A photo
     * reblog can arrive with no trail and no reblogged_* fields, and the parent
     * URL is the only record of where it came from.
     */
    val parentBlogName: String
        get() {
            if (parentPostUrl.isBlank()) return ""
            val afterView = parentPostUrl.substringAfter("/blog/view/", "")
            if (afterView.isNotBlank()) return afterView.substringBefore('/')
            return parentPostUrl.removePrefix("https://")
                .removePrefix("http://")
                .substringAfter("tumblr.com/", "")
                .trimStart('/')
                .substringBefore('/')
        }

    /** The best video URL this post offers, preferring the modern field. */
    val playableVideoUrl: String
        get() = video?.url?.takeIf { it.isNotBlank() } ?: videoUrl

    /** The best audio URL this post offers, preferring the modern field. */
    val playableAudioUrl: String
        get() = audio?.playableUrl?.takeIf { it.isNotBlank() } ?: audioUrl
            .takeIf { it.isNotBlank() } ?: audioSourceUrl

    /** What the audio player shows above the navigation bar. */
    val audioTitle: String
        get() = audio?.title?.takeIf { it.isNotBlank() } ?: title.orEmpty().ifBlank { blogName }

    val audioArtist: String
        get() = audio?.artist.orEmpty().ifBlank { blogName }

    val audioArtUrl: String
        get() = audio?.poster?.urlAtLeast(200)
    ?: photos.firstOrNull()?.urlAtLeast(200)
    ?: ""
}

@Serializable
data class PostAudio(
    val url: String = "",
    @SerialName("source_url") val sourceUrl: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val poster: Photo? = null,
) {
    val playableUrl: String get() = url.takeIf { it.isNotBlank() } ?: sourceUrl
}

@Serializable
data class PostVideo(
    val url: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val duration: Int = 0,
)

/**
 * One generation of a reblog chain. The top-level `body` is the whole chain
 * flattened into HTML with bare usernames between the parts, which reads as a
 * list of names on a phone; the trail keeps the pieces separate.
 */
@Serializable
data class TrailEntry(
    val blog: TrailBlog? = null,
    val content: String = "",
    @SerialName("is_root_item") val isRootItem: Boolean = false,
    /** The post this generation came from, which identifies the root post. */
    val post: TrailPost? = null,
)

@Serializable
data class TrailPost(
    val id: String = "",
)

@Serializable
data class TrailBlog(
    val name: String = "",
)

@Serializable
data class Photo(
    @SerialName("original_size") val originalSize: PhotoSize? = null,
    @SerialName("alt_sizes") val altSizes: List<PhotoSize> = emptyList(),
    val caption: String = "",
) {
    fun widthOf(url: String): Int =
        (altSizes.firstOrNull { it.url == url } ?: originalSize?.takeIf { it.url == url })?.width ?: 0

    fun heightOf(url: String): Int =
        (altSizes.firstOrNull { it.url == url } ?: originalSize?.takeIf { it.url == url })?.height ?: 0

    /** Smallest variant that is still at least [minWidth] wide, or the original. */
    fun urlAtLeast(minWidth: Int): String {
        val candidates = altSizes.filter { it.width >= minWidth }.sortedBy { it.width }
        return candidates.firstOrNull()?.url ?: originalSize?.url ?: altSizes.firstOrNull()?.url ?: ""
    }
}

@Serializable
data class PhotoSize(
    val url: String = "",
    val width: Int = 0,
    val height: Int = 0,
)

@Serializable
data class NotesEnvelope(
    val meta: Meta? = null,
    val response: NotesResponse = NotesResponse(),
)

@Serializable
data class NotesResponse(
    val notes: List<Note> = emptyList(),
    @SerialName("total_notes") val totalNotes: Int = 0,
    @SerialName("_links") val links: NotesLinks? = null,
)

@Serializable
data class NotesLinks(
    @SerialName("next") val next: NotesLinkNext? = null,
)

@Serializable
data class NotesLinkNext(
    @SerialName("query_params") val queryParams: NotesQueryParams? = null,
)

@Serializable
data class NotesQueryParams(
    @SerialName("before_timestamp") val beforeTimestamp: String? = null,
)

/** One entry in a post's note list: a like, a reblog, a reply or a follow. */
@Serializable
data class Note(
    val type: String = "",
    @SerialName("blog_name") val blogName: String = "",
    val timestamp: Long = 0,
    @SerialName("added_text") val addedText: String? = null,
    @SerialName("reply_text") val replyText: String? = null,
    val answer: String? = null,
)

/** A page of notes, with the cursor for the next page when there is one. */
data class NotesPage(
    val notes: List<Note>,
    val totalNotes: Int,
    val nextBefore: Long?,
)

@Serializable
data class ActivityEnvelope(
    val meta: Meta? = null,
    val response: ActivityResponse = ActivityResponse(),
)

@Serializable
data class ActivityResponse(
    val notifications: List<ActivityItem> = emptyList(),
    @SerialName("_links") val links: ActivityLinks? = null,
)

@Serializable
data class ActivityLinks(
    @SerialName("next") val next: ActivityLinkNext? = null,
)

@Serializable
data class ActivityLinkNext(
    @SerialName("query_params") val queryParams: ActivityQueryParams? = null,
)

@Serializable
data class ActivityQueryParams(
    val before: String? = null,
)

/**
 * One item in the activity feed. Tumblr varies the schema per type, so almost
 * everything is optional and the screen decides what it can say from what is
 * present.
 */
@Serializable
data class ActivityItem(
    val id: String = "",
    val type: String = "",
    val timestamp: Long = 0,
    val unread: Boolean = false,
    @SerialName("target_post_id") val targetPostId: String = "",
    @SerialName("post_id") val postId: String = "",
    @SerialName("target_tumblelog_name") val targetBlog: String = "",
    @SerialName("from_tumblelog_name") val fromBlog: String = "",
    @SerialName("target_post_summary") val targetPostSummary: String = "",
    @SerialName("added_text") val addedText: String? = null,
    @SerialName("reply_text") val replyText: String? = null,
    @SerialName("media_url") val mediaUrl: String = "",
    val followed: Boolean = false,
    val milestone: Int = 0,
)

/** A page of activity, with the cursor for the next page when there is one. */
data class ActivityPage(
    val items: List<ActivityItem>,
    val nextBefore: Long?,
)

@Serializable
data class LikesEnvelope(
    val meta: Meta? = null,
    val response: LikesResponse = LikesResponse(),
)

@Serializable
data class LikesResponse(
    @SerialName("liked_posts") val likedPosts: List<TumblrPost> = emptyList(),
    @SerialName("liked_count") val likedCount: Int = 0,
)

/** A page of likes with the account-wide total, which the API only sends here. */
data class LikesPage(
    val posts: List<TumblrPost>,
    val total: Int,
)

@Serializable
data class FollowingEnvelope(
    val meta: Meta? = null,
    val response: FollowingResponse = FollowingResponse(),
)

@Serializable
data class FollowingResponse(
    val blogs: List<FollowedBlog> = emptyList(),
    @SerialName("total_blogs") val totalBlogs: Int = 0,
)

@Serializable
data class FollowedBlog(
    val name: String = "",
    val title: String = "",
    val description: String = "",
    val url: String = "",
    val updated: Long = 0,
)

data class FollowingPage(
    val blogs: List<FollowedBlog>,
    val total: Int,
)

@Serializable
data class BlogInfoEnvelope(
    val meta: Meta? = null,
    val response: BlogInfoResponse = BlogInfoResponse(),
)

@Serializable
data class BlogInfoResponse(
    val blog: BlogInfo = BlogInfo(),
)

@Serializable
data class DashboardEnvelope(
    val meta: Meta? = null,
    val response: DashboardResponse = DashboardResponse(),
)

@Serializable
data class DashboardResponse(
    val posts: List<TumblrPost> = emptyList(),
)

@Serializable
data class UserInfoEnvelope(
    val meta: Meta? = null,
    val response: UserInfoResponse = UserInfoResponse(),
)

@Serializable
data class UserInfoResponse(
    val user: TumblrUser = TumblrUser(),
)

@Serializable
data class TumblrUser(
    val name: String = "",
    val blogs: List<UserBlog> = emptyList(),
) {
    val primaryBlog: UserBlog? get() = blogs.firstOrNull { it.primary } ?: blogs.firstOrNull()
}

@Serializable
data class UserBlog(
    val name: String = "",
    val title: String = "",
    val url: String = "",
    val primary: Boolean = false,
    val posts: Int = 0,
    val followers: Int = 0,
)
