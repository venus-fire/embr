package dev.venus.embr.data

import androidx.compose.runtime.mutableStateMapOf

/**
 * What this account has already done to a post, beyond the current session.
 *
 * Tumblr's read responses carry no "liked" flag and no "did I reblog this", so
 * both are derived from data the app does see: every page of `/v2/user/likes`
 * marks its posts as liked, and her own blog's timeline is a list of posts she
 * reblogged, each naming the post it came from. Both maps are persisted, so the
 * hearts and the attribution survive a restart.
 */
object InteractionIndex {

    /** Post id to whether it is liked. False entries record an unlike. */
    val liked = mutableStateMapOf<String, Boolean>()

    /** Root post id to the blog it was reblogged to. */
    val rebloggedTo = mutableStateMapOf<String, String>()

    fun isLiked(postId: String): Boolean = liked[postId] == true

    /**
     * The post id that carries the like, or null when this one is not liked.
     *
     * A reblog in My blog has an id of its own, while the like sits on the post
     * that was reblogged. Checking the trail is what makes a heart filled there
     * when the original was liked from the dashboard or on the web.
     */
    fun likedKeyOf(post: TumblrPost): String? {
        val own = postKeyOf(post)
        if (liked[own] == true) return own
        val trailIds = buildList {
            post.trail.firstOrNull { it.isRootItem }?.post?.id?.let { add(it) }
            post.trail.forEach { entry -> entry.post?.id?.let { add(it) } }
        }
        return trailIds.firstOrNull { it.isNotBlank() && liked[it] == true }
    }

    fun isLikedAnywhere(post: TumblrPost): Boolean = likedKeyOf(post) != null

    fun markLiked(postId: String, value: Boolean) {
        if (postId.isNotBlank()) liked[postId] = value
    }

    fun markReblogged(rootPostId: String, blog: String) {
        if (rootPostId.isNotBlank() && blog.isNotBlank()) rebloggedTo[rootPostId] = blog
    }

    fun reblogDestination(rootPostId: String): String? = rebloggedTo[rootPostId]

    /**
     * Reads a page of her own blog and records every reblog in it: the trail's
     * root entry names the post that was reblogged, and the post's blog name is
     * where it went.
     */
    fun recordReblogs(posts: List<TumblrPost>) {
        for (post in posts) {
            if (post.trail.size < 2) continue
            val rootId = post.trail
                .firstOrNull { it.isRootItem }?.post?.id
                ?: post.trail.firstOrNull()?.post?.id
                ?: continue
            if (rootId == post.idString || rootId == post.id.toString()) continue
            markReblogged(rootId, post.blogName)
        }
    }
}

/** Key used for a post everywhere in the UI. */
fun postKeyOf(post: TumblrPost): String =
    post.idString.ifBlank { post.id.toString() }
