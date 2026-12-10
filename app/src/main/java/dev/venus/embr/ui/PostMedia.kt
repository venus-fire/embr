package dev.venus.embr.ui

import dev.venus.embr.data.TumblrPost

/** One picture in a post, with the size Tumblr reported for it. */
data class MediaRef(
    val url: String,
    val width: Int = 0,
    val height: Int = 0,
    val caption: String = "",
    /** The largest version Tumblr offers, which is what a download should get. */
    val downloadUrl: String = url,
)

/** A video a post carries, either a playable mp4 or an embedded player. */
data class VideoRef(
    val url: String,
    val thumbnailUrl: String,
    val width: Int,
    val height: Int,
    val isPlayable: Boolean,
)

private fun urlKey(url: String): String =
    url.substringBefore('?').substringBefore('#').substringAfterLast('/')

/**
 * Every image a post carries, in order, with duplicates removed.
 *
 * The API sends the same picture three ways: in `photos`, in the flattened
 * `body`, and in each entry of `trail`. Reading all three is what made images
 * appear twice, so this collects `photos` first, then images from the trail (or
 * the body only when there is no trail, because the body is the trail flattened)
 * and drops anything whose file name has already been seen.
 */
fun postImages(post: TumblrPost): List<MediaRef> {
    val seen = mutableSetOf<String>()
    val out = mutableListOf<MediaRef>()

    for (photo in post.photos) {
        val url = photo.urlAtLeast(1280).ifBlank { photo.urlAtLeast(640) }
        if (url.isBlank()) continue
        val key = urlKey(url)
        if (!seen.add(key)) continue
        out += MediaRef(
            url = url,
            width = photo.widthOf(url),
            height = photo.heightOf(url),
            caption = photo.caption,
            downloadUrl = photo.originalSize?.url?.takeIf { it.isNotBlank() } ?: url,
        )
    }

    val html = if (post.trail.isNotEmpty()) {
        post.trail.joinToString("\n") { it.content }
    } else {
        listOfNotNull(post.body, post.caption).joinToString("\n")
    }

    for (image in imagesIn(html)) {
        if (seen.add(urlKey(image.url))) out += image
    }
    return out
}

/**
 * The images inside a piece of HTML. Emoji are served as small images and would
 * otherwise become post images, so anything under 64 px wide or with "emoji" in
 * the URL is dropped.
 */
internal fun imagesIn(html: String): List<MediaRef> =
    Regex("<img([^>]*)>", RegexOption.IGNORE_CASE)
        .findAll(html)
        .mapNotNull { match ->
            val attrs = match.groupValues[1]
            val src = Regex("src=\"([^\"]+)\"", RegexOption.IGNORE_CASE)
                .find(attrs)?.groupValues?.get(1) ?: return@mapNotNull null
            val width = Regex("width=\"?(\\d+)", RegexOption.IGNORE_CASE)
                .find(attrs)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val height = Regex("height=\"?(\\d+)", RegexOption.IGNORE_CASE)
                .find(attrs)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            when {
                !src.startsWith("http") -> null
                width in 1..63 -> null
                src.contains("emoji", ignoreCase = true) -> null
                else -> MediaRef(src, width, height)
            }
        }
        .distinctBy { urlKey(it.url) }
        .toList()

/**
 * The video a post carries. An mp4 plays in place; an embedded player, which is
 * what a YouTube or Instagram video post is, only has a thumbnail and a post URL,
 * so the app shows the thumbnail and opens the post.
 */
fun postVideo(post: TumblrPost): VideoRef? {
    val mp4 = post.playableVideoUrl
    if (mp4.isNotBlank()) {
        return VideoRef(
            url = mp4,
            thumbnailUrl = post.thumbnailUrl.ifBlank {
                post.photos.firstOrNull()?.urlAtLeast(640).orEmpty()
            },
            width = post.video?.width ?: post.thumbnailWidth,
            height = post.video?.height ?: post.thumbnailHeight,
            isPlayable = true,
        )
    }
    // A video post with no mp4 is an embed. Its thumbnail is worth showing, and
    // the play badge leads to the post itself.
    if (post.type == "video" && post.thumbnailUrl.isNotBlank()) {
        return VideoRef(
            url = post.postUrl,
            thumbnailUrl = post.thumbnailUrl,
            width = post.thumbnailWidth,
            height = post.thumbnailHeight,
            isPlayable = false,
        )
    }
    return null
}
